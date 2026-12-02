package dev.drivebridge.app.video

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import dev.drivebridge.app.dashboard.DashboardPrefs

/**
 * Shows the dashboard on the phone exactly as the car draws it: laid out at the car's pixels and
 * density, then scaled to fit. Laying it out at the phone's own size cut labels and overlapped cards.
 */
@SuppressLint("ViewConstructor")
class CarPreviewFrame(
    context: Context,
    private val carWidth: Int = 1024,
    private val carHeight: Int = 592,
    arabic: Boolean = (context.applicationContext as dev.drivebridge.app.DriveBridgeApp).arabicUi,
    build: (Context) -> View,
) : ViewGroup(context) {
    private val content: View

    init {
        val cfg = Configuration(context.resources.configuration).apply {
            densityDpi = CarScreenGeometry.recommendedDensityDpi(carWidth, carHeight)
            fontScale = DashboardPrefs.current.textScale
            setLocale(java.util.Locale(if (arabic) "ar" else "en"))
        }
        val car = ContextThemeWrapper(context.createConfigurationContext(cfg), android.R.style.Theme_Material_NoActionBar)
        content = build(car)
        addView(content)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        content.measure(
            MeasureSpec.makeMeasureSpec(carWidth, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(carHeight, MeasureSpec.EXACTLY),
        )
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val scale = minOf((r - l) / carWidth.toFloat(), (b - t) / carHeight.toFloat())
        content.layout(0, 0, carWidth, carHeight)
        content.pivotX = 0f
        content.pivotY = 0f
        content.scaleX = scale
        content.scaleY = scale
        content.translationX = ((r - l) - carWidth * scale) / 2f
        content.translationY = ((b - t) - carHeight * scale) / 2f
    }
}
