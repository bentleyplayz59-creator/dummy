package com.factory.dummyapk

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import com.android.apksig.ApkSigner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class DummyApkBuilder(private val context: Context) {

    companion object {
        private const val TEMPLATE_PKG = "com.dummytemplate.placeholder"
        private const val TEMPLATE_LABEL = "DummyTemplateAppNamePlaceholder0000000000000000"
    }

    fun buildSignedDummyApk(
        displayName: String,
        packageName: String,
        logoBitmap: Bitmap,
        outputFile: File
    ) {
        val unsignedFile = File(outputFile.parentFile, "unsigned_${outputFile.name}")
        val iconPngs = generateIconSet(logoBitmap)

        context.assets.open("template.apk").use { assetStream ->
            ZipInputStream(assetStream).use { zis ->
                ZipOutputStream(FileOutputStream(unsignedFile)).use { zos ->
                    var entry: ZipEntry? = zis.nextEntry
                    while (entry != null) {
                        val name = entry.name
                        if (!entry.isDirectory && !name.startsWith("META-INF/")) {
                            val rawBytes = zis.readBytes()
                            val finalBytes = when {
                                name == "AndroidManifest.xml" -> {
                                    patchBinaryXml(
                                        rawBytes,
                                        mapOf(
                                            TEMPLATE_PKG to packageName,
                                            TEMPLATE_LABEL to displayName
                                        )
                                    )
                                }
                                name == "resources.arsc" -> {
                                    patchResourcesArsc(
                                        rawBytes,
                                        mapOf(
                                            TEMPLATE_PKG to packageName,
                                            TEMPLATE_LABEL to displayName
                                        )
                                    )
                                }
                                name.contains("ic_launcher") && name.endsWith(".png") -> {
                                    selectIconForPath(name, iconPngs)
                                }
                                else -> rawBytes
                            }

                            val outEntry = ZipEntry(name)
                            if (name == "resources.arsc" || name.endsWith(".png")) {
                                outEntry.method = ZipEntry.STORED
                                outEntry.size = finalBytes.size.toLong()
                                outEntry.compressedSize = finalBytes.size.toLong()
                                val crc = CRC32().apply { update(finalBytes) }
                                outEntry.crc = crc.value
                            } else {
                                outEntry.method = ZipEntry.DEFLATED
                            }

                            zos.putNextEntry(outEntry)
                            zos.write(finalBytes)
                            zos.closeEntry()
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            }
        }

        val (privateKey, cert) = generateEphemeralSigningCredentials()
        val signerConfig = ApkSigner.SignerConfig.Builder(
            "DUMMY",
            privateKey,
            listOf(cert)
        ).build()

        val signer = ApkSigner.Builder(listOf(signerConfig))
            .setInputApk(unsignedFile)
            .setOutputApk(outputFile)
            .setV1SigningEnabled(true)
            .setV2SigningEnabled(true)
            .setV3SigningEnabled(true)
            .build()

        signer.sign()
        unsignedFile.delete()
    }

    private fun generateIconSet(source: Bitmap): Map<String, ByteArray> {
        val densities = mapOf(
            "mdpi" to 48,
            "hdpi" to 72,
            "xhdpi" to 96,
            "xxhdpi" to 144,
            "xxxhdpi" to 192
        )
        val out = mutableMapOf<String, ByteArray>()
        for ((key, px) in densities) {
            val scaled = Bitmap.createScaledBitmap(source, px, px, true)
            val rounded = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(rounded)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            val rect = RectF(0f, 0f, px.toFloat(), px.toFloat())
            val radius = px * 0.18f
            canvas.drawRoundRect(rect, radius, radius, paint)
            paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
            canvas.drawBitmap(scaled, 0f, 0f, paint)

            val baos = ByteArrayOutputStream()
            rounded.compress(Bitmap.CompressFormat.PNG, 100, baos)
            out[key] = baos.toByteArray()
        }
        return out
    }

    private fun selectIconForPath(path: String, icons: Map<String, ByteArray>): ByteArray {
        return when {
            path.contains("xxxhdpi") -> icons.getValue("xxxhdpi")
            path.contains("xxhdpi") -> icons.getValue("xxhdpi")
            path.contains("xhdpi") -> icons.getValue("xhdpi")
            path.contains("hdpi") -> icons.getValue("hdpi")
            else -> icons.getValue("mdpi")
        }
    }

    /**
     * Patches the ResStringPool chunk inside a compiled Android binary XML file.
     */
    private fun patchBinaryXml(xmlBytes: ByteArray, replacements: Map<String, String>): ByteArray {
        val buf = ByteBuffer.wrap(xmlBytes).order(ByteOrder.LITTLE_ENDIAN)
        val fileType = buf.short.toInt() and 0xFFFF
        val fileHeaderSize = buf.short.toInt() and 0xFFFF
        if (fileType != 0x0003) return xmlBytes

        val poolOffset = fileHeaderSize
        val poolType = buf.getShort(poolOffset).toInt() and 0xFFFF
        if (poolType != 0x0001) return xmlBytes

        val oldPoolSize = buf.getInt(poolOffset + 4)
        val oldPoolBytes = xmlBytes.copyOfRange(poolOffset, poolOffset + oldPoolSize)
        val newPoolBytes = rebuildStringPool(oldPoolBytes, replacements)

        val delta = newPoolBytes.size - oldPoolSize
        val result = ByteArray(xmlBytes.size + delta)
        System.arraycopy(xmlBytes, 0, result, 0, poolOffset)
        System.arraycopy(newPoolBytes, 0, result, poolOffset, newPoolBytes.size)
        val tailStart = poolOffset + oldPoolSize
        System.arraycopy(xmlBytes, tailStart, result, poolOffset + newPoolBytes.size, xmlBytes.size - tailStart)

        ByteBuffer.wrap(result).order(ByteOrder.LITTLE_ENDIAN).putInt(4, result.size)
        return result
    }

    /**
     * Patches the global ResStringPool chunk inside resources.arsc.
     */
    private fun patchResourcesArsc(arscBytes: ByteArray, replacements: Map<String, String>): ByteArray {
        val buf = ByteBuffer.wrap(arscBytes).order(ByteOrder.LITTLE_ENDIAN)
        val fileType = buf.short.toInt() and 0xFFFF
        val fileHeaderSize = buf.short.toInt() and 0xFFFF
        if (fileType != 0x0002) return arscBytes

        val poolOffset = fileHeaderSize
        val poolType = buf.getShort(poolOffset).toInt() and 0xFFFF
        if (poolType != 0x0001) return arscBytes

        val oldPoolSize = buf.getInt(poolOffset + 4)
        val oldPoolBytes = arscBytes.copyOfRange(poolOffset, poolOffset + oldPoolSize)
        val newPoolBytes = rebuildStringPool(oldPoolBytes, replacements)

        val delta = newPoolBytes.size - oldPoolSize
        val result = ByteArray(arscBytes.size + delta)
        System.arraycopy(arscBytes, 0, result, 0, poolOffset)
        System.arraycopy(newPoolBytes, 0, result, poolOffset, newPoolBytes.size)
        val tailStart = poolOffset + oldPoolSize
        System.arraycopy(arscBytes, tailStart, result, poolOffset + newPoolBytes.size, arscBytes.size - tailStart)

        ByteBuffer.wrap(result).order(ByteOrder.LITTLE_ENDIAN).putInt(4, result.size)
        return result
    }

    private fun rebuildStringPool(poolBytes: ByteArray, replacements: Map<String, String>): ByteArray {
        val buf = ByteBuffer.wrap(poolBytes).order(ByteOrder.LITTLE_ENDIAN)
        val headerSize = buf.getShort(2).toInt() and 0xFFFF
        val stringCount = buf.getInt(8)
        val styleCount = buf.getInt(12)
        val flags = buf.getInt(16)
        val stringsStart = buf.getInt(20)
        val stylesStart = buf.getInt(24)
        val isUtf8 = (flags and (1 shl 8)) != 0

        val offsets = IntArray(stringCount) { i ->
            buf.getInt(headerSize + i * 4)
        }

        val strings = Array(stringCount) { i ->
            val pos = stringsStart + offsets[i]
            val original = if (isUtf8) readUtf8String(poolBytes, pos) else readUtf16String(poolBytes, pos)
            var updated = original
            for ((target, replacement) in replacements) {
                if (updated.contains(target)) {
                    updated = updated.replace(target, replacement)
                }
            }
            updated
        }

        val encodedStrings = ByteArrayOutputStream()
        val newOffsets = IntArray(stringCount)
        for (i in 0 until stringCount) {
            newOffsets[i] = encodedStrings.size()
            if (isUtf8) {
                writeUtf8String(encodedStrings, strings[i])
            } else {
                writeUtf16String(encodedStrings, strings[i])
            }
        }
        while (encodedStrings.size() % 4 != 0) {
            encodedStrings.write(0)
        }

        val stylesBytes = if (styleCount > 0 && stylesStart > 0 && stylesStart < poolBytes.size) {
            poolBytes.copyOfRange(stylesStart, poolBytes.size)
        } else {
            ByteArray(0)
        }

        val newStringsData = encodedStrings.toByteArray()
        val newStringsStart = headerSize + (stringCount + styleCount) * 4
        val newStylesStart = if (styleCount > 0) newStringsStart + newStringsData.size else 0
        val newTotalSize = newStringsStart + newStringsData.size + stylesBytes.size

        val out = ByteBuffer.allocate(newTotalSize).order(ByteOrder.LITTLE_ENDIAN)
        out.put(poolBytes, 0, headerSize)
        out.putInt(4, newTotalSize)
        out.putInt(20, newStringsStart)
        out.putInt(24, newStylesStart)

        for (off in newOffsets) {
            out.putInt(off)
        }
        if (styleCount > 0) {
            val styleOffsetsStart = headerSize + stringCount * 4
            out.put(poolBytes, styleOffsetsStart, styleCount * 4)
        }
        out.put(newStringsData)
        out.put(stylesBytes)
        return out.array()
    }

    private fun readUtf8String(data: ByteArray, offset: Int): String {
        var p = offset
        val u16Len = data[p].toInt() and 0xFF
        p += if ((u16Len and 0x80) != 0) 2 else 1
        var byteLen = data[p].toInt() and 0xFF
        p += 1
        if ((byteLen and 0x80) != 0) {
            byteLen = ((byteLen and 0x7F) shl 8) or (data[p].toInt() and 0xFF)
            p += 1
        }
        return String(data, p, byteLen, StandardCharsets.UTF_8)
    }

    private fun writeUtf8String(out: ByteArrayOutputStream, value: String) {
        val utf8 = value.toByteArray(StandardCharsets.UTF_8)
        writeVarLen8(out, value.length)
        writeVarLen8(out, utf8.size)
        out.write(utf8)
        out.write(0)
    }

    private fun writeVarLen8(out: ByteArrayOutputStream, len: Int) {
        if (len >= 0x80) {
            out.write(((len shr 8) and 0x7F) or 0x80)
            out.write(len and 0xFF)
        } else {
            out.write(len)
        }
    }

    private fun readUtf16String(data: ByteArray, offset: Int): String {
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        var p = offset
        var len = buf.getShort(p).toInt() and 0xFFFF
        p += 2
        if ((len and 0x8000) != 0) {
            len = ((len and 0x7FFF) shl 16) or (buf.getShort(p).toInt() and 0xFFFF)
            p += 2
        }
        return String(data, p, len * 2, StandardCharsets.UTF_16LE)
    }

    private fun writeUtf16String(out: ByteArrayOutputStream, value: String) {
        val len = value.length
        if (len >= 0x8000) {
            val hi = ((len shr 16) and 0x7FFF) or 0x8000
            val lo = len and 0xFFFF
            out.write(hi and 0xFF)
            out.write((hi shr 8) and 0xFF)
            out.write(lo and 0xFF)
            out.write((lo shr 8) and 0xFF)
        } else {
            out.write(len and 0xFF)
            out.write((len shr 8) and 0xFF)
        }
        out.write(value.toByteArray(StandardCharsets.UTF_16LE))
        out.write(0)
        out.write(0)
    }

    /**
     * Generates a self-signed X.509 certificate and RSA keypair directly on Android
     * without requiring external BouncyCastle dependencies.
     */
    private fun generateEphemeralSigningCredentials(): Pair<PrivateKey, X509Certificate> {
        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(2048)
        val kp = kpg.generateKeyPair()

        val pubKeyDer = kp.public.encoded
        val serialBytes = ByteArray(8).apply {
            java.security.SecureRandom().nextBytes(this)
            this[0] = (this[0].toInt() and 0x7F).toByte()
            if (this[0].toInt() == 0) this[0] = 1
        }

        val dn = derSequence(
            derSet(
                derSequence(
                    derOid(byteArrayOf(0x55, 0x04, 0x03)),
                    derUtf8String("DummyApp")
                )
            )
        )

        val validity = derSequence(
            derUtcTime("240101000000Z"),
            derUtcTime("491231235959Z")
        )

        val sha256WithRsaAlgId = derSequence(
            derOid(byteArrayOf(0x2A, 0x86.toByte(), 0x48, 0x86.toByte(), 0xF7.toByte(), 0x0D, 0x01, 0x01, 0x0B)),
            byteArrayOf(0x05, 0x00)
        )

        val tbsCert = derSequence(
            derExplicitTag(0, derInteger(byteArrayOf(0x02))),
            derInteger(serialBytes),
            sha256WithRsaAlgId,
            dn,
            validity,
            dn,
            pubKeyDer
        )

        val sig = java.security.Signature.getInstance("SHA256withRSA").apply {
            initSign(kp.private)
            update(tbsCert)
        }.sign()

        val certDer = derSequence(
            tbsCert,
            sha256WithRsaAlgId,
            derBitString(sig)
        )

        val cf = CertificateFactory.getInstance("X.509")
        val cert = cf.generateCertificate(ByteArrayInputStream(certDer)) as X509Certificate
        return Pair(kp.private, cert)
    }

    private fun derLength(len: Int): ByteArray = when {
        len < 0x80 -> byteArrayOf(len.toByte())
        len <= 0xFF -> byteArrayOf(0x81.toByte(), len.toByte())
        else -> byteArrayOf(0x82.toByte(), (len shr 8).toByte(), len.toByte())
    }

    private fun derWrap(tag: Int, content: ByteArray): ByteArray {
        val lenBytes = derLength(content.size)
        return byteArrayOf(tag.toByte()) + lenBytes + content
    }

    private fun derSequence(vararg items: ByteArray): ByteArray {
        val baos = ByteArrayOutputStream()
        items.forEach { baos.write(it) }
        return derWrap(0x30, baos.toByteArray())
    }

    private fun derSet(vararg items: ByteArray): ByteArray {
        val baos = ByteArrayOutputStream()
        items.forEach { baos.write(it) }
        return derWrap(0x31, baos.toByteArray())
    }

    private fun derExplicitTag(tagNum: Int, content: ByteArray): ByteArray =
        derWrap(0xA0 or tagNum, content)

    private fun derInteger(bytes: ByteArray): ByteArray {
        val padded = if ((bytes[0].toInt() and 0x80) != 0) byteArrayOf(0x00) + bytes else bytes
        return derWrap(0x02, padded)
    }

    private fun derBitString(bytes: ByteArray): ByteArray =
        derWrap(0x03, byteArrayOf(0x00) + bytes)

    private fun derOid(oidBytes: ByteArray): ByteArray =
        derWrap(0x06, oidBytes)

    private fun derUtf8String(str: String): ByteArray =
        derWrap(0x0C, str.toByteArray(StandardCharsets.UTF_8))

    private fun derUtcTime(utc: String): ByteArray =
        derWrap(0x17, utc.toByteArray(StandardCharsets.US_ASCII))
}
