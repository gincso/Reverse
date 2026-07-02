package com.reverse.app.data.model

data class ManifestInfo(
    val packageName: String?,
    val versionName: String?,
    val versionCode: Int?,
    val compileSdkVersion: Int?,
    val compileSdkVersionCodename: String?,
    val installLocation: String?,
    val rawXml: String,
    val permissions: List<ManifestPermission> = emptyList(),
    val activities: List<ManifestComponent> = emptyList(),
    val services: List<ManifestComponent> = emptyList(),
    val receivers: List<ManifestComponent> = emptyList(),
    val providers: List<ManifestProvider> = emptyList(),
    val usesSdk: ManifestUsesSdk? = null,
    val features: List<String> = emptyList(),
    val libraries: List<String> = emptyList(),
)

data class ManifestPermission(
    val name: String,
    val protectionLevel: String?,
    val label: String?,
    val description: String?,
)

data class ManifestComponent(
    val name: String,
    val exported: Boolean?,
    val enabled: Boolean?,
    val intentFilters: List<String> = emptyList(),
    val permissions: List<String> = emptyList(),
)

data class ManifestProvider(
    val name: String,
    val authorities: String,
    val exported: Boolean?,
    val readPermission: String?,
    val writePermission: String?,
)

data class ManifestUsesSdk(
    val minSdk: Int?,
    val targetSdk: Int?,
    val maxSdk: Int?,
)
