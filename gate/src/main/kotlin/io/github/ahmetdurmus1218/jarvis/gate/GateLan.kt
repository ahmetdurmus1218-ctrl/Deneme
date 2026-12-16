package io.github.ahmetdurmus1218.jarvis.gate

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import io.github.ahmetdurmus1218.jarvis.core.link.LanWire
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * The phone ↔ PC link over a hotspot or Wi-Fi (D135). Kapı finds Rick's PC on the phone's own local
 * networks and carries the link's bytes; Rick only ever holds one end of a local socket pair, never a
 * network socket.
 *
 * The rules (checked here, whatever Rick asks):
 * - Only private IPv4 addresses (10/8, 172.16/12, 192.168/16) inside a network this phone is on now
 *   (its hotspot or the Wi-Fi it joined). Never the internet, never another network.
 * - Only the link's port ([LanWire.PORT]).
 * - What goes through is already sealed by Rick with the pairing key; Kapı neither reads nor changes it.
 * - At most [MAX_PIPES] pipes, at most [MAX_BYTES] per pipe; nothing starts unless Rick asks.
 */
class GateLan(private val context: Context, private val log: (String) -> Unit) {
    data class Net(val address: Inet4Address, val parts: IntArray, val prefix: Int, val broadcast: Inet4Address?)

    /** Android 17 asks the user for local network access (ACCESS_LOCAL_NETWORK); before, INTERNET covers it. */
    fun permitted(): Boolean =
        Build.VERSION.SDK_INT < LOCAL_NETWORK_SDK ||
            context.checkSelfPermission(LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED

    /** The phone's own private IPv4 networks that are up now (hotspot, Wi-Fi). */
    fun networks(): List<Net> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
            .flatMap { ni ->
                ni.interfaceAddresses.mapNotNull { ia ->
                    val a = ia.address as? Inet4Address ?: return@mapNotNull null
                    val parts = LanWire.privateIpv4(a.hostAddress ?: return@mapNotNull null) ?: return@mapNotNull null
                    Net(a, parts, ia.networkPrefixLength.toInt(), ia.broadcast as? Inet4Address)
                }
            }
    }.getOrDefault(emptyList())

    /** [host] when Kapı may connect to it: private, on one of the phone's networks, not the phone itself. */
    fun allowed(host: String, nets: List<Net> = networks()): Inet4Address? = allowedHost(host, nets)

    /**
     * PCs that answer on the phone's networks: first a "who is there" broadcast on each network (Rick's PC
     * answers only while it is paired); if none answers, a short knock on the link's port of each address
     * of the phone's own /24 (some hotspots drop broadcasts).
     */
    fun find(): List<String> {
        val nets = networks()
        if (nets.isEmpty()) return emptyList()
        val found = LinkedHashSet<String>()
        for (net in nets) {
            val target = net.broadcast ?: continue
            runCatching {
                DatagramSocket(InetSocketAddress(net.address, 0)).use { s ->
                    s.broadcast = true
                    s.soTimeout = 300
                    repeat(2) { s.send(DatagramPacket(LanWire.PROBE, LanWire.PROBE.size, target, LanWire.PORT)) }
                    val buf = ByteArray(64)
                    val until = System.currentTimeMillis() + FIND_MS
                    while (System.currentTimeMillis() < until) {
                        val p = DatagramPacket(buf, buf.size)
                        try { s.receive(p) } catch (_: SocketTimeoutException) { continue }
                        val from = p.address?.hostAddress ?: continue
                        if (LanWire.isHere(buf.copyOf(p.length)) && allowed(from, nets) != null) found += from
                    }
                }
            }
        }
        if (found.isEmpty()) found += knock(nets)
        log("yerel ağ · PC arandı · ${if (found.isEmpty()) "bulunamadı" else found.joinToString()}")
        return found.toList()
    }

    private fun knock(nets: List<Net>): List<String> {
        val pool = Executors.newFixedThreadPool(32)
        try {
            val jobs = nets.filter { it.prefix >= 16 }.flatMap { net ->
                (1..254).filter { it != net.parts[3] }.map { last ->
                    val host = "${net.parts[0]}.${net.parts[1]}.${net.parts[2]}.$last"
                    pool.submit(Callable {
                        val a = allowed(host, nets) ?: return@Callable null
                        runCatching { Socket().use { it.connect(InetSocketAddress(a, LanWire.PORT), KNOCK_MS) }; host }.getOrNull()
                    })
                }
            }
            return jobs.mapNotNull { runCatching { it.get(KNOCK_MS * 4L, TimeUnit.MILLISECONDS) }.getOrNull() }
        } finally {
            pool.shutdownNow()
        }
    }

    private val pipes = ArrayDeque<Pair<Socket, ParcelFileDescriptor>>()

    /** Connects to Rick's PC at [host] and returns Rick's end of the pipe; throws with a Turkish reason. */
    fun open(host: String): ParcelFileDescriptor {
        val address = allowed(host) ?: throw GateException("Bu adrese bağlanılamaz (yalnız aynı yerel ağdaki PC): $host")
        val socket = Socket()
        try {
            socket.connect(InetSocketAddress(address, LanWire.PORT), CONNECT_MS)
            socket.tcpNoDelay = true
            socket.keepAlive = true
        } catch (e: Exception) {
            runCatching { socket.close() }
            throw GateException("PC'ye bağlanılamadı: ${e.message}")
        }
        val (mine, rick) = ParcelFileDescriptor.createSocketPair()
        synchronized(pipes) {
            pipes.addLast(socket to mine)
            while (pipes.size > MAX_PIPES) pipes.removeFirst().let { (s, f) -> end(s, f) }
        }
        val moved = AtomicLong(0)
        fun pump(name: String, from: java.io.InputStream, to: java.io.OutputStream) = Thread({
            val buf = ByteArray(16 * 1024)
            try {
                while (true) {
                    val n = from.read(buf)
                    if (n < 0) break
                    if (moved.addAndGet(n.toLong()) > MAX_BYTES) break
                    to.write(buf, 0, n)
                    to.flush()
                }
            } catch (_: Exception) {
            } finally {
                end(socket, mine)
            }
        }, name).apply { isDaemon = true }
        val started = System.currentTimeMillis()
        pump("kapi-lan-in", socket.getInputStream(), FileOutputStream(mine.fileDescriptor)).start()
        pump("kapi-lan-out", FileInputStream(mine.fileDescriptor), socket.getOutputStream()).apply {
            start()
            // One line when the pipe ends: where, how long, how much.
            Thread({
                join()
                log("yerel ağ · $host · ${moved.get()} bayt · ${(System.currentTimeMillis() - started) / 1000} sn · kapandı")
            }, "kapi-lan-log").apply { isDaemon = true }.start()
        }
        log("yerel ağ · $host · bağlandı")
        return rick
    }

    private fun end(socket: Socket, mine: ParcelFileDescriptor) {
        runCatching { socket.close() }
        // shutdown wakes a read blocked on the pair; close alone may not.
        runCatching { Os.shutdown(mine.fileDescriptor, OsConstants.SHUT_RDWR) }
        runCatching { mine.close() }
        synchronized(pipes) { pipes.removeAll { it.first === socket } }
    }

    companion object {
        /** The rule of [allowed], for any list of the phone's networks. */
        fun allowedHost(host: String, nets: List<Net>): Inet4Address? {
            val parts = LanWire.privateIpv4(host) ?: return null
            // A network wider than /16 is not a home or a hotspot: only its /16 around the phone counts.
            if (nets.none { LanWire.sameNetwork(it.parts, parts, maxOf(it.prefix, 16)) && !it.parts.contentEquals(parts) }) return null
            return runCatching { InetAddress.getByAddress(ByteArray(4) { parts[it].toByte() }) as Inet4Address }.getOrNull()
        }

        /** One of the phone's networks, from its address and prefix ("192.168.43.1", 24). */
        fun net(address: String, prefix: Int): Net {
            val parts = requireNotNull(LanWire.privateIpv4(address)) { "not a private address: $address" }
            return Net(InetAddress.getByAddress(ByteArray(4) { parts[it].toByte() }) as Inet4Address, parts, prefix, null)
        }

        const val LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"
        const val LOCAL_NETWORK_SDK = 37
        const val FIND_MS = 1_500L
        const val KNOCK_MS = 400
        const val CONNECT_MS = 3_000
        const val MAX_PIPES = 2
        /** A link message is a few kilobytes; this much in one pipe is not Rick talking. */
        const val MAX_BYTES = 256L * 1024 * 1024
    }
}
