package io.github.ahmetdurmus1218.jarvis.packager

import com.android.apksig.ApkSigner
import java.io.File
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * A program from the code workshop as an installable APK, made on the device without any network:
 * the :appshell template (a WebView that shows assets/app) gets the program's files, a package name of
 * its own and its title as the label, and is signed with the user's [SigningKey]. The APK asks for no
 * permission at all, INTERNET included.
 */
object AppPackager {
    /** The placeholders built into the template (appshell/build.gradle.kts and its manifest). */
    const val TEMPLATE_PACKAGE = "io.github.ahmetdurmus1218.rickapp.p0000000000"
    const val TEMPLATE_LABEL = "RICK_APP_LABEL_PLACEHOLDER"
    private const val MAX_FILES = 400
    private const val MAX_BYTES = 64L * 1024 * 1024

    /** The same project always gets the same package name, so a new APK of it installs as an update. */
    fun packageNameFor(projectId: String): String {
        val d = MessageDigest.getInstance("SHA-256").digest(projectId.toByteArray(Charsets.UTF_8))
        var v = 0L
        for (i in 0 until 8) v = (v shl 8) or (d[i].toLong() and 0xFF)
        val n = java.lang.Long.remainderUnsigned(v, 10_000_000_000L)
        return TEMPLATE_PACKAGE.dropLast(10) + n.toString().padStart(10, '0')
    }

    /** The name under the icon: the project's title on one line, at most 30 characters. */
    fun labelFor(title: String): String =
        title.replace(Regex("[\\p{Cntrl}\\s]+"), " ").trim().take(30).trim().ifEmpty { "Rick programı" }

    /** Why [files] cannot go into an APK, or null. Paths are relative ("index.html", "js/app.js"). */
    fun problem(files: Map<String, ByteArray>): String? = when {
        files.isEmpty() -> "Programda dosya yok."
        "index.html" !in files -> "Programın açılış sayfası (index.html) yok; uygulama yalnız web programlarından yapılır."
        files.size > MAX_FILES -> "Programda çok fazla dosya var (en çok $MAX_FILES)."
        files.values.sumOf { it.size.toLong() } > MAX_BYTES -> "Program çok büyük (en çok 64 MB)."
        else -> files.keys.firstOrNull { !safePath(it) }?.let { "Bu dosya adı kullanılamaz: $it" }
    }

    private fun safePath(p: String) = p.isNotBlank() && !p.startsWith("/") && !p.contains('\\') && !p.contains('\u0000') &&
        p.split('/').none { it.isEmpty() || it == "." || it == ".." } && p.length <= 200

    /**
     * Writes the signed APK to [out]. [template] is the unsigned :appshell APK; [work] a folder for the
     * unsigned intermediate (removed afterwards).
     */
    fun build(template: File, files: Map<String, ByteArray>, packageName: String, label: String, key: SigningKey, work: File, out: File) {
        problem(files)?.let { throw IllegalArgumentException(it) }
        require(Regex("[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+").matches(packageName)) { "bad package name: $packageName" }
        work.mkdirs()
        val unsigned = File(work, "unsigned-${System.nanoTime()}.apk")
        try {
            ZipFile(template).use { zip -> ZipOutputStream(unsigned.outputStream().buffered()).use { z ->
                var manifestSeen = false
                for (e in zip.entries()) {
                    val name = e.name
                    if (name.startsWith("META-INF/") || name.startsWith("assets/app/")) continue
                    var bytes = zip.getInputStream(e).use { it.readBytes() }
                    if (name == "AndroidManifest.xml") {
                        val strings = AxmlStrings.read(bytes)
                        check(TEMPLATE_PACKAGE in strings && TEMPLATE_LABEL in strings) { "the template's placeholders are missing" }
                        check(strings.none { it == "android.permission.INTERNET" }) { "the template must not ask for INTERNET" }
                        bytes = AxmlStrings.replace(bytes, mapOf(TEMPLATE_PACKAGE to packageName, TEMPLATE_LABEL to label))
                        manifestSeen = true
                    }
                    put(z, name, bytes, stored = e.method == ZipEntry.STORED)
                }
                check(manifestSeen) { "the template has no manifest" }
                for ((path, bytes) in files.toSortedMap()) put(z, "assets/app/$path", bytes, stored = false)
            } }
            out.parentFile?.mkdirs()
            val signer = ApkSigner.SignerConfig.Builder("rick", key.privateKey, listOf(key.certificate)).build()
            ApkSigner.Builder(listOf(signer))
                .setInputApk(unsigned)
                .setOutputApk(out)
                .setMinSdkVersion(31)
                .setV1SigningEnabled(false)
                .setV2SigningEnabled(true)
                .setV3SigningEnabled(true)
                .build()
                .sign()
        } finally {
            unsigned.delete()
        }
    }

    private fun put(z: ZipOutputStream, name: String, bytes: ByteArray, stored: Boolean) {
        val e = ZipEntry(name)
        e.time = 315532800000L // 1980-01-01: the same program gives the same bytes
        if (stored) {
            e.method = ZipEntry.STORED
            e.size = bytes.size.toLong()
            e.compressedSize = bytes.size.toLong()
            e.crc = CRC32().apply { update(bytes) }.value
        } else {
            e.method = ZipEntry.DEFLATED
        }
        z.putNextEntry(e)
        z.write(bytes)
        z.closeEntry()
    }
}
