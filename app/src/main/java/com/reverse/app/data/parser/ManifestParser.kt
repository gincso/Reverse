package com.reverse.app.data.parser

import com.reverse.app.data.model.ManifestComponent
import com.reverse.app.data.model.ManifestInfo
import com.reverse.app.data.model.ManifestPermission
import com.reverse.app.data.model.ManifestProvider
import com.reverse.app.data.model.ManifestUsesSdk
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Stack

object ManifestParser {

    private const val RES_NULL_TYPE = 0x0000
    private const val RES_STRING_POOL_TYPE = 0x0001
    private const val RES_XML_TYPE = 0x0003
    private const val RES_XML_START_NAMESPACE_TYPE = 0x0100
    private const val RES_XML_END_NAMESPACE_TYPE = 0x0101
    private const val RES_XML_START_ELEMENT_TYPE = 0x0102
    private const val RES_XML_END_ELEMENT_TYPE = 0x0103
    private const val RES_XML_CDATA_TYPE = 0x0104
    private const val RES_XML_RESOURCE_MAP_TYPE = 0x0180

    private const val TYPE_STRING = 0x03
    private const val TYPE_INT_DEC = 0x10
    private const val TYPE_INT_HEX = 0x11
    private const val TYPE_INT_BOOLEAN = 0x12

    fun parse(bytes: ByteArray): Result<ManifestInfo> = runCatching {
        val parser = AXmlParser(bytes)
        parser.parse()
        val attrs = parser.attributes
        ManifestInfo(
            packageName = attrs["package"].nullIfEmpty(),
            versionName = attrs["android:versionName"].nullIfEmpty(),
            versionCode = attrs["android:versionCode"]?.toIntOrNull(),
            compileSdkVersion = attrs["android:compileSdkVersion"]?.toIntOrNull(),
            compileSdkVersionCodename = attrs["android:compileSdkVersionCodename"].nullIfEmpty(),
            installLocation = attrs["android:installLocation"].nullIfEmpty(),
            rawXml = parser.xmlOutput,
            permissions = parser.permissions,
            activities = parser.activities,
            services = parser.services,
            receivers = parser.receivers,
            providers = parser.providers,
            usesSdk = parser.usesSdk,
            features = parser.features,
            libraries = parser.libraries,
        )
    }

    fun parseToXml(bytes: ByteArray): String? {
        return runCatching {
            val parser = AXmlParser(bytes)
            parser.parse()
            parser.xmlOutput
        }.getOrNull()
    }

    private fun String?.nullIfEmpty(): String? = if (this.isNullOrEmpty()) null else this

    private class AttributeBag {
        private val map = mutableMapOf<String, String>()

        fun put(name: String, value: String) { map[name] = value }
        fun getValue(name: String): String? = map[name]
        fun getAll(): Map<String, String> = map.toMap()
    }

    private class AXmlParser(private val bytes: ByteArray) {

        private var stringPool = mutableListOf<String>()
        private val namespaces = Stack<Pair<String, String>>()
        private val attrBag = AttributeBag()
        private val xmlBuilder = StringBuilder()
        private var indent = 0
        private var insideApplication = false

        val permissions = mutableListOf<ManifestPermission>()
        val activities = mutableListOf<ManifestComponent>()
        val services = mutableListOf<ManifestComponent>()
        val receivers = mutableListOf<ManifestComponent>()
        val providers = mutableListOf<ManifestProvider>()
        val features = mutableListOf<String>()
        val libraries = mutableListOf<String>()
        var usesSdk: ManifestUsesSdk? = null
        val attributes: Map<String, String> get() = attrBag.getAll()
        val xmlOutput: String get() = xmlBuilder.toString()

        fun parse() {
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val type = buffer.getShort().toInt() and 0xFFFF
            if (type != RES_XML_TYPE) {
                xmlBuilder.append("<!-- Not a valid Android Binary XML (type=0x")
                xmlBuilder.append(type.toString(16))
                xmlBuilder.append(") -->\n")
                return
            }
            buffer.getShort()
            val fileSize = buffer.getInt()

            while (buffer.position() < minOf(fileSize, bytes.size)) {
                processChunk(buffer)
            }
        }

        private fun processChunk(buffer: ByteBuffer) {
            val startPos = buffer.position()
            if (startPos + 8 > bytes.size) return

            val type = buffer.getShort().toInt() and 0xFFFF
            val headerSize = buffer.getShort().toInt() and 0xFFFF
            val chunkSize = buffer.getInt()

            if (chunkSize <= 0 || startPos + chunkSize > bytes.size) return

            when (type) {
                RES_STRING_POOL_TYPE -> readStringPool(buffer, startPos, headerSize, chunkSize)
                RES_XML_RESOURCE_MAP_TYPE -> { /* skip */ }
                RES_XML_START_NAMESPACE_TYPE -> readStartNamespace(buffer)
                RES_XML_END_NAMESPACE_TYPE -> readEndNamespace(buffer)
                RES_XML_START_ELEMENT_TYPE -> readStartElement(buffer)
                RES_XML_END_ELEMENT_TYPE -> readEndElement()
                RES_XML_CDATA_TYPE -> readCData(buffer)
            }

            buffer.position(startPos + chunkSize)
        }

        private fun readStringPool(buffer: ByteBuffer, startPos: Int, headerSize: Int, chunkSize: Int) {
            val stringCount = buffer.getInt()
            val styleCount = buffer.getInt()
            val flags = buffer.getInt()
            val stringsStart = buffer.getInt()
            val stylesStart = buffer.getInt()

            val isUtf8 = (flags and (1 shl 1)) != 0

            val offsets = IntArray(stringCount) { buffer.getInt() }
            // skip style offsets
            repeat(styleCount) { buffer.getInt() }

            stringPool = mutableListOf()
            val stringDataStart = startPos + stringsStart

            for (i in 0 until stringCount) {
                val offsetInPool = offsets[i]
                val str = if (isUtf8) {
                    readUtf8String(bytes, stringDataStart + offsetInPool)
                } else {
                    readUtf16String(bytes, stringDataStart + offsetInPool)
                }
                stringPool.add(str ?: "")
            }
        }

        private fun readUtf8String(data: ByteArray, offset: Int): String? {
            if (offset >= data.size) return null
            var pos = offset

            val charLen = readLeb128(data, pos).first
            pos += readLeb128(data, pos).second
            val byteLen = readLeb128(data, pos).first
            pos += readLeb128(data, pos).second

            if (pos + byteLen > data.size) return null
            val strBytes = data.copyOfRange(pos, pos + byteLen)
            pos += byteLen

            if (pos < data.size && data[pos] == 0.toByte()) pos++
            return String(strBytes, Charsets.UTF_8)
        }

        private fun readUtf16String(data: ByteArray, offset: Int): String? {
            if (offset + 2 > data.size) return null
            var pos = offset
            val charCount = (data[pos].toInt() and 0xFF) or ((data[pos + 1].toInt() and 0xFF) shl 8)
            pos += 2

            if (pos + charCount * 2 > data.size) return null
            val strBytes = data.copyOfRange(pos, pos + charCount * 2)
            pos += charCount * 2

            pos += 2
            return String(strBytes, Charsets.UTF_16LE)
        }

        private fun readLeb128(data: ByteArray, offset: Int): Pair<Int, Int> {
            var result = 0
            var shift = 0
            var pos = offset
            while (pos < data.size) {
                val byte = data[pos].toInt() and 0xFF
                result = result or ((byte and 0x7F) shl shift)
                shift += 7
                pos++
                if (byte and 0x80 == 0) break
            }
            return result to (pos - offset)
        }

        private fun readStartNamespace(buffer: ByteBuffer) {
            val prefixIdx = buffer.getInt()
            val uriIdx = buffer.getInt()
            val prefix = stringPool.getOrElse(prefixIdx) { "?" }
            val uri = stringPool.getOrElse(uriIdx) { "?" }
            namespaces.push(prefix to uri)
        }

        private fun readEndNamespace(buffer: ByteBuffer) {
            buffer.getInt()
            buffer.getInt()
            if (namespaces.isNotEmpty()) namespaces.pop()
        }

        private fun readStartElement(buffer: ByteBuffer) {
            val lineNumber = buffer.getInt()
            val commentIdx = buffer.getInt()
            val nsIdx = buffer.getInt()
            val nameIdx = buffer.getInt()

            val attrStartOffset = buffer.getShort().toInt() and 0xFFFF
            val attrSize = buffer.getShort().toInt() and 0xFFFF
            val attrCount = buffer.getShort().toInt() and 0xFFFF
            val idIndex = buffer.getShort().toInt() and 0xFFFF
            val classIndex = buffer.getShort().toInt() and 0xFFFF
            val styleIndex = buffer.getShort().toInt() and 0xFFFF

            val name = stringPool.getOrElse(nameIdx) { "unknown" }
            val ns = if (nsIdx >= 0) stringPool.getOrElse(nsIdx) { null } else null

            val attrs = mutableMapOf<String, String>()

            for (i in 0 until attrCount) {
                val attrNsIdx = buffer.getInt()
                val attrNameIdx = buffer.getInt()
                val attrRawIdx = buffer.getInt()
                val attrTypedSize = buffer.getShort().toInt() and 0xFFFF
                val reserved = buffer.get()
                val attrType = buffer.get().toInt() and 0xFF
                val attrData = buffer.getInt()

                val attrName = stringPool.getOrElse(attrNameIdx) { "?" }
                var attrValue: String

                attrValue = when (attrType) {
                    TYPE_STRING -> {
                        stringPool.getOrElse(attrData) { "?" }
                    }
                    TYPE_INT_DEC, TYPE_INT_HEX -> {
                        attrData.toString()
                    }
                    TYPE_INT_BOOLEAN -> {
                        if (attrData != 0) "true" else "false"
                    }
                    else -> {
                        if (attrRawIdx >= 0 && attrRawIdx < stringPool.size) {
                            stringPool[attrRawIdx]
                        } else {
                            "0x${attrData.toUInt().toString(16)}"
                        }
                    }
                }

                attrs[nameMap(attrName)] = attrValue
            }

            val prefix = if (ns != null) {
                namespaces.firstOrNull { it.second == ns }?.first?.plus(":") ?: ""
            } else ""

            xmlBuilder.append("  ".repeat(indent))
            xmlBuilder.append("<$prefix$name")
            for ((k, v) in attrs) {
                val attrPrefix = if (k.startsWith("android:") || k.startsWith("android:")) "" else ""
                val attrName = if (k.startsWith("android:") || k.contains(":")) k else k
                xmlBuilder.append("\n${"  ".repeat(indent + 1)}$attrName=\"$v\"")
            }
            xmlBuilder.append(">\n")
            indent++

            when (name) {
                "manifest" -> {
                    for ((k, v) in attrs) attrBag.put(k, v)
                }
                "application" -> {
                    insideApplication = true
                }
                "activity" -> {
                    val exported = attrs["android:exported"]?.toBooleanStrictOrNull()
                    val enabled = attrs["android:enabled"]?.toBooleanStrictOrNull()
                    activities.add(ManifestComponent(
                        name = attrs["android:name"] ?: "",
                        exported = exported,
                        enabled = enabled,
                    ))
                }
                "service" -> {
                    val exported = attrs["android:exported"]?.toBooleanStrictOrNull()
                    val enabled = attrs["android:enabled"]?.toBooleanStrictOrNull()
                    services.add(ManifestComponent(
                        name = attrs["android:name"] ?: "",
                        exported = exported,
                        enabled = enabled,
                    ))
                }
                "receiver" -> {
                    val exported = attrs["android:exported"]?.toBooleanStrictOrNull()
                    val enabled = attrs["android:enabled"]?.toBooleanStrictOrNull()
                    receivers.add(ManifestComponent(
                        name = attrs["android:name"] ?: "",
                        exported = exported,
                        enabled = enabled,
                    ))
                }
                "provider" -> {
                    providers.add(ManifestProvider(
                        name = attrs["android:name"] ?: "",
                        authorities = attrs["android:authorities"] ?: "",
                        exported = attrs["android:exported"]?.toBooleanStrictOrNull(),
                        readPermission = attrs["android:readPermission"],
                        writePermission = attrs["android:writePermission"],
                    ))
                }
                "uses-sdk" -> {
                    usesSdk = ManifestUsesSdk(
                        minSdk = attrs["android:minSdkVersion"]?.toIntOrNull(),
                        targetSdk = attrs["android:targetSdkVersion"]?.toIntOrNull(),
                        maxSdk = attrs["android:maxSdkVersion"]?.toIntOrNull(),
                    )
                }
                "uses-permission" -> {
                    permissions.add(ManifestPermission(
                        name = attrs["android:name"] ?: "",
                        protectionLevel = attrs["android:protectionLevel"],
                        label = attrs["android:label"],
                        description = attrs["android:description"],
                    ))
                }
                "uses-feature" -> {
                    attrs["android:name"]?.let { features.add(it) }
                }
                "uses-library" -> {
                    attrs["android:name"]?.let { libraries.add(it) }
                }
            }
        }

        private fun readEndElement() {
            indent--
            xmlBuilder.append("  ".repeat(indent))
            xmlBuilder.append("</>\n")
        }

        private fun readCData(buffer: ByteBuffer) {
            val dataIdx = buffer.getInt()
            val typedSize = buffer.getShort().toInt() and 0xFFFF
            buffer.get()
            val type = buffer.get().toInt() and 0xFF
            val data = buffer.getInt()

            val text = when (type) {
                TYPE_STRING -> stringPool.getOrElse(data) { "?" }
                else -> stringPool.getOrElse(dataIdx) { "" }
            }

            if (text.isNotBlank()) {
                xmlBuilder.append("  ".repeat(indent))
                xmlBuilder.append(text)
                xmlBuilder.append("\n")
            }
        }

        private fun nameMap(name: String): String {
            return when (name) {
                "name" -> "android:name"
                "label" -> "android:label"
                "icon" -> "android:icon"
                "versionCode" -> "android:versionCode"
                "versionName" -> "android:versionName"
                "package" -> "package"
                "minSdkVersion" -> "android:minSdkVersion"
                "targetSdkVersion" -> "android:targetSdkVersion"
                "maxSdkVersion" -> "android:maxSdkVersion"
                "exported" -> "android:exported"
                "enabled" -> "android:enabled"
                "permission" -> "android:permission"
                "authorities" -> "android:authorities"
                "readPermission" -> "android:readPermission"
                "writePermission" -> "android:writePermission"
                "protectionLevel" -> "android:protectionLevel"
                "description" -> "android:description"
                "compileSdkVersion" -> "android:compileSdkVersion"
                "compileSdkVersionCodename" -> "android:compileSdkVersionCodename"
                "installLocation" -> "android:installLocation"
                "theme" -> "android:theme"
                "launchMode" -> "android:launchMode"
                "configChanges" -> "android:configChanges"
                "screenOrientation" -> "android:screenOrientation"
                "windowSoftInputMode" -> "android:windowSoftInputMode"
                "allowBackup" -> "android:allowBackup"
                "supportsRtl" -> "android:supportsRtl"
                "targetPackage" -> "android:targetPackage"
                "required" -> "android:required"
                "glEsVersion" -> "android:glEsVersion"
                "host" -> "android:host"
                "scheme" -> "android:scheme"
                "pathPrefix" -> "android:pathPrefix"
                "mimeType" -> "android:mimeType"
                "pathPattern" -> "android:pathPattern"
                else -> name
            }
        }
    }
}
