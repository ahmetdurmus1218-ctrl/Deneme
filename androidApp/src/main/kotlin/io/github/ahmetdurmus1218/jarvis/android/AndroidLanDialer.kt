package io.github.ahmetdurmus1218.jarvis.android

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import androidx.core.os.BundleCompat
import io.github.ahmetdurmus1218.jarvis.ui.LanDialer
import io.github.ahmetdurmus1218.jarvis.ui.LanPipe
import io.github.ahmetdurmus1218.jarvis.ui.LanProblem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * The phone ↔ PC link over a hotspot or Wi-Fi, through Kapı (D135). Rick has no network permission and
 * opens no network socket: Kapı finds the PC and connects; Rick gets one end of a local socket pair (a
 * Unix socket, like a pipe between two apps) and talks through it. If Kapı is not installed, too old or
 * not allowed onto the local network, [problem] says so and the link uses beeps.
 */
class AndroidLanDialer(private val context: Context) : LanDialer {
    private val lock = Mutex()
    @Volatile private var service: Messenger? = null
    @Volatile private var connection: ServiceConnection? = null

    private fun gateInstalled(): Boolean = runCatching {
        val pm = context.packageManager
        pm.getPackageInfo(GateProtocol.GATE_PACKAGE, 0)
        pm.checkSignatures(context.packageName, GateProtocol.GATE_PACKAGE) == PackageManager.SIGNATURE_MATCH
    }.getOrDefault(false)

    /** Kapı's service, bound once and kept while Rick runs (an open pipe needs Kapı alive). */
    private suspend fun bound(): Messenger? = lock.withLock {
        service?.let { return@withLock it }
        if (!gateInstalled()) return@withLock null
        val ready = CompletableDeferred<Messenger?>()
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                val m = binder?.let(::Messenger)
                service = m
                ready.complete(m)
            }
            override fun onServiceDisconnected(name: ComponentName?) { service = null }
            override fun onNullBinding(name: ComponentName?) { ready.complete(null) }
        }
        val intent = Intent().setComponent(ComponentName(GateProtocol.GATE_PACKAGE, GateProtocol.GATE_SERVICE))
        val ok = runCatching { context.bindService(intent, conn, Context.BIND_AUTO_CREATE) }.getOrDefault(false)
        if (!ok) {
            runCatching { context.unbindService(conn) }
            return@withLock null
        }
        connection = conn
        withTimeoutOrNull(BIND_MS) { ready.await() }
    }

    /** Sends [what] to Kapı and waits for its first reply (or null after [timeoutMs]). */
    private suspend fun request(what: Int, timeoutMs: Long, fill: Bundle.() -> Unit = {}): Message? {
        val s = bound() ?: return null
        val answer = CompletableDeferred<Message>()
        val replies = Messenger(object : Handler(Looper.getMainLooper()) {
            override fun handleMessage(msg: Message) { answer.complete(Message.obtain(msg)) }
        })
        return runCatching {
            s.send(Message.obtain(null, what).apply { replyTo = replies; data = Bundle().apply(fill) })
            withTimeoutOrNull(timeoutMs) { answer.await() }
        }.getOrNull()
    }

    override suspend fun problem(): LanProblem? {
        if (!gateInstalled()) return LanProblem.NO_GATE
        val pong = request(GateProtocol.MSG_PING, 5_000) ?: return LanProblem.NO_GATE
        if (!pong.data.getBoolean(GateProtocol.KEY_LAN, false)) return LanProblem.OLD_GATE
        if (!pong.data.getBoolean(GateProtocol.KEY_LAN_PERMITTED, false)) return LanProblem.NEEDS_PERMISSION
        return null
    }

    override suspend fun find(): List<String> {
        val r = request(GateProtocol.MSG_LAN_FIND, 30_000) ?: return emptyList()
        if (r.what != GateProtocol.MSG_LAN_FOUND) return emptyList()
        return r.data.getStringArrayList(GateProtocol.KEY_HOSTS).orEmpty()
    }

    override suspend fun open(host: String): LanPipe? {
        val r = request(GateProtocol.MSG_LAN_OPEN, 10_000) { putString(GateProtocol.KEY_HOST, host) } ?: return null
        if (r.what != GateProtocol.MSG_LAN_OPENED) return null
        val data = Bundle(r.data).apply { classLoader = ParcelFileDescriptor::class.java.classLoader }
        val pfd = BundleCompat.getParcelable(data, GateProtocol.KEY_FD, ParcelFileDescriptor::class.java) ?: return null
        return PfdPipe(pfd, host)
    }

    override fun askPermission() {
        runCatching {
            context.startActivity(
                Intent().setComponent(ComponentName(GateProtocol.GATE_PACKAGE, "${GateProtocol.GATE_PACKAGE}.StatusActivity"))
                    .putExtra(GateProtocol.EXTRA_ASK_LAN, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    /** Rick's end of Kapı's local socket pair. */
    private class PfdPipe(private val pfd: ParcelFileDescriptor, override val peer: String) : LanPipe {
        private val input = FileInputStream(pfd.fileDescriptor)
        private val output = FileOutputStream(pfd.fileDescriptor)
        @Volatile private var closed = false

        override suspend fun read(buf: ByteArray): Int = withContext(Dispatchers.IO) {
            if (closed) -1 else runCatching { input.read(buf) }.getOrDefault(-1)
        }

        override suspend fun write(bytes: ByteArray) = withContext(Dispatchers.IO) {
            check(!closed) { "pipe closed" }
            output.write(bytes)
            output.flush()
        }

        override fun close() {
            if (closed) return
            closed = true
            // shutdown wakes a read blocked on the socket; close alone may not.
            runCatching { Os.shutdown(pfd.fileDescriptor, OsConstants.SHUT_RDWR) }
            runCatching { pfd.close() }
        }
    }

    private companion object {
        const val BIND_MS = 15_000L
    }
}
