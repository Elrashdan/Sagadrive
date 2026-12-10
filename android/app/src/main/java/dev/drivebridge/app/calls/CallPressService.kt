package dev.drivebridge.app.calls

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.app.PendingIntent
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Optional, off until the driver turns it on (owner 2026-12-10, after InstaPay refused the 1.24 service; he chose an
 * optional switch). Android lets only the phone app change a SIM call, so this presses buttons on the phone's own call
 * screen as a finger would, and only when the driver taps a button on the car screen:
 *  - Speaker (the 1.24.2–1.24.4 path: call screen, else the call notification in the pulled-down shade);
 *  - keypad digits during a call (menus "press 1"): opens the call screen's keypad, presses the digit.
 * Banking apps (InstaPay) may refuse to run while it is on; the phone Settings switch says so and turns it off.
 * shortcut: buttons are found by id or label; a Samsung update can rename them, then the log lists what was on screen.
 */
class CallPressService : AccessibilityService() {
    override fun onServiceConnected() { me = this; on.value = true }
    override fun onUnbind(intent: android.content.Intent?): Boolean { gone(); return super.onUnbind(intent) }
    override fun onDestroy() { gone(); super.onDestroy() }
    private fun gone() { if (me === this) { me = null; on.value = false } }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    private fun roots(): List<AccessibilityNodeInfo> =
        (runCatching { windows.mapNotNull { it.root } }.getOrDefault(emptyList()) + listOfNotNull(rootInActiveWindow))
            .filter { it.packageName?.toString() != packageName }

    private fun all(n: AccessibilityNodeInfo): Sequence<AccessibilityNodeInfo> = sequence {
        yield(n)
        for (i in 0 until n.childCount) n.getChild(i)?.let { yieldAll(all(it)) }
    }

    private fun first(match: (String) -> Boolean): AccessibilityNodeInfo? =
        roots().firstNotNullOfOrNull { r -> all(r).firstOrNull { match(label(it)) } }

    private fun click(node: AccessibilityNodeInfo): Boolean {
        var target: AccessibilityNodeInfo? = node
        while (target != null && !target.isClickable) target = target.parent
        return (target ?: node).performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    private fun onScreen(): List<String> =
        roots().asSequence().flatMap { all(it) }.filter { it.isClickable }.map { label(it) }.filter { it.isNotBlank() }.take(25).toList()

    /** The call notification shows only Hang Up until opened out; Speaker appears then. */
    private fun expandCallNotification() {
        var row: AccessibilityNodeInfo? = first { hangUpWords.containsMatchIn(it) } ?: return
        repeat(8) {
            val r = row ?: return
            if (r.actionList.any { it.id == AccessibilityNodeInfo.ACTION_EXPAND }) return run { r.performAction(AccessibilityNodeInfo.ACTION_EXPAND) }
            all(r).firstOrNull { it.isClickable && expandWords.containsMatchIn(label(it)) }?.let { return run { it.performAction(AccessibilityNodeInfo.ACTION_CLICK) } }
            row = r.parent
        }
    }

    /** A dark screen has no buttons. shortcut: ACQUIRE_CAUSES_WAKEUP is deprecated; if Android stops honouring it the log shows screenOn=false. */
    private fun wake(): Boolean {
        val power = getSystemService(PowerManager::class.java)
        val wasOn = power?.isInteractive == true
        @Suppress("DEPRECATION")
        if (!wasOn) runCatching { power?.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "drivebridge:callpress")?.acquire(6_000L) }
        return wasOn
    }

    private val main = Handler(Looper.getMainLooper())
    private val digits = ArrayDeque<Char>()
    private var typing = false

    private fun pressSpeaker(open: PendingIntent?, log: (String) -> Unit) {
        val locked = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
        val wasOn = wake()
        var tries = 0
        var shade = false
        fun attempt() {
            val node = first(::isSpeaker)
            if (node != null) {
                val ok = click(node)
                if (shade) main.postDelayed({ performGlobalAction(GLOBAL_ACTION_BACK) }, 400) // close the pulled-down shade
                return log("speaker button: pressed=$ok (${label(node)}) locked=$locked screenWasOn=$wasOn shade=$shade")
            }
            when {
                tries == 0 -> runCatching { open?.send() }
                tries == 6 && !shade -> { shade = true; performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS) } // the call screen did not come up
                shade -> expandCallNotification()
            }
            if (++tries < 14) return run { main.postDelayed(::attempt, 300) }
            log("speaker button: not found (locked=$locked screenWasOn=$wasOn shade=$shade); on screen: ${onScreen()}")
            if (shade) performGlobalAction(GLOBAL_ACTION_BACK)
        }
        main.post { attempt() }
    }

    /** One digit at a time, in order: a menu that hears "1" then "2" must get them in that order. */
    private fun next(open: PendingIntent?, log: (String) -> Unit) {
        if (typing) return
        val d = digits.removeFirstOrNull() ?: return
        typing = true
        val wasOn = wake()
        var tries = 0
        var keypadAsked = false
        fun done(line: String) { log(line); typing = false; main.postDelayed({ next(open, log) }, 120) }
        fun attempt() {
            first { isDigit(it, d) }?.let { return done("keypad: pressed $d = ${click(it)} (${label(it)}) screenWasOn=$wasOn") }
            if (!keypadAsked) first(::isKeypad)?.let { keypadAsked = true; click(it) } // the call screen's keypad was closed
            if (tries == 0 && first(::isKeypad) == null) runCatching { open?.send() } // call screen not up: bring it
            if (++tries < 12) return run { main.postDelayed(::attempt, 250) }
            digits.clear() // the rest would land wrong
            done("keypad: $d not found (screenWasOn=$wasOn keypad=$keypadAsked); on screen: ${onScreen()}")
        }
        attempt()
    }

    companion object {
        @Volatile private var me: CallPressService? = null
        private val on = MutableStateFlow(false)
        /** True while the driver has it turned on in the phone's Accessibility settings. */
        val enabled: StateFlow<Boolean> get() = on
        fun isOn() = me != null

        /** The app's own off switch (Android lets a service turn itself off; turning on is only in Settings). */
        fun turnOff() { me?.disableSelf() }

        private val words = Regex("speaker|مكبر|السماعة الخارجية|سماعة خارجية|سبيكر", RegexOption.IGNORE_CASE)
        internal fun isSpeaker(label: String) = words.containsMatchIn(label) && !label.contains("bluetooth", true)

        private val keypadWords = Regex("keypad|dialpad|dial ?pad|لوحة المفاتيح|لوحة الاتصال|لوحة الأرقام|الأرقام", RegexOption.IGNORE_CASE)
        internal fun isKeypad(label: String) = keypadWords.containsMatchIn(label) && !label.contains("hide", true)

        private val names = mapOf('0' to "zero", '1' to "one", '2' to "two", '3' to "three", '4' to "four", '5' to "five",
            '6' to "six", '7' to "seven", '8' to "eight", '9' to "nine", '*' to "star", '#' to "pound")

        /**
         * The key of [d] on a dial pad: a part of the label is exactly the digit (Samsung shows "1" or "1, ..." with
         * letters), or the id names it ("one", "dialpad_key_1", "star", "pound"). Never a time like "00:01".
         */
        internal fun isDigit(label: String, d: Char): Boolean {
            val parts = label.split(" | ").map { it.trim() }
            val id = parts.firstOrNull().orEmpty().lowercase()
            if (id == names[d] || id.endsWith("_${names[d]}") || id.endsWith("key_$d") || id.endsWith("button_$d")) return true
            if (d == '#' && (id == "hash" || id.endsWith("_hash"))) return true
            return parts.drop(1).any { p -> p == d.toString() || p.startsWith("$d,") || p.startsWith("$d ") && p.drop(2).all { it.isUpperCase() || it == ' ' || it == '+' } }
        }

        private fun label(n: AccessibilityNodeInfo) =
            listOf(n.viewIdResourceName?.substringAfter(":id/").orEmpty(), n.text?.toString(), n.contentDescription?.toString())
                .let { (id, text, desc) -> listOfNotNull(id, text, desc).joinToString(" | ") }

        private val hangUpWords = Regex("hang ?up|end call|إنهاء|انهاء", RegexOption.IGNORE_CASE)
        private val expandWords = Regex("expand|توسيع", RegexOption.IGNORE_CASE)

        /** False when the service is off. Otherwise presses the call's Speaker button within ~4 s and logs it. */
        fun pressSpeaker(open: PendingIntent?, log: (String) -> Unit): Boolean {
            val s = me ?: return false
            s.pressSpeaker(open, log)
            return true
        }

        /** False when the service is off. Otherwise queues [digit] (0-9, *, #) for the phone's call keypad. */
        fun pressDigit(digit: Char, open: PendingIntent?, log: (String) -> Unit): Boolean {
            val s = me ?: return false
            if (digit !in names) return false
            s.main.post { s.digits.addLast(digit); s.next(open, log) }
            return true
        }
    }
}
