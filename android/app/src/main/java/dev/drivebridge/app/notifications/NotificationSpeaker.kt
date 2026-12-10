package dev.drivebridge.app.notifications

import android.app.Notification
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView

/**
 * Presses the Speaker button that the phone app itself put in its call notification, without Accessibility.
 * Android 12+ lets only the phone app move a SIM call to the speaker, and the Accessibility service that pressed its
 * button made banking apps (InstaPay) refuse to run (owner 2026-12-08). Samsung's call notification shows Speaker once
 * opened out, but its action list holds only Hang Up (log 2026-12-03), so the button lives in the notification's own
 * views. We inflate those views off screen (RemoteViews.apply, public API) and click the button: the click sends the
 * phone app's own PendingIntent, and the phone app switches the speaker. Needs only the notification access we have.
 * shortcut: found by id/label words; if Samsung renames it, the log line lists every clickable it saw.
 */
object NotificationSpeaker {
    private val words = Regex("speaker|مكبر|السماعة الخارجية|سماعة خارجية|سبيكر", RegexOption.IGNORE_CASE)

    internal fun isSpeaker(label: String) = words.containsMatchIn(label) && !label.contains("bluetooth", true)

    /** Main thread. True when a Speaker button was found and clicked. */
    fun press(ctx: Context, n: Notification, log: (String) -> Unit): Boolean {
        val views = listOfNotNull(n.bigContentView, n.headsUpContentView, n.contentView) +
            listOfNotNull(runCatching { Notification.Builder.recoverBuilder(ctx, n).createBigContentView() }.getOrNull())
        val seen = ArrayList<String>()
        for (rv in views) {
            val root = runCatching { rv.apply(ctx, FrameLayout(ctx)) }
                .onFailure { seen += "(${rv.`package`} views not readable: ${it.javaClass.simpleName})" }.getOrNull() ?: continue
            val all = walk(root).toList()
            all.filter { it.hasOnClickListeners() }.forEach { seen += label(it) }
            val hit = all.firstOrNull { isSpeaker(label(it)) }?.let(::clickable) ?: continue
            val ok = runCatching { hit.performClick() }.getOrDefault(false)
            log("speaker via call notification: pressed=$ok (${label(hit)})")
            if (ok) return true
        }
        log("speaker via call notification: no Speaker button; clickable: ${seen.filter { it.isNotBlank() }.distinct().take(25)}")
        return false
    }

    /**
     * Every button the phone app drew in its call notification (owner 2026-12-10 asked for a keypad in calls: does
     * Samsung's notification carry one?). For the log only.
     */
    fun buttons(ctx: Context, n: Notification): List<String> {
        val views = listOfNotNull(n.bigContentView, n.headsUpContentView, n.contentView) +
            listOfNotNull(runCatching { Notification.Builder.recoverBuilder(ctx, n).createBigContentView() }.getOrNull())
        return views.flatMap { rv ->
            val root = runCatching { rv.apply(ctx, FrameLayout(ctx)) }.getOrNull() ?: return@flatMap emptyList<String>()
            walk(root).filter { it.hasOnClickListeners() }.map(::label).toList()
        }.filter { it.isNotBlank() }.distinct().take(30) + n.actions.orEmpty().map { "action: ${it.title}" }
    }

    private fun walk(v: View): Sequence<View> = sequence {
        yield(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) yieldAll(walk(v.getChildAt(i)))
    }

    /** The label's own view or the nearest parent that takes the click. */
    private fun clickable(v: View): View? {
        var c: View? = v
        while (c != null && !c.hasOnClickListeners()) c = c.parent as? View
        return c
    }

    private fun label(v: View) = listOfNotNull(
        runCatching { if (v.id != View.NO_ID) v.resources.getResourceEntryName(v.id) else null }.getOrNull(),
        (v as? TextView)?.text?.toString(),
        v.contentDescription?.toString(),
    ).filter { it.isNotBlank() }.joinToString(" | ")
}
