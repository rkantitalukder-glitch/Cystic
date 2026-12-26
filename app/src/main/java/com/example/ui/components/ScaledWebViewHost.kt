package com.example.ui.components

import android.content.Context
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import kotlin.math.roundToInt

/**
 * Container that displays a live [WebView] scaled to fit 100% inside a small 2x2 grid card
 * while preserving a genuine mobile viewport width (~390dp) so websites render their full
 * responsive layout without horizontal cropping or giant text.
 *
 * When moved to fullscreen Zoom mode, [setCompactMode] resets scale to 1:1 native crispness.
 */
class ScaledWebViewHost(context: Context) : FrameLayout(context) {

    var compactMode: Boolean = true
        set(value) {
            if (field != value) {
                field = value
                applyChildTransform()
                requestLayout()
            }
        }

    var virtualWidthDp: Float = DEFAULT_VIRTUAL_WIDTH_DP
        set(value) {
            if (field != value) {
                field = value
                applyChildTransform()
                requestLayout()
            }
        }

    init {
        clipChildren = true
        clipToPadding = true
    }

    fun attachWebView(webView: WebView, compact: Boolean, alpha: Float = 1f) {
        val parentChanged = webView.parent !== this
        val modeChanged = compactMode != compact
        if (parentChanged) {
            webView.clearFocus()
            (webView.parent as? ViewGroup)?.removeView(webView)
            removeAllViews()
            addView(
                webView,
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
            )
        }
        if (webView.alpha != alpha) {
            webView.alpha = alpha
        }
        if (modeChanged) {
            compactMode = compact
        } else if (parentChanged) {
            applyChildTransform()
            requestLayout()
        }
    }

    private fun computeScale(containerWidthPx: Int): Float {
        if (!compactMode || containerWidthPx <= 0) return 1f
        val targetPx = virtualWidthDp * resources.displayMetrics.density
        if (targetPx <= 0f) return 1f
        return (containerWidthPx.toFloat() / targetPx).coerceIn(0.25f, 1f)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)

        val child = getChildAt(0) ?: return
        val scale = computeScale(w)
        val childW = if (compactMode && scale < 0.999f) (w / scale).roundToInt().coerceAtLeast(1) else w
        val childH = if (compactMode && scale < 0.999f) (h / scale).roundToInt().coerceAtLeast(1) else h

        child.measure(
            MeasureSpec.makeMeasureSpec(childW, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(childH, MeasureSpec.EXACTLY),
        )
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val child = getChildAt(0) ?: return
        val w = right - left
        val h = bottom - top
        val scale = computeScale(w)
        val childW = if (compactMode && scale < 0.999f) (w / scale).roundToInt().coerceAtLeast(1) else w
        val childH = if (compactMode && scale < 0.999f) (h / scale).roundToInt().coerceAtLeast(1) else h

        child.layout(0, 0, childW, childH)
        child.pivotX = 0f
        child.pivotY = 0f
        child.scaleX = scale
        child.scaleY = scale
    }

    private fun applyChildTransform() {
        val child = getChildAt(0) ?: return
        val scale = computeScale(width)
        child.pivotX = 0f
        child.pivotY = 0f
        child.scaleX = scale
        child.scaleY = scale
    }

    companion object {
        const val DEFAULT_VIRTUAL_WIDTH_DP = 390f

        fun resetScaleForFullscreen(webView: WebView) {
            webView.pivotX = 0f
            webView.pivotY = 0f
            webView.scaleX = 1f
            webView.scaleY = 1f
        }
    }
}
