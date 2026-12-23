package com.dummy.apkfactory

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Replaces launcher icon entries inside a generated dummy APK before signing,
 * and removes Adaptive Icon v26 XML overrides if only legacy PNG icons are supplied
 * so Android does not fall back to the default green robot/placeholder grid icon.
 */
object ApkIconPatcher {

    private val ICON_TARGET_PATHS = listOf(
        "res/mipmap-mdpi-v4/ic_launcher.png" to 48,
        "res/mipmap-hdpi-v4/ic_launcher.png" to 72,
        "res/mipmap-xhdpi-v4/ic_launcher.png" to 96,
        "res/mipmap-xxhdpi-v4/ic_launcher.png" to 144,
        "res/mipmap-xxxhdpi-v4/ic_launcher.png" to 192,
        "res/mipmap-mdpi-v4/ic_launcher_round.png" to 48,
        "res/mipmap-hdpi-v4/ic_launcher_round.png" to 72,
        "res/mipmap-xhdpi-v4/ic_launcher_round.png" to 96,
        "res/mipmap-xxhdpi-v4/ic_launcher_round.png" to 144,
        "res/mipmap-xxxhdpi-v4/ic_launcher_round.png" to 192,
        "res/drawable-mdpi-v4/ic_launcher.png" to 48,
        "res/drawable-hdpi-v4/ic_launcher.png" to 72,
        "res/drawable-xhdpi-v4/ic_launcher.png" to 96,
        "res/drawable-xxhdpi-v4/ic_launcher.png" to 144,
        "res/drawable-xxxhdpi-v4/ic_launcher.png" to 192
    )

    private val ADAPTIVE_XML_PATHS = setOf(
        "res/mipmap-anydpi-v26/ic_launcher.xml",
        "res/mipmap-anydpi-v26/ic_launcher_round.xml",
        "res/mipmap-anydpi/ic_launcher.xml",
        "res/mipmap-anydpi/ic_launcher_round.xml"
    )

    fun applyLogoToUnsignedApk(
        unsignedApk: File,
        outputApk: File,
        logoBitmap: Bitmap
    ) {
        val scaledIcons = mutableMapOf<String, ByteArray>()
        for ((path, size) in ICON_TARGET_PATHS) {
            val scaled = Bitmap.createScaledBitmap(logoBitmap, size, size, true)
            val baos = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.PNG, 100, baos)
            scaledIcons[path] = baos.toByteArray()
        }

        val writtenEntries = mutableSetOf<String>()

        ZipInputStream(unsignedApk.inputStream().buffered()).use { zis ->
            ZipOutputStream(FileOutputStream(outputApk).buffered()).use { zos ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val name = entry.name

                    // Skip old signature files so apksigner can re-sign cleanly
                    if (name.startsWith("META-INF/") &&
                        (name.endsWith(".SF") || name.endsWith(".RSA") || name.endsWith(".DSA") || name == "META-INF/MANIFEST.MF")
                    ) {
                        zis.closeEntry()
                        entry = zis.nextEntry
                        continue
                    }

                    // Remove adaptive XML wrappers that override PNG launcher icons on Android 8+
                    if (name in ADAPTIVE_XML_PATHS) {
                        zis.closeEntry()
                        entry = zis.nextEntry
                        continue
                    }

                    val replacementBytes = scaledIcons[name]
                    if (replacementBytes != null) {
                        writeStoredOrDeflatedEntry(zos, name, replacementBytes, entry.method)
                        writtenEntries.add(name)
                    } else if (!entry.isDirectory) {
                        val bytes = zis.readBytes()
                        writeStoredOrDeflatedEntry(zos, name, bytes, entry.method)
                        writtenEntries.add(name)
                    }

                    zis.closeEntry()
                    entry = zis.nextEntry
                }

                // Ensure standard mipmap entries exist even if the template APK omitted them
                for ((path, bytes) in scaledIcons) {
                    if (path !in writtenEntries && path.startsWith("res/mipmap-")) {
                        writeStoredOrDeflatedEntry(zos, path, bytes, ZipEntry.STORED)
                    }
                }
            }
        }
    }

    private fun writeStoredOrDeflatedEntry(
        zos: ZipOutputStream,
        name: String,
        data: ByteArray,
        preferredMethod: Int
    ) {
        val newEntry = ZipEntry(name)
        if (preferredMethod == ZipEntry.STORED || name == "resources.arsc") {
            newEntry.method = ZipEntry.STORED
            newEntry.size = data.size.toLong()
            newEntry.compressedSize = data.size.toLong()
            val crc = CRC32()
            crc.update(data)
            newEntry.crc = crc.value
        } else {
            newEntry.method = ZipEntry.DEFLATED
        }
        zos.putNextEntry(newEntry)
        zos.write(data)
        zos.closeEntry()
    }
}
