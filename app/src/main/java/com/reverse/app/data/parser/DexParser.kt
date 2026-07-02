package com.reverse.app.data.parser

import android.util.Log
import com.reverse.app.data.model.DexClassInfo
import dalvik.system.DexFile
import java.io.File

object DexParser {

    private const val TAG = "DexParser"

    fun getClassList(apkPath: String): Result<List<DexClassInfo>> = runCatching {
        val classes = mutableListOf<DexClassInfo>()
        val dexFile = DexFile(File(apkPath))
        val entries = dexFile.entries()

        while (entries.hasMoreElements()) {
            val className = entries.nextElement()
            try {
                val clazz = dexFile.loadClass(className, null)
                if (clazz != null) {
                    val methods = clazz.declaredMethods.map { m ->
                        "${m.name}(${m.parameterTypes.joinToString(", ") { it.simpleName }})"
                    }
                    val fields = clazz.declaredFields.map { f ->
                        "${f.type.simpleName} ${f.name}"
                    }
                    classes.add(
                        DexClassInfo(
                            descriptor = className,
                            methods = methods,
                            fields = fields,
                        )
                    )
                } else {
                    classes.add(DexClassInfo(descriptor = className, methods = emptyList(), fields = emptyList()))
                }
            } catch (e: Exception) {
                classes.add(DexClassInfo(descriptor = className, methods = emptyList(), fields = emptyList()))
            }
        }

        dexFile.close()
        classes
    }

    fun getSimpleClassList(apkPath: String): Result<List<String>> = runCatching {
        val classes = mutableListOf<String>()
        val dexFile = DexFile(File(apkPath))
        val entries = dexFile.entries()
        while (entries.hasMoreElements()) {
            classes.add(entries.nextElement())
        }
        dexFile.close()
        classes.sorted()
    }

    fun extractStrings(apkPath: String): Result<List<String>> = runCatching {
        val strings = mutableSetOf<String>()
        val dexFile = DexFile(File(apkPath))
        val entries = dexFile.entries()
        val fileName = File(apkPath).nameWithoutExtension

        var dexNumber = 0
        val dexFile2 = File(apkPath)
        if (dexFile2.exists()) {
            val raw = dexFile2.readBytes()
            val stringOffsets = extractDexStrings(raw)
            strings.addAll(stringOffsets)
        }

        dexFile.close()
        strings.sorted()
    }

    private fun extractDexStrings(dexData: ByteArray): List<String> {
        val result = mutableListOf<String>()
        try {
            if (dexData.size < 40) return result
            val dexHeader = java.nio.ByteBuffer.wrap(dexData).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            val magic = ByteArray(8)
            dexHeader.get(magic)
            val checksum = dexHeader.getInt()
            val signature = ByteArray(20)
            dexHeader.get(signature)
            val fileSize = dexHeader.getInt()
            val headerSize = dexHeader.getInt()
            val endianTag = dexHeader.getInt()
            val linkSize = dexHeader.getInt()
            val linkOff = dexHeader.getInt()
            val mapOff = dexHeader.getInt()
            val stringIdsSize = dexHeader.getInt()
            val stringIdsOff = dexHeader.getInt()

            if (stringIdsOff <= 0 || stringIdsSize <= 0) return result

            for (i in 0 until minOf(stringIdsSize, 5000)) {
                val strOffPos = stringIdsOff + i * 4
                if (strOffPos + 4 > dexData.size) break
                val strOff = java.nio.ByteBuffer.wrap(dexData, strOffPos, 4)
                    .order(java.nio.ByteOrder.LITTLE_ENDIAN).int
                if (strOff <= 0 || strOff >= dexData.size) continue

                try {
                    val len = java.nio.ByteBuffer.wrap(dexData, strOff, 4)
                        .order(java.nio.ByteOrder.LITTLE_ENDIAN).int
                    val ulebLen = if (len and 0xFF < 0x80) 1 else if (len and 0xFF < 0x4000) 2 else 3

                    var actualLen = len
                    var actualOffset = strOff
                    val firstByte = dexData[strOff].toInt() and 0xFF
                    if (firstByte < 0x80) {
                        actualLen = firstByte
                        actualOffset = strOff + 1
                    } else {
                        var value = 0
                        var shift = 0
                        var pos = strOff
                        while (pos < dexData.size) {
                            val b = dexData[pos].toInt() and 0xFF
                            value = value or ((b and 0x7F) shl shift)
                            shift += 7
                            pos++
                            if (b and 0x80 == 0) break
                        }
                        actualLen = value
                        actualOffset = pos
                    }

                    if (actualOffset + actualLen > dexData.size) continue
                    if (actualLen > 0 && actualLen < 256) {
                        val strBytes = dexData.copyOfRange(actualOffset, actualOffset + actualLen)
                        val str = String(strBytes, Charsets.UTF_8)
                        if (str.all { it.isLetterOrDigit() || it.isWhitespace() || it in "._-/:;!?@#$%^&*()[]{}<>+=|~`'\"," }) {
                            result.add(str)
                        }
                    }
                } catch (_: Exception) {}
            }
        } catch (_: Exception) {}

        return result.distinct().sorted()
    }

    fun countDexFiles(apkPath: String): Int {
        return try {
            val zipFile = java.util.zip.ZipFile(apkPath)
            val count = zipFile.entries().asSequence().count { it.name.startsWith("classes") && it.name.endsWith(".dex") }
            zipFile.close()
            count
        } catch (e: Exception) {
            0
        }
    }
}
