package com.tory.pms.update

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Evergreen one-click self-updater for irDirect flavor ONLY.
 * Downloads APK over HTTPS, strictly verifies SHA-256, and opens the Android PackageInstaller UI.
 */
object AppUpdateBridge {
    const val isSupported: Boolean = true

    sealed interface InstallOutcome {
        data object InstallerLaunched : InstallOutcome
        data object NeedsInstallPermission : InstallOutcome
        data object InvalidSignatureHash : InstallOutcome
        data object DownloadFailed : InstallOutcome
    }

    fun canInstallPackages(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }

    fun openInstallPermissionSettings(activity: Activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${activity.packageName}")
            )
            runCatching { activity.startActivity(intent) }
        }
    }

    suspend fun downloadVerifyAndInstall(
        activity: Activity,
        info: UpdateInfo,
        onProgress: (Int) -> Unit
    ): InstallOutcome {
        if (!canInstallPackages(activity)) {
            return InstallOutcome.NeedsInstallPermission
        }
        val updatesDir = File(activity.cacheDir, "updates")
        val apkFile = File(updatesDir, "pms-${info.versionCode}.apk")
        val downloaded = withContext(Dispatchers.IO) {
            updatesDir.listFiles()?.forEach { old ->
                if (old.name != apkFile.name) old.delete()
            }
            if (apkFile.exists() && info.sha256.isNotBlank() && AppUpdateChecker.verifySha256(apkFile, info.sha256)) {
                true
            } else {
                AppUpdateChecker.downloadApk(info.apkUrl, apkFile) { pct ->
                    activity.runOnUiThread { onProgress(pct) }
                }
            }
        }
        if (!downloaded) return InstallOutcome.DownloadFailed
        val hashOk = withContext(Dispatchers.IO) {
            info.sha256.isNotBlank() && AppUpdateChecker.verifySha256(apkFile, info.sha256)
        }
        if (!hashOk) {
            apkFile.delete()
            return InstallOutcome.InvalidSignatureHash
        }
        onProgress(100)
        return withContext(Dispatchers.Main) {
            val uri = FileProvider.getUriForFile(
                activity,
                "${activity.packageName}.fileprovider",
                apkFile
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val started = runCatching { activity.startActivity(intent) }.isSuccess
            if (started) InstallOutcome.InstallerLaunched else InstallOutcome.DownloadFailed
        }
    }
}
