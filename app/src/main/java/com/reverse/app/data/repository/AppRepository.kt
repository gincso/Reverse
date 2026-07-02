package com.reverse.app.data.repository

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ProviderInfo
import android.content.pm.Signature
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.Base64
import com.reverse.app.data.model.AppDetail
import com.reverse.app.data.model.DexClassInfo
import com.reverse.app.data.model.InstalledApp
import com.reverse.app.data.parser.DexParser
import java.io.File
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.jar.JarFile

class AppRepository(private val packageManager: PackageManager) {

    fun getInstalledApps(): List<InstalledApp> {
        val apps = mutableListOf<InstalledApp>()

        val flags = PackageManager.GET_PERMISSIONS or
                PackageManager.GET_ACTIVITIES or
                PackageManager.GET_SERVICES or
                PackageManager.GET_RECEIVERS or
                PackageManager.GET_PROVIDERS or
                PackageManager.GET_CONFIGURATIONS or
                PackageManager.GET_SIGNATURES

        val packages = packageManager.getInstalledPackages(flags)

        for (pkg in packages) {
            try {
                val appInfo = pkg.applicationInfo ?: continue
                val icon = appInfo.loadIcon(packageManager)
                val appName = appInfo.loadLabel(packageManager).toString()
                val permissions = pkg.requestedPermissions?.toList() ?: emptyList()

                val activities = pkg.activities?.map { it.name } ?: emptyList()
                val services = pkg.services?.map { it.name } ?: emptyList()
                val receivers = pkg.receivers?.map { it.name } ?: emptyList()
                val providers = pkg.providers?.map { it.name } ?: emptyList()

                val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    val signingInfo = pkg.signingInfo
                    if (signingInfo.hasMultipleSigners()) {
                        signingInfo.apkContentsSigners.map { getSignatureInfo(it) }
                    } else {
                        signingInfo.signingCertificateHistory.map { getSignatureInfo(it) }
                    }
                } else {
                    @Suppress("DEPRECATION")
                    pkg.signatures?.map { getSignatureInfoOld(it) } ?: emptyList()
                }

                val features = try {
                    packageManager.systemSharedLibraryNames?.toList() ?: emptyList()
                } catch (e: Exception) {
                    emptyList()
                }

                val app = InstalledApp(
                    packageName = pkg.packageName,
                    appName = appName,
                    versionName = pkg.versionName ?: "",
                    versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        pkg.longVersionCode
                    } else {
                        @Suppress("DEPRECATION") pkg.versionCode.toLong()
                    },
                    apkPath = appInfo.sourceDir ?: "",
                    minSdk = appInfo.minSdkVersion,
                    targetSdk = appInfo.targetSdkVersion,
                    icon = icon,
                    firstInstallTime = pkg.firstInstallTime,
                    lastUpdateTime = pkg.lastUpdateTime,
                    isSystemApp = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                    isEnabled = appInfo.enabled,
                    permissions = permissions,
                    activities = activities,
                    services = services,
                    receivers = receivers,
                    providers = providers,
                    signatures = signatures,
                    features = features,
                )

                apps.add(app)
            } catch (_: Exception) { }
        }

        return apps.sortedBy { it.appName.lowercase() }
    }

    fun getAppDetail(packageName: String): AppDetail? {
        return try {
            val pkg = packageManager.getPackageInfo(
                packageName,
                PackageManager.GET_PERMISSIONS or
                        PackageManager.GET_ACTIVITIES or
                        PackageManager.GET_SERVICES or
                        PackageManager.GET_RECEIVERS or
                        PackageManager.GET_PROVIDERS or
                        PackageManager.GET_SIGNATURES
            )
            val appInfo = pkg.applicationInfo ?: return null

            val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())

            val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pkg.signingInfo.let { si ->
                    if (si.hasMultipleSigners()) si.apkContentsSigners.map { getSignatureInfo(it) }
                    else si.signingCertificateHistory.map { getSignatureInfo(it) }
                }
            } else {
                @Suppress("DEPRECATION")
                pkg.signatures?.map { getSignatureInfoOld(it) } ?: emptyList()
            }

            val dexClasses = DexParser.countDexFiles(appInfo.sourceDir)

            AppDetail(
                appName = appInfo.loadLabel(packageManager).toString(),
                packageName = pkg.packageName,
                versionName = pkg.versionName ?: "",
                versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pkg.longVersionCode
                else @Suppress("DEPRECATION") pkg.versionCode.toLong(),
                apkPath = appInfo.sourceDir ?: "",
                minSdk = appInfo.minSdkVersion,
                targetSdk = appInfo.targetSdkVersion,
                isSystemApp = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                isEnabled = appInfo.enabled,
                installTime = dateFormat.format(Date(pkg.firstInstallTime)),
                updateTime = dateFormat.format(Date(pkg.lastUpdateTime)),
                permissions = pkg.requestedPermissions?.toList() ?: emptyList(),
                activities = pkg.activities?.map { it.name } ?: emptyList(),
                services = pkg.services?.map { it.name } ?: emptyList(),
                receivers = pkg.receivers?.map { it.name } ?: emptyList(),
                providers = pkg.providers?.map { it.name } ?: emptyList(),
                signatures = signatures,
                features = pkg.requestedPermissions?.filter { it.startsWith("android.hardware.") } ?: emptyList(),
                dexClasses = dexClasses * 1000,
                apkSize = File(appInfo.sourceDir).length(),
            )
        } catch (_: Exception) { null }
    }

    fun getDexClasses(apkPath: String): Result<List<DexClassInfo>> {
        return DexParser.getClassList(apkPath)
    }

    private fun getSignatureInfo(signature: android.content.pm.Signature): String {
        return try {
            val cert = CertificateFactory.getInstance("X.509")
                .generateCertificate(signature.toByteArray().inputStream()) as X509Certificate
            val md = MessageDigest.getInstance("SHA-256")
            val digest = md.digest(cert.encoded)
            val hash = digest.take(8).joinToString("") { "%02x".format(it) }
            "SHA-256: $hash"
        } catch (e: Exception) {
            "SHA-1: ${signature.toCharsString().take(40)}"
        }
    }

    @Suppress("DEPRECATION")
    private fun getSignatureInfoOld(signature: Signature): String {
        return try {
            val digest = MessageDigest.getInstance("SHA-1").digest(signature.toByteArray())
            val hash = digest.joinToString("") { "%02x".format(it) }
            "SHA-1: $hash"
        } catch (e: Exception) {
            signature.toCharsString().take(40)
        }
    }
}
