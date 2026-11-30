package dev.drivebridge.app.apps

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.provider.Settings
import dev.drivebridge.app.diagnostics.DiagnosticLogger
import dev.drivebridge.app.media.MediaSessionController
import dev.drivebridge.app.settings.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

enum class AppCategory {
    NAVIGATION,
    MEDIA,
    COMMUNICATION,
    VIDEO,
    OTHER,
}

data class LaunchableApp(
    val packageName: String,
    val label: String,
    val icon: Bitmap?,
    val category: AppCategory,
    val isVideoApp: Boolean,
    val isPinned: Boolean,
)

data class MultiDisplayCapability(
    val virtualDisplayId: Int?,
    val virtualDisplayIsPublic: Boolean,
    val shizukuInstalled: Boolean,
    val overlayPermissionGranted: Boolean,
    val packageVisibilityReady: Boolean,
)

sealed class AppLaunchResult {
    data class LaunchedOnCarDisplay(val packageName: String, val label: String, val displayId: Int) : AppLaunchResult()
    data class LaunchedOnPhoneFallback(val packageName: String, val label: String) : AppLaunchResult()
    data class BlockedByDrivingSafety(val packageName: String, val label: String, val thresholdKmh: Int) : AppLaunchResult()
    data class VirtualDisplayRestricted(
        val packageName: String,
        val label: String,
        val shizukuInstalled: Boolean,
        val reason: String,
    ) : AppLaunchResult()
    data class NotInstalled(val packageName: String) : AppLaunchResult()
}

/**
 * Queries real installed launchable Android apps via [PackageManager] (`CATEGORY_LAUNCHER`) and
 * launches them onto DriveBridge's [android.hardware.display.VirtualDisplay] using
 * [ActivityOptions.setLaunchDisplayId] with safe capability detection and driving-safety gating.
 */
class InstalledAppsRepository(
    private val context: Context,
    private val logger: DiagnosticLogger,
) {
    private val appContext = context.applicationContext
    private val _apps = MutableStateFlow<List<LaunchableApp>>(emptyList())
    val apps: StateFlow<List<LaunchableApp>> = _apps.asStateFlow()

    suspend fun refreshInstalledApps(pinnedPackages: List<String>): List<LaunchableApp> =
        withContext(Dispatchers.IO) {
            val pm = appContext.packageManager
            val queryIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.queryIntentActivities(queryIntent, PackageManager.ResolveInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.queryIntentActivities(queryIntent, 0)
                }
            }.getOrDefault(emptyList())

            val pinnedIndex = pinnedPackages.withIndex().associate { it.value to it.index }
            val seen = HashSet<String>()
            val result = ArrayList<LaunchableApp>(resolved.size)

            for (ri in resolved) {
                val pkg = ri.activityInfo?.packageName ?: continue
                if (pkg == appContext.packageName || !seen.add(pkg)) continue
                val label = runCatching { ri.loadLabel(pm).toString().trim() }
                    .getOrDefault(pkg.substringAfterLast('.'))
                    .ifBlank { pkg.substringAfterLast('.') }
                val icon = runCatching {
                    val drawable = ri.loadIcon(pm)
                    drawableToBitmap(drawable, 72)
                }.getOrNull()
                val isVideo = MediaSessionController.isVideoPackage(pkg)
                result.add(
                    LaunchableApp(
                        packageName = pkg,
                        label = label,
                        icon = icon,
                        category = classifyPackage(pkg, isVideo),
                        isVideoApp = isVideo,
                        isPinned = pkg in pinnedIndex,
                    )
                )
            }

            val sorted = result.sortedWith(
                compareBy<LaunchableApp>(
                    { if (it.isPinned) 0 else 1 },
                    { pinnedIndex[it.packageName] ?: Int.MAX_VALUE },
                    { it.label.lowercase() },
                )
            )
            _apps.value = sorted
            sorted
        }

    fun checkMultiDisplayCapability(
        virtualDisplayId: Int?,
        virtualDisplayIsPublic: Boolean,
    ): MultiDisplayCapability {
        val shizukuInstalled = runCatching {
            appContext.packageManager.getPackageInfo("moe.shizuku.privileged.api", 0)
            true
        }.getOrDefault(false)
        val overlayGranted = runCatching { Settings.canDrawOverlays(appContext) }.getOrDefault(false)
        val visibleCount = _apps.value.size
        return MultiDisplayCapability(
            virtualDisplayId = virtualDisplayId,
            virtualDisplayIsPublic = virtualDisplayIsPublic,
            shizukuInstalled = shizukuInstalled,
            overlayPermissionGranted = overlayGranted,
            packageVisibilityReady = visibleCount > 0,
        )
    }

    fun launchApp(
        packageName: String,
        virtualDisplayId: Int?,
        virtualDisplayIsPublic: Boolean,
        currentSpeedKmh: Int,
        settings: AppSettings,
        allowPhoneFallback: Boolean = false,
    ): AppLaunchResult {
        val pm = appContext.packageManager
        val launchIntent = pm.getLaunchIntentForPackage(packageName)
            ?: return AppLaunchResult.NotInstalled(packageName)

        val label = _apps.value.firstOrNull { it.packageName == packageName }?.label
            ?: runCatching {
                pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
            }.getOrDefault(packageName)

        val isVideo = MediaSessionController.isVideoPackage(packageName)
        if (isVideo && settings.drivingSafetyVideoLock && !dev.drivebridge.app.dashboard.DashboardPrefs.current.youtubeUnlock && currentSpeedKmh >= settings.drivingSafetySpeedKmh) {
            logger.i("AppLauncher", "Blocked video app $packageName at $currentSpeedKmh km/h (limit ${settings.drivingSafetySpeedKmh})")
            return AppLaunchResult.BlockedByDrivingSafety(packageName, label, settings.drivingSafetySpeedKmh)
        }

        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)

        if (virtualDisplayId != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val cap = checkMultiDisplayCapability(virtualDisplayId, virtualDisplayIsPublic)
            val attempt = runCatching {
                val options = ActivityOptions.makeBasic().setLaunchDisplayId(virtualDisplayId)
                appContext.startActivity(launchIntent, options.toBundle())
                true
            }
            if (attempt.isSuccess) {
                logger.i("AppLauncher", "Launched $packageName onto VirtualDisplay #$virtualDisplayId")
                return AppLaunchResult.LaunchedOnCarDisplay(packageName, label, virtualDisplayId)
            }
            val err = attempt.exceptionOrNull()
            logger.w(
                "AppLauncher",
                "VirtualDisplay launch restricted for $packageName (display=$virtualDisplayId, public=$virtualDisplayIsPublic): ${err?.message}",
            )
            if (!allowPhoneFallback) {
                return AppLaunchResult.VirtualDisplayRestricted(
                    packageName = packageName,
                    label = label,
                    shizukuInstalled = cap.shizukuInstalled,
                    reason = err?.javaClass?.simpleName ?: "Restricted",
                )
            }
        }

        // Safe fallback: open on primary display when explicitly requested or when no virtual display exists.
        return runCatching {
            appContext.startActivity(launchIntent)
            logger.i("AppLauncher", "Launched $packageName on phone display")
            AppLaunchResult.LaunchedOnPhoneFallback(packageName, label)
        }.getOrElse { err ->
            val cap = checkMultiDisplayCapability(virtualDisplayId, virtualDisplayIsPublic)
            AppLaunchResult.VirtualDisplayRestricted(
                packageName = packageName,
                label = label,
                shizukuInstalled = cap.shizukuInstalled,
                reason = err.message ?: "Launch failed",
            )
        }
    }

    private fun classifyPackage(pkg: String, isVideo: Boolean): AppCategory = when {
        isVideo -> AppCategory.VIDEO
        pkg in NAVIGATION_PACKAGES -> AppCategory.NAVIGATION
        pkg in MEDIA_PACKAGES -> AppCategory.MEDIA
        pkg in COMM_PACKAGES -> AppCategory.COMMUNICATION
        else -> AppCategory.OTHER
    }

    private fun drawableToBitmap(drawable: Drawable, sizePx: Int): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            return Bitmap.createScaledBitmap(drawable.bitmap, sizePx, sizePx, true)
        }
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        drawable.setBounds(0, 0, sizePx, sizePx)
        drawable.draw(canvas)
        return bmp
    }

    companion object {
        private val NAVIGATION_PACKAGES = setOf(
            "com.google.android.apps.maps",
            "com.waze",
            "com.here.app.maps",
            "net.osmand",
            "net.osmand.plus",
            "com.sygic.aura",
            "ru.yandex.yandexnavi",
        )
        private val MEDIA_PACKAGES = setOf(
            "com.spotify.music",
            "com.google.android.apps.youtube.music",
            "com.anghami",
            "com.apple.android.music",
            "deezer.android.app",
            "com.soundcloud.android",
            "com.audible.application",
            "au.com.shiftyjelly.pocketcasts",
        )
        private val COMM_PACKAGES = setOf(
            "com.whatsapp",
            "com.whatsapp.w4b",
            "org.telegram.messenger",
            "com.google.android.apps.messaging",
            "com.samsung.android.messaging",
            "com.facebook.orca",
            "com.google.android.dialer",
            "com.samsung.android.dialer",
        )
    }
}
