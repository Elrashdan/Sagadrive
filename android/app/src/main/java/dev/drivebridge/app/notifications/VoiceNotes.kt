package dev.drivebridge.app.notifications

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract

/**
 * WhatsApp voice notes played in the car (owner round 4: "read the voice itself, like Android Auto").
 * The notification only says "voice message (0:12)"; the sound is a PTT-*.opus file WhatsApp saves in its media folder.
 * The driver picks that folder once in the phone's own folder picker (no storage permission); nothing leaves the phone.
 */
object VoiceNotes {
    private const val PREFS = "voice_notes"
    private const val TREE = "tree"

    /** Where the picker opens: WhatsApp's voice notes folder on the phone's own storage. */
    val START: Uri = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Voice Notes")

    fun folder(ctx: Context): Uri? = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(TREE, null)?.let(Uri::parse)
        ?.takeIf { u -> ctx.contentResolver.persistedUriPermissions.any { it.uri == u && it.isReadPermission } }

    fun remember(ctx: Context, tree: Uri) {
        runCatching { ctx.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(TREE, tree.toString()).apply()
    }

    fun forget(ctx: Context) {
        folder(ctx)?.let { u -> runCatching { ctx.contentResolver.releasePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(TREE).apply()
    }

    // The note's length "(0:12)" in any digits: the only part of WhatsApp's text that does not depend on the phone's language.
    private val LENGTH = Regex("""\p{Nd}{1,2}:\p{Nd}{2}""")

    /** A WhatsApp (or WhatsApp Business) message that is probably a voice note. */
    fun looksLikeVoice(packageName: String, message: String) =
        packageName.startsWith("com.whatsapp") && message.length <= 60 && LENGTH.containsMatchIn(message)

    /** The voice note saved closest to [sentMs] (from a minute before to 15 minutes after), or null. Off the main thread. */
    fun find(ctx: Context, sentMs: Long): Uri? {
        val tree = folder(ctx) ?: return null
        val files = ArrayList<Pair<Uri, Long>>()
        fun walk(doc: String, depth: Int) {
            val kids = ArrayList<Triple<String, String, Long>>() // id, name, modified
            val dirs = ArrayList<Pair<String, String>>()
            ctx.contentResolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, doc), arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(1) ?: continue
                    if (c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) dirs += c.getString(0) to name
                    else kids += Triple(c.getString(0), name, c.getLong(3))
                }
            }
            kids.filter { it.second.endsWith(".opus", ignoreCase = true) }.forEach { files += DocumentsContract.buildDocumentUriUsingTree(tree, it.first) to it.third }
            if (depth >= 4) return
            // Week folders ("202650"): the newest two. Otherwise only the way down to the voice notes, if a higher folder was picked.
            dirs.filter { it.second.all(Char::isDigit) }.sortedByDescending { it.second }.take(2).forEach { walk(it.first, depth + 1) }
            dirs.filter { (_, n) -> n == "Media" || n.startsWith("com.whatsapp") || n == "WhatsApp" || n == "WhatsApp Business" || "Voice" in n }
                .forEach { walk(it.first, depth + 1) }
        }
        runCatching { walk(DocumentsContract.getTreeDocumentId(tree), 0) }
        return pick(files, sentMs)
    }

    internal fun <T> pick(files: List<Pair<T, Long>>, sentMs: Long): T? =
        files.filter { it.second in sentMs - 60_000L..sentMs + 15 * 60_000L }.minByOrNull { kotlin.math.abs(it.second - sentMs) }?.first
}
