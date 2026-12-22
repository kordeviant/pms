package com.tory.pms.update

import android.app.Activity
import android.content.Context

/** Store-safe no-op updater for globalStore (updates are managed strictly by Google Play). */
object AppUpdateBridge {
    const val isSupported: Boolean = false

    sealed interface InstallOutcome {
        data object InstallerLaunched : InstallOutcome
        data object NeedsInstallPermission : InstallOutcome
        data object InvalidSignatureHash : InstallOutcome
        data object DownloadFailed : InstallOutcome
    }

    fun canInstallPackages(context: Context): Boolean = false
    fun openInstallPermissionSettings(activity: Activity) = Unit

    suspend fun downloadVerifyAndInstall(
        activity: Activity,
        info: UpdateInfo,
        onProgress: (Int) -> Unit
    ): InstallOutcome = InstallOutcome.DownloadFailed
}
