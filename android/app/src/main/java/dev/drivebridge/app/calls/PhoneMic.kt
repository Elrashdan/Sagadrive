package dev.drivebridge.app.calls

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.IBinder
import rikka.shizuku.Shizuku

/**
 * "Phone microphone in calls": the call's sound stays in the car (Bluetooth), the driver is heard through the phone's
 * own microphone. Needs Shizuku running; [MicRouteService] does the work with shell rights.
 */
object PhoneMic {
    private const val ASK = 4711
    /** Raise when [MicRouteService] changes: Shizuku then starts the new code. */
    const val SERVICE_VERSION = 2

    /** [report] gets one line for the driver (Arabic or English) and the raw answer for the log. */
    fun apply(ctx: Context, on: Boolean, arabic: Boolean, report: (shown: String, raw: String) -> Unit) {
        fun t(ar: String, en: String) = if (arabic) ar else en
        if (!runCatching { Shizuku.pingBinder() }.getOrDefault(false)) {
            return report(t("Shizuku غير مشغّل: افتحه واضغط تشغيل، ثم جرّب مرة أخرى", "Shizuku is not running: open it, start it, then try again"), "no binder")
        }
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            Shizuku.addRequestPermissionResultListener(object : Shizuku.OnRequestPermissionResultListener {
                override fun onRequestPermissionResult(requestCode: Int, grantResult: Int) {
                    if (requestCode != ASK) return
                    Shizuku.removeRequestPermissionResultListener(this)
                    if (grantResult == PackageManager.PERMISSION_GRANTED) apply(ctx, on, arabic, report)
                    else report(t("لم يُسمح للتطبيق في Shizuku", "The app was not allowed in Shizuku"), "denied")
                }
            })
            return Shizuku.requestPermission(ASK)
        }
        val args = Shizuku.UserServiceArgs(ComponentName(ctx.packageName, MicRouteService::class.java.name))
            .daemon(false).processNameSuffix("mic").version(SERVICE_VERSION)
        Shizuku.bindUserService(args, object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                val s = IMicRoute.Stub.asInterface(binder)
                val raw = runCatching { if (on) s.usePhoneMic(builtInMic(ctx)) else s.clear() }.getOrElse { "error ${it.message}" }
                runCatching { Shizuku.unbindUserService(args, this, true) }
                report(
                    when {
                        !worked(raw) -> t("رفض النظام تغيير المايك", "Android refused to change the microphone")
                        on -> t("المكالمات تستخدم مايك الهاتف الآن", "Calls now use the phone's microphone")
                        else -> t("رجع مايك السيارة للمكالمات", "Calls use the car's microphone again")
                    },
                    raw,
                )
            }

            override fun onServiceDisconnected(name: ComponentName?) = Unit
        })
    }

    /** "ok 7=0 4=…": the audio service said SUCCESS (0) for at least one kind of call. */
    internal fun worked(raw: String) = raw.startsWith("ok ") && raw.split(' ').any { it.substringAfter('=', "") == "0" }

    private fun builtInMic(ctx: Context) = ctx.getSystemService(AudioManager::class.java)
        ?.getDevices(AudioManager.GET_DEVICES_INPUTS)?.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }?.address.orEmpty()

    /** Again after the phone restarts Shizuku (the choice does not survive a reboot). */
    fun keep(ctx: Context, enabled: () -> Boolean, log: (String) -> Unit) {
        Shizuku.addBinderReceivedListenerSticky {
            if (enabled() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) apply(ctx, true, false) { _, raw -> log(raw) }
        }
    }
}
