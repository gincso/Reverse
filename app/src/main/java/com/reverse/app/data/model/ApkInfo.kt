package com.reverse.app.data.model

import java.util.zip.ZipEntry

data class ApkFileInfo(
    val filePath: String,
    val fileName: String,
    val fileSize: Long,
    val lastModified: Long,
)

data class ApkEntry(
    val name: String,
    val size: Long,
    val compressedSize: Long,
    val method: String,
    val crc: Long,
)

enum class EntryCategory {
    DEX, MANIFEST, RESOURCE, ASSET, LIB, CERT, META, OTHER
}

data class CategorizedEntry(
    val entry: ApkEntry,
    val category: EntryCategory,
)

data class ApkAnalysis(
    val fileInfo: ApkFileInfo,
    val entries: List<ApkEntry>,
    val categorized: List<CategorizedEntry>,
    val packageName: String?,
    val versionName: String?,
    val versionCode: String?,
    val minSdk: String?,
    val targetSdk: String?,
    val manifestXml: String?,
    val dexCount: Int,
    val libCount: Int,
    val hasNativeLibs: Boolean,
    val totalClasses: Int,
)

data class DexClassInfo(
    val descriptor: String,
    val methods: List<String>,
    val fields: List<String>,
)
