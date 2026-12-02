package dev.drivebridge.app.video

import android.content.Context
import android.graphics.Typeface

/**
 * The car screen's typeface: Readex Pro (Arabic + Latin, drawn for fast reading), from the app's own
 * assets. Body text is already medium weight: thin strokes vanish on a 7-inch screen at arm's length.
 */
object CarType {
    @Volatile private var regular: Typeface? = null
    @Volatile private var bold: Typeface? = null

    fun regular(context: Context): Typeface = regular ?: load(context, 450).also { regular = it }
    fun bold(context: Context): Typeface = bold ?: load(context, 620).also { bold = it }

    private fun load(context: Context, weight: Int): Typeface =
        runCatching {
            Typeface.Builder(context.assets, "fonts/readex_pro.ttf").setFontVariationSettings("'wght' $weight").build()
        }.getOrNull() ?: Typeface.create("sans-serif-medium", Typeface.NORMAL)
}
