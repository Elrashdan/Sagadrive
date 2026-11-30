package dev.drivebridge.app.aa

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings

/**
 * Opens the Android Auto app itself. On Android 10+ Android Auto has no launcher icon, so
 * getLaunchIntentForPackage() returns null and the old code fell through to the Play Store.
 */
object AndroidAutoLauncher {
    const val PACKAGE = "com.google.android.projection.gearhead"

    fun isInstalled(context: Context): Boolean = runCatching {
        context.packageManager.getPackageInfo(PACKAGE, 0)
        true
    }.getOrElse { false }

    /** First intent that resolves: AA settings → AA settings activity → launcher → app info. */
    fun settingsIntent(context: Context): Intent? {
        val pm = context.packageManager
        val candidates = listOfNotNull(
            Intent("$PACKAGE.SETTINGS").setPackage(PACKAGE),
            Intent().setClassName(PACKAGE, "$PACKAGE.companion.settings.DefaultSettingsActivity"),
            pm.getLaunchIntentForPackage(PACKAGE),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$PACKAGE")),
        )
        return candidates.firstOrNull { it.resolveActivity(pm) != null }
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /** Opens Android Auto; only goes to the Play Store when Android Auto is really not installed. */
    fun open(context: Context): Boolean {
        val intent = settingsIntent(context)
        if (intent != null && runCatching { context.startActivity(intent) }.isSuccess) return true
        if (isInstalled(context)) return false
        return runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$PACKAGE"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.isSuccess
    }

    @Suppress("unused")
    private fun PackageManager.safeResolve(intent: Intent) = runCatching { intent.resolveActivity(this) }.getOrNull()
}
