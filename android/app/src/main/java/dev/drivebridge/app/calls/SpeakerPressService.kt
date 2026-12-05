package dev.drivebridge.app.calls

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.app.PendingIntent
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Test (owner 2026-12-03): Android lets only the phone app move a SIM call to the speaker, so this presses the
 * Speaker button on the phone's own call screen, as a finger would. Off until the driver turns it on in
 * Accessibility. shortcut: the button is found by its id or label; a Samsung update can rename it, then the log
 * line "speaker button: not found" lists what was on screen.
 */
class SpeakerPressService : AccessibilityService() {
    override fun onServiceConnected() { me = this }
    override fun onDestroy() { if (me === this) me = null; super.onDestroy() }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    private fun roots(): List<AccessibilityNodeInfo> =
        (runCatching { windows.mapNotNull { it.root } }.getOrDefault(emptyList()) + listOfNotNull(rootInActiveWindow))
            .filter { it.packageName?.toString() != packageName }

    private fun all(n: AccessibilityNodeInfo): Sequence<AccessibilityNodeInfo> = sequence {
        yield(n)
        for (i in 0 until n.childCount) n.getChild(i)?.let { yieldAll(all(it)) }
    }

    /** The call notification shows only Hang Up until opened out; Speaker appears then. */
    private fun expandCallNotification() {
        val hangUp = roots().firstNotNullOfOrNull { r -> all(r).firstOrNull { hangUpWords.containsMatchIn(label(it)) } } ?: return
        var row: AccessibilityNodeInfo? = hangUp
        repeat(8) {
            val r = row ?: return
            if (r.actionList.any { it.id == AccessibilityNodeInfo.ACTION_EXPAND }) return run { r.performAction(AccessibilityNodeInfo.ACTION_EXPAND) }
            all(r).firstOrNull { it.isClickable && expandWords.containsMatchIn(label(it)) }?.let { return run { it.performAction(AccessibilityNodeInfo.ACTION_CLICK) } }
            row = r.parent
        }
    }

    private fun find(): AccessibilityNodeInfo? = roots().firstNotNullOfOrNull { r -> all(r).firstOrNull { isSpeaker(label(it)) } }

    companion object {
        @Volatile private var me: SpeakerPressService? = null
        val enabled get() = me != null

        private val words = Regex("speaker|مكبر|السماعة الخارجية|سماعة خارجية|سبيكر", RegexOption.IGNORE_CASE)
        internal fun isSpeaker(label: String) = words.containsMatchIn(label) && !label.contains("bluetooth", true)

        private fun label(n: AccessibilityNodeInfo) =
            listOfNotNull(n.viewIdResourceName?.substringAfter(":id/"), n.text?.toString(), n.contentDescription?.toString()).joinToString(" | ")

        private val hangUpWords = Regex("hang ?up|end call|إنهاء|انهاء", RegexOption.IGNORE_CASE)
        private val expandWords = Regex("expand|توسيع", RegexOption.IGNORE_CASE)

        /**
         * False when the service is off. Otherwise presses the call's Speaker button within ~4 s (main thread) and logs it:
         * on the call screen ([open], the call notification's tap; once woken, Samsung shows it over the lock too, owner
         * log 1.24.3), else after ~2 s on the call notification in the pulled-down shade, opened out first.
         */
        fun press(open: PendingIntent?, log: (String) -> Unit): Boolean {
            val s = me ?: return false
            val main = Handler(Looper.getMainLooper())
            val power = s.getSystemService(PowerManager::class.java)
            val locked = s.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
            val wasOn = power?.isInteractive == true
            // A dark screen has no buttons. shortcut: ACQUIRE_CAUSES_WAKEUP is deprecated; if Android stops honouring it the log shows screenOn=false.
            @Suppress("DEPRECATION")
            if (!wasOn) runCatching { power?.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "drivebridge:speaker")?.acquire(6_000L) }
            var tries = 0
            var shade = false
            fun openShade() { shade = true; s.performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS) }
            fun attempt() {
                val node = s.find()
                if (node != null) {
                    var target: AccessibilityNodeInfo? = node
                    while (target != null && !target.isClickable) target = target.parent
                    val ok = (target ?: node).performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    if (shade) main.postDelayed({ s.performGlobalAction(GLOBAL_ACTION_BACK) }, 400) // close the pulled-down shade
                    return log("speaker button: pressed=$ok (${label(node)}) locked=$locked screenWasOn=$wasOn shade=$shade")
                }
                when {
                    tries == 0 -> runCatching { open?.send() }
                    tries == 6 && !shade -> openShade() // the call screen did not come up: try the notification
                    shade -> s.expandCallNotification()
                }
                if (++tries < 14) return run { main.postDelayed(::attempt, 300) }
                val seen = s.roots().asSequence().flatMap { r -> s.all(r) }.filter { it.isClickable }.map { label(it) }.filter { it.isNotBlank() }.take(25).toList()
                log("speaker button: not found (locked=$locked screenWasOn=$wasOn screenOn=${power?.isInteractive} shade=$shade); on screen: $seen")
                if (shade) s.performGlobalAction(GLOBAL_ACTION_BACK)
            }
            main.post { attempt() }
            return true
        }
    }
}
