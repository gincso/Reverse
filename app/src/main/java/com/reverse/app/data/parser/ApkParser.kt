package com.reverse.app.data.parser

import com.reverse.app.data.model.ApkAnalysis
import com.reverse.app.data.model.ApkEntry
import com.reverse.app.data.model.ApkFileInfo
import com.reverse.app.data.model.CategorizedEntry
import com.reverse.app.data.model.EntryCategory
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

object ApkParser {

    fun analyze(filePath: String): Result<ApkAnalysis> = runCatching {
        val file = File(filePath)
        val zipFile = ZipFile(file)

        val entries = zipFile.entries().asSequence().map { entry ->
            ApkEntry(
                name = entry.name,
                size = entry.size,
                compressedSize = entry.compressedSize,
                method = if (entry.method == ZipEntry.STORED) "Stored" else "Deflated",
                crc = entry.crc,
            )
        }.toList()

        zipFile.close()

        val categorized = entries.map { entry ->
            CategorizedEntry(entry, categorizeEntry(entry.name))
        }

        val dexCount = categorized.count { it.category == EntryCategory.DEX }
        val libCount = categorized.count { it.category == EntryCategory.LIB }
        val hasNativeLibs = libCount > 0

        val manifestFile = zipFile.use { zf ->
            val manifestEntry = zf.getEntry("AndroidManifest.xml")
            manifestEntry?.let { zf.getInputStream(it).readBytes() }
        }

        val manifestXml = manifestFile?.let { bytes ->
            ManifestParser.parseToXml(bytes)
        }

        val rawManifestXml = manifestXml

        val packageName = extractManifestAttribute(rawManifestXml, "package")
        val versionName = extractManifestAttribute(rawManifestXml, "versionName")
        val versionCode = extractManifestAttribute(rawManifestXml, "versionCode")

        val analysis = ApkAnalysis(
            fileInfo = ApkFileInfo(
                filePath = file.absolutePath,
                fileName = file.name,
                fileSize = file.length(),
                lastModified = file.lastModified(),
            ),
            entries = entries,
            categorized = categorized,
            packageName = packageName,
            versionName = versionName,
            versionCode = versionCode,
            minSdk = extractSdkAttribute(rawManifestXml, "minSdkVersion"),
            targetSdk = extractSdkAttribute(rawManifestXml, "targetSdkVersion"),
            manifestXml = rawManifestXml ?: "Failed to parse manifest",
            dexCount = dexCount,
            libCount = libCount,
            hasNativeLibs = hasNativeLibs,
            totalClasses = 0,
        )

        analysis
    }

    private fun categorizeEntry(name: String): EntryCategory {
        return when {
            name.startsWith("classes") && name.endsWith(".dex") -> EntryCategory.DEX
            name == "AndroidManifest.xml" -> EntryCategory.MANIFEST
            name.startsWith("res/") || name.startsWith("resources.arsc") -> EntryCategory.RESOURCE
            name.startsWith("assets/") -> EntryCategory.ASSET
            name.startsWith("lib/") -> EntryCategory.LIB
            name.startsWith("META-INF/") && (
                    name.endsWith(".SF") || name.endsWith(".RSA") ||
                            name.endsWith(".MF") || name.contains("CERT")
                    ) -> EntryCategory.CERT
            name.startsWith("META-INF/") -> EntryCategory.META
            else -> EntryCategory.OTHER
        }
    }

    private fun extractManifestAttribute(xml: String?, attr: String): String? {
        if (xml == null) return null
        val regex = Regex("""$attr\s*=\s*"([^"]*)"""")
        return regex.find(xml)?.groupValues?.getOrNull(1)
    }

    private fun extractSdkAttribute(xml: String?, attr: String): String? {
        if (xml == null) return null
        val regex = Regex("""android:$attr\s*=\s*"([^"]*)"""")
        return regex.find(xml)?.groupValues?.getOrNull(1)
    }

    fun extractApk(filePath: String, destPath: String): Result<String> = runCatching {
        val src = File(filePath)
        val dest = File(destPath)
        src.copyTo(dest, overwrite = true)
        dest.absolutePath
    }
}
