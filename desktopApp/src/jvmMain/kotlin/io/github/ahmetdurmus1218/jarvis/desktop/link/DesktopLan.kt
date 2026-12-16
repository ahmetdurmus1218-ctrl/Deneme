package io.github.ahmetdurmus1218.jarvis.desktop.link

import io.github.ahmetdurmus1218.jarvis.core.link.LanWire
import io.github.ahmetdurmus1218.jarvis.ui.LanListener
import io.github.ahmetdurmus1218.jarvis.ui.LanPipe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger

/**
 * The PC's end of the phone ↔ PC link over a hotspot or Wi-Fi (D135). It only listens: the phone (through
 * Kapı) connects. A "who is there" broadcast is answered only while Rick is paired; a connection only gets
 * further when the phone proves it holds the pairing key (LinkHub). Connections from outside the local
 * network are closed at once (the Windows rule allows only the local subnet as well).
 *
 * [firewall]: null where there is nothing to open (not the installed Windows app); otherwise whether the
 * Windows rules are in place, and the one-UAC way to put them there.
 */
class DesktopLan(
    private val port: Int = LanWire.PORT,
    private val firewall: Firewall? = null,
) : LanListener {
    interface Firewall {
        fun allowed(): Boolean
        suspend fun allow(): Boolean
    }

    @Volatile private var server: ServerSocket? = null
    @Volatile private var udp: DatagramSocket? = null
    private val open = AtomicInteger(0)

    /** The port actually listened on (tests ask for port 0). */
    val boundPort: Int get() = server?.localPort ?: port

    override fun needsFirewall(): Boolean = firewall?.allowed() == false

    override suspend fun openFirewall(): Boolean = firewall?.allow() ?: true

    @Synchronized
    override fun start(answerProbes: () -> Boolean, accept: (LanPipe) -> Unit): Boolean {
        if (server != null) return true
        val s = runCatching { ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(port), 8) } }.getOrNull() ?: return false
        server = s
        Thread({
            while (!s.isClosed) {
                val c = runCatching { s.accept() }.getOrNull() ?: continue
                if (!local(c.inetAddress) || open.get() >= MAX_OPEN) {
                    runCatching { c.close() }
                    continue
                }
                runCatching { c.tcpNoDelay = true; c.keepAlive = true }
                open.incrementAndGet()
                accept(SocketPipe(c) { open.decrementAndGet() })
            }
        }, "rick-lan-accept").apply { isDaemon = true }.start()
        val u = runCatching { DatagramSocket(null).apply { reuseAddress = true; bind(InetSocketAddress(s.localPort)) } }.getOrNull()
        udp = u
        if (u != null) Thread({
            val buf = ByteArray(64)
            while (!u.isClosed) {
                val p = DatagramPacket(buf, buf.size)
                if (runCatching { u.receive(p) }.isFailure) continue
                val from = p.address ?: continue
                if (!local(from) || !LanWire.isProbe(buf.copyOf(p.length)) || !answerProbes()) continue
                runCatching { u.send(DatagramPacket(LanWire.HERE, LanWire.HERE.size, from, p.port)) }
            }
        }, "rick-lan-probe").apply { isDaemon = true }.start()
        return true
    }

    @Synchronized
    override fun stop() {
        runCatching { server?.close() }
        runCatching { udp?.close() }
        server = null
        udp = null
    }

    private class SocketPipe(private val socket: Socket, private val onClose: () -> Unit) : LanPipe {
        override val peer: String = socket.inetAddress?.hostAddress ?: "?"
        private val input = socket.getInputStream()
        private val output = socket.getOutputStream()
        @Volatile private var closed = false

        override suspend fun read(buf: ByteArray): Int = withContext(Dispatchers.IO) {
            if (closed) -1 else runCatching { input.read(buf) }.getOrDefault(-1)
        }

        override suspend fun write(bytes: ByteArray) = withContext(Dispatchers.IO) {
            check(!closed) { "pipe closed" }
            output.write(bytes)
            output.flush()
        }

        @Synchronized
        override fun close() {
            if (closed) return
            closed = true
            runCatching { socket.close() }
            onClose()
        }
    }

    companion object {
        const val MAX_OPEN = 4

        /** The local network only: private (site-local) and link-local addresses, and this PC itself. */
        fun local(a: InetAddress?): Boolean = a != null && (a.isSiteLocalAddress || a.isLinkLocalAddress || a.isLoopbackAddress)
    }
}
