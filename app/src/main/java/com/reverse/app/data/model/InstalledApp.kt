package com.reverse.app.data.model

import android.graphics.drawable.Drawable

data class InstalledApp(
    val packageName: String,
    val appName: String,
    val versionName: String,
    val versionCode: Long,
    val apkPath: String,
    val minSdk: Int,
    val targetSdk: Int,
    val icon: Drawable?,
    val firstInstallTime: Long,
    val lastUpdateTime: Long,
    val isSystemApp: Boolean,
    val isEnabled: Boolean,
    val permissions: List<String> = emptyList(),
    val activities: List<String> = emptyList(),
    val services: List<String> = emptyList(),
    val receivers: List<String> = emptyList(),
    val providers: List<String> = emptyList(),
    val signatures: List<String> = emptyList(),
    val features: List<String> = emptyList(),
)

data class AppDetail(
    val appName: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val apkPath: String,
    val minSdk: Int,
    val targetSdk: Int,
    val isSystemApp: Boolean,
    val isEnabled: Boolean,
    val installTime: String,
    val updateTime: String,
    val permissions: List<String>,
    val activities: List<String>,
    val services: List<String>,
    val receivers: List<String>,
    val providers: List<String>,
    val signatures: List<String>,
    val features: List<String>,
    val dexClasses: Int,
    val apkSize: Long,
)
