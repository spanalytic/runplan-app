package dev.runplan.app.data

import android.content.Context
import androidx.core.content.pm.PackageInfoCompat

data class AppVersion(val code: Long, val name: String) {
    companion object {
        fun installed(ctx: Context): AppVersion {
            val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            return AppVersion(PackageInfoCompat.getLongVersionCode(info), info.versionName ?: "")
        }
    }
}
