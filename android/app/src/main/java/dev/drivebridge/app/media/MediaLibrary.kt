package dev.drivebridge.app.media

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.os.Handler
import android.os.Looper
import android.service.media.MediaBrowserService

/**
 * Playlists of the phone's music apps through Android's own MediaBrowser, the way Android Auto lists them.
 * Each app decides whom it answers: some refuse everything but Android Auto. Main thread only.
 */
class MediaLibrary(context: Context) {
    class Entry(val id: String, val title: String, val subtitle: String, val folder: Boolean)

    private val ctx = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var browser: MediaBrowser? = null
    private var pkg = ""
    private var request = 0

    /** Music apps on this phone that keep a library. */
    fun apps(): List<String> = runCatching {
        ctx.packageManager.queryIntentServices(Intent(MediaBrowserService.SERVICE_INTERFACE), 0)
            .map { it.serviceInfo.packageName }.distinct()
            .filter { it != ctx.packageName && ctx.packageManager.getLaunchIntentForPackage(it) != null }
    }.getOrDefault(emptyList())

    /** [done] gets a controller of [app], or null when it refuses or does not answer in time. */
    fun connect(app: String, done: (MediaController?) -> Unit) {
        val id = ++request
        val open = browser?.takeIf { pkg == app && it.isConnected }
        if (open != null) return done(MediaController(ctx, open.sessionToken))
        close()
        val service = runCatching { ctx.packageManager.queryIntentServices(Intent(MediaBrowserService.SERVICE_INTERFACE).setPackage(app), 0).firstOrNull()?.serviceInfo }.getOrNull()
        if (service == null) return done(null)
        var answered = false
        fun answer(b: MediaBrowser?) {
            if (answered || id != request) return
            answered = true
            done(b?.let { MediaController(ctx, it.sessionToken) })
        }
        runCatching {
            lateinit var b: MediaBrowser
            b = MediaBrowser(ctx, ComponentName(service.packageName, service.name), object : MediaBrowser.ConnectionCallback() {
                override fun onConnected() = answer(b)
                override fun onConnectionFailed() = answer(null)
            }, null)
            browser = b
            pkg = app
            b.connect()
        }.onFailure { answer(null) }
        main.postDelayed({ answer(null) }, TIMEOUT_MS)
    }

    /** What is inside [folder] (null = the top) of the connected app; null = nothing came. */
    fun children(folder: String?, done: (List<Entry>?) -> Unit) {
        val b = browser?.takeIf { it.isConnected } ?: return done(null)
        val id = ++request
        val parent = folder ?: b.root
        var answered = false
        fun answer(list: List<Entry>?) {
            if (answered || id != request) return
            answered = true
            done(list)
        }
        runCatching {
            b.unsubscribe(parent)
            b.subscribe(parent, object : MediaBrowser.SubscriptionCallback() {
                override fun onChildrenLoaded(parentId: String, children: MutableList<MediaBrowser.MediaItem>) = answer(
                    children.mapNotNull { c ->
                        val title = c.description.title?.toString().orEmpty()
                        if (title.isBlank()) null else Entry(c.mediaId.orEmpty(), title, c.description.subtitle?.toString().orEmpty(), c.isBrowsable)
                    },
                )
                override fun onError(parentId: String) = answer(null)
            })
        }.onFailure { answer(null) }
        main.postDelayed({ answer(null) }, TIMEOUT_MS)
    }

    fun close() {
        runCatching { browser?.disconnect() }
        browser = null
        pkg = ""
    }

    private companion object {
        const val TIMEOUT_MS = 6_000L
    }
}
