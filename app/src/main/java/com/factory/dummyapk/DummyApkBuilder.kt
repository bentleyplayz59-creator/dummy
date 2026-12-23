package com.factory.dummyapk

import android.content.Context
import android.graphics.Bitmap
import com.android.apksig.ApkSigner
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.Date
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class DummyApkBuilder(private val context: Context) {

    fun buildSignedDummyApk(
        appName: String,
        packageName: String,
        logoBitmap: Bitmap,
        outputApk: File
    ) {
        val unsignedApk = File(context.cacheDir, "unsigned_${System.nanoTime()}.apk")
        val templateBytes = context.assets.open("dummy_template.apk").use { it.readBytes() }

        val logoPngBytes = ByteArrayOutputStream().use { out ->
            logoBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }

        val patchedManifest = BinaryXmlPatcher.patchManifest(
            manifestBytes = extractEntry(templateBytes, "AndroidManifest.xml"),
            newPackageName = packageName,
            newAppLabel = appName
        )

        val patchedArsc = ArscStringPatcher.patchResourcesArsc(
            arscBytes = extractEntry(templateBytes, "resources.arsc"),
            newAppLabel = appName
        )

        ZipOutputStream(FileOutputStream(unsignedApk)).use { zos ->
            ZipInputStream(templateBytes.inputStream()).use { zis ->
                var entry: ZipEntry? = zis.nextEntry
                while (entry != null) {
                    val name = entry.name
                    if (!name.startsWith("META-INF/")) {
                        val entryBytes = when {
                            name == "AndroidManifest.xml" -> patchedManifest
                            name == "resources.arsc" -> patchedArsc
                            name.contains("ic_launcher") && name.endsWith(".png") -> logoPngBytes
                            else -> zis.readBytes()
                        }

                        val outEntry = ZipEntry(name)
                        if (name == "resources.arsc" || name.endsWith(".png")) {
                            outEntry.method = ZipEntry.STORED
                            outEntry.size = entryBytes.size.toLong()
                            outEntry.compressedSize = entryBytes.size.toLong()
                            val crc = CRC32().apply { update(entryBytes) }
                            outEntry.crc = crc.value
                        } else {
                            outEntry.method = ZipEntry.DEFLATED
                        }

                        zos.putNextEntry(outEntry)
                        zos.write(entryBytes)
                        zos.closeEntry()
                    }
                    entry = zis.nextEntry
                }
            }
        }

        val (privateKey, cert) = generateSelfSignedCert()
        val signerConfig = ApkSigner.SignerConfig.Builder(
            "dummy",
            privateKey,
            listOf(cert)
        ).build()

        val signer = ApkSigner.Builder(listOf(signerConfig))
            .setInputApk(unsignedApk)
            .setOutputApk(outputApk)
            .setV1SigningEnabled(true)
            .setV2SigningEnabled(true)
            .setV3SigningEnabled(true)
            .build()

        signer.sign()
        unsignedApk.delete()
    }

    private fun extractEntry(zipBytes: ByteArray, targetName: String): ByteArray {
        ZipInputStream(zipBytes.inputStream()).use { zis ->
            var entry: ZipEntry? = zis.nextEntry
            while (entry != null) {
                if (entry.name == targetName) {
                    return zis.readBytes()
                }
                entry = zis.nextEntry
            }
        }
        throw IllegalStateException("Missing $targetName in dummy_template.apk")
    }

    private fun generateSelfSignedCert(): Pair<PrivateKey, X509Certificate> {
        val kpg = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }
        val keyPair = kpg.generateKeyPair()
        val now = System.currentTimeMillis()
        val start = Date(now - 86_400_000L)
        val end = Date(now + 3650L * 86_400_000L)
        val dn = X500Name("CN=DummyApp, O=DummyFactory, C=US")

        val certBuilder = JcaX509v3CertificateBuilder(
            dn,
            BigInteger.valueOf(now),
            start,
            end,
            dn,
            keyPair.public
        )
        val signer = JcaContentSignerBuilder("SHA256withRSA").build(keyPair.private)
        val cert = JcaX509CertificateConverter().getCertificate(certBuilder.build(signer))
        return keyPair.private to cert
    }
}

object BinaryXmlPatcher {
    private const val CHUNK_XML = 0x0003
    private const val CHUNK_STRING_POOL = 0x0001
    private const val FLAG_UTF8 = 1 shl 8

    fun patchManifest(
        manifestBytes: ByteArray,
        newPackageName: String,
        newAppLabel: String
    ): ByteArray {
        return StringPoolEditor.replaceStrings(manifestBytes, CHUNK_XML) { old ->
            when (old) {
                "com.template.dummyplaceholder" -> newPackageName
                "com.template.dummyplaceholder.MainActivity" -> "$newPackageName.MainActivity"
                "DUMMY_TEMPLATE_LABEL" -> newAppLabel
                else -> old
            }
        }
    }
}

object ArscStringPatcher {
    private const val CHUNK_TABLE = 0x0002

    fun patchResourcesArsc(arscBytes: ByteArray, newAppLabel: String): ByteArray {
        return StringPoolEditor.replaceStrings(arscBytes, CHUNK_TABLE) { old ->
            if (old == "DUMMY_TEMPLATE_LABEL") newAppLabel else old
        }
    }
}

object StringPoolEditor {
    private const val CHUNK_STRING_POOL = 0x0001
    private const val FLAG_UTF8 = 1 shl 8

    fun replaceStrings(
        fileBytes: ByteArray,
        expectedRootType: Int,
        transform: (String) -> String
    ): ByteArray {
        val buf = ByteBuffer.wrap(fileBytes).order(ByteOrder.LITTLE_ENDIAN)
        val rootType = buf.getShort(0).toInt() and 0xFFFF
        val rootHeaderSize = buf.getShort(2).toInt() and 0xFFFF
        if (rootType != expectedRootType) return fileBytes

        val poolOffset = rootHeaderSize
        val poolType = buf.getShort(poolOffset).toInt() and 0xFFFF
        if (poolType != CHUNK_STRING_POOL) return fileBytes

        val poolHeaderSize = buf.getShort(poolOffset + 2).toInt() and 0xFFFF
        val oldPoolChunkSize = buf.getInt(poolOffset + 4)
        val stringCount = buf.getInt(poolOffset + 8)
        val styleCount = buf.getInt(poolOffset + 12)
        val flags = buf.getInt(poolOffset + 16)
        val stringsStart = buf.getInt(poolOffset + 20)
        val stylesStart = buf.getInt(poolOffset + 24)
        val isUtf8 = (flags and FLAG_UTF8) != 0

        val offsetsBase = poolOffset + poolHeaderSize
        val stringsDataBase = poolOffset + stringsStart

        val decodedStrings = ArrayList<String>(stringCount)
        for (i in 0 until stringCount) {
            val strRelOffset = buf.getInt(offsetsBase + i * 4)
            val pos = stringsDataBase + strRelOffset
            decodedStrings.add(readString(fileBytes, pos, isUtf8))
        }

        val updatedStrings = decodedStrings.map(transform)

        val newStringsStream = ByteArrayOutputStream()
        val newOffsets = IntArray(stringCount)

        for (i in 0 until stringCount) {
            newOffsets[i] = newStringsStream.size()
            writeString(newStringsStream, updatedStrings[i], isUtf8)
        }
        while (newStringsStream.size() % 4 != 0) {
            newStringsStream.write(0)
        }

        val newStringsBytes = newStringsStream.toByteArray()
        val oldStylesSize = if (styleCount > 0 && stylesStart > 0) {
            oldPoolChunkSize - stylesStart
        } else {
            0
        }
        val oldStylesBytes = if (oldStylesSize > 0) {
            fileBytes.copyOfRange(poolOffset + stylesStart, poolOffset + oldPoolChunkSize)
        } else {
            ByteArray(0)
        }

        val newStringsStart = poolHeaderSize + (stringCount * 4) + (styleCount * 4)
        val newStylesStart = if (oldStylesSize > 0) newStringsStart + newStringsBytes.size else 0
        val newPoolChunkSize = newStringsStart + newStringsBytes.size + oldStylesBytes.size

        val poolOut = ByteArrayOutputStream()
        val headerBuf = ByteBuffer.allocate(poolHeaderSize).order(ByteOrder.LITTLE_ENDIAN)
        headerBuf.putShort(CHUNK_STRING_POOL.toShort())
        headerBuf.putShort(poolHeaderSize.toShort())
        headerBuf.putInt(newPoolChunkSize)
        headerBuf.putInt(stringCount)
        headerBuf.putInt(styleCount)
        headerBuf.putInt(flags)
        headerBuf.putInt(newStringsStart)
        headerBuf.putInt(newStylesStart)
        poolOut.write(headerBuf.array())

        val offBuf = ByteBuffer.allocate(stringCount * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (off in newOffsets) offBuf.putInt(off)
        poolOut.write(offBuf.array())

        if (styleCount > 0) {
            val styleOffStart = offsetsBase + stringCount * 4
            poolOut.write(fileBytes, styleOffStart, styleCount * 4)
        }

        poolOut.write(newStringsBytes)
        poolOut.write(oldStylesBytes)

        val newPoolBytes = poolOut.toByteArray()
        val tailOffset = poolOffset + oldPoolChunkSize
        val tailBytes = fileBytes.copyOfRange(tailOffset, fileBytes.size)

        val totalNewSize = rootHeaderSize + newPoolBytes.size + tailBytes.size
        val finalOut = ByteArrayOutputStream(totalNewSize)

        val rootHeaderCopy = fileBytes.copyOfRange(0, rootHeaderSize)
        ByteBuffer.wrap(rootHeaderCopy).order(ByteOrder.LITTLE_ENDIAN).putInt(4, totalNewSize)

        finalOut.write(rootHeaderCopy)
        finalOut.write(newPoolBytes)
        finalOut.write(tailBytes)
        return finalOut.toByteArray()
    }

    private fun readString(data: ByteArray, offset: Int, isUtf8: Boolean): String {
        var p = offset
        if (isUtf8) {
            val charLen = data[p].toInt() and 0xFF
            p += if ((charLen and 0x80) != 0) 2 else 1
            var byteLen = data[p].toInt() and 0xFF
            if ((byteLen and 0x80) != 0) {
                byteLen = ((byteLen and 0x7F) shl 8) or (data[p + 1].toInt() and 0xFF)
                p += 2
            } else {
                p += 1
            }
            return String(data, p, byteLen, StandardCharsets.UTF_8)
        } else {
            val b0 = data[p].toInt() and 0xFF
            val b1 = data[p + 1].toInt() and 0xFF
            var charLen = b0 or (b1 shl 8)
            if ((charLen and 0x8000) != 0) {
                val b2 = data[p + 2].toInt() and 0xFF
                val b3 = data[p + 3].toInt() and 0xFF
                charLen = ((charLen and 0x7FFF) shl 16) or (b2 or (b3 shl 8))
                p += 4
            } else {
                p += 2
            }
            return String(data, p, charLen * 2, StandardCharsets.UTF_16LE)
        }
    }

    private fun writeString(out: ByteArrayOutputStream, value: String, isUtf8: Boolean) {
        if (isUtf8) {
            val utf8 = value.toByteArray(StandardCharsets.UTF_8)
            writeUtf8Len(out, value.length)
            writeUtf8Len(out, utf8.size)
            out.write(utf8)
            out.write(0)
        } else {
            val utf16 = value.toByteArray(StandardCharsets.UTF_16LE)
            writeUtf16Len(out, value.length)
            out.write(utf16)
            out.write(0)
            out.write(0)
        }
    }

    private fun writeUtf8Len(out: ByteArrayOutputStream, len: Int) {
        if (len >= 0x80) {
            out.write(((len shr 8) and 0x7F) or 0x80)
            out.write(len and 0xFF)
        } else {
            out.write(len)
        }
    }

    private fun writeUtf16Len(out: ByteArrayOutputStream, len: Int) {
        if (len >= 0x8000) {
            out.write(((len shr 16) and 0x7F) or 0x80)
            out.write((len shr 8) and 0xFF)
            out.write(len and 0xFF)
        } else {
            out.write(len and 0xFF)
            out.write((len shr 8) and 0xFF)
        }
    }
}
