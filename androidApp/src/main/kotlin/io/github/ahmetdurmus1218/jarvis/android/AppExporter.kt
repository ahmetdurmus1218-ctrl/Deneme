package io.github.ahmetdurmus1218.jarvis.android

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopExport
import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopProject
import io.github.ahmetdurmus1218.jarvis.packager.AppPackager
import io.github.ahmetdurmus1218.jarvis.packager.SigningKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * A finished workshop program as an APK of its own, made on the phone (v1.23): the shell from
 * assets/appshell/shell.apk gets the program, its own package name and title, and the user's signing
 * key. The key is made here once and kept in Rick's private storage, encrypted with a key that never
 * leaves the Android Keystore; a later APK of the same program then installs as an update.
 * Nothing is downloaded and the APK asks for no permission (it has no INTERNET either).
 */
class AppExporter(private val context: Context) {

    suspend fun export(project: WorkshopProject): String = withContext(Dispatchers.IO) {
        WorkshopExport.problem(project)?.let { return@withContext it }
        val work = File(context.cacheDir, "app-export").apply { mkdirs() }
        val template = File(work, "shell.apk")
        context.assets.open(SHELL).use { input -> template.outputStream().use { input.copyTo(it) } }
        val out = File(work, "out-${System.nanoTime()}.apk")
        try {
            AppPackager.build(
                template, WorkshopExport.files(project),
                AppPackager.packageNameFor(project.id), AppPackager.labelFor(project.title),
                key(), work, out,
            )
            val name = WorkshopExport.fileName(project.title) + ".apk"
            val where = AndroidStudioSurface.save(context, name, "application/vnd.android.package-archive", out.readBytes())
                ?: return@withContext "Uygulama yapıldı ama İndirilenler'e kaydedilemedi."
            "Uygulama hazır: $where. Dosyalar uygulamasında dokunup kurun (ilk seferde Android \"bilinmeyen uygulama\" izni sorar). " +
                "İnternete çıkmaz, hiçbir izin istemez."
        } finally {
            out.delete()
            template.delete()
        }
    }

    /** The user's signing key: read back, or made now and kept. */
    @Synchronized
    private fun key(): SigningKey {
        val file = File(context.noBackupFilesDir, KEY_FILE)
        if (file.isFile) runCatching { return SigningKey.decode(decrypt(file.readBytes())) }
            .onFailure { android.util.Log.w(TAG, "signing key unreadable, making a new one: ${it.message}") }
        val made = SigningKey.generate("Rick ile yapılan programlar")
        val tmp = File(file.path + ".part")
        tmp.writeBytes(encrypt(made.encoded()))
        tmp.renameTo(file)
        return made
    }

    private fun wrapKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    private fun encrypt(plain: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, wrapKey()) }
        return byteArrayOf(c.iv.size.toByte()) + c.iv + c.doFinal(plain)
    }

    private fun decrypt(data: ByteArray): ByteArray {
        val n = data[0].toInt()
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, wrapKey(), GCMParameterSpec(128, data, 1, n)) }
        return c.doFinal(data, 1 + n, data.size - 1 - n)
    }

    companion object {
        const val SHELL = "appshell/shell.apk"
        private const val KEY_FILE = "rick-app-signing.key"
        private const val ALIAS = "rick-app-signing-wrap"
        private const val TAG = "RickAppExport"
    }
}
