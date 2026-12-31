package com.mn.island

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.Build
import android.view.View

/**
 * Minimal public facade for the bare overlay.
 * All dimensions are physical pixels.
 */
object Island {
    private var overlayView: BareCanvasView? = null
    private var overlayService: BareOverlayService? = null
    private var widthPx: Int = 260
    private var heightPx: Int = 42
    private var yPx: Int = 8
    private var drawBlock: ((Canvas) -> Unit)? = null

    @JvmStatic
    fun start(context: Context) {
        val appContext = context.applicationContext
        val intent = Intent(appContext, BareOverlayService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            appContext.startForegroundService(intent)
        } else {
            appContext.startService(intent)
        }
    }

    @JvmStatic
    fun stop(context: Context) {
        context.applicationContext.stopService(
            Intent(context.applicationContext, BareOverlayService::class.java)
        )
    }

    @JvmStatic
    fun size(widthPx: Int, heightPx: Int) {
        require(widthPx > 0 && heightPx > 0) { "Overlay dimensions must be positive." }
        this.widthPx = widthPx
        this.heightPx = heightPx
        overlayService?.refreshLayout()
    }

    @JvmStatic
    fun position(yPx: Int) {
        this.yPx = yPx
        overlayService?.refreshLayout()
    }

    @JvmStatic
    fun draw(block: (Canvas) -> Unit) {
        drawBlock = block
        overlayView?.invalidate()
    }

    @JvmStatic
    fun drawPill(widthPx: Int, heightPx: Int, radiusPx: Float, color: Int) {
        size(widthPx, heightPx)
        draw { canvas ->
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
            canvas.drawRoundRect(
                0f, 0f, widthPx.toFloat(), heightPx.toFloat(),
                radiusPx, radiusPx, paint
            )
        }
    }

    /**
     * Draws an iPhone-13-inspired waterdrop silhouette: a rounded capsule
     * with a short, centered tapered extension on its lower edge.
     */
    @JvmStatic
    fun drawWaterdropNotch(
        widthPx: Int,
        heightPx: Int,
        radiusPx: Float,
        tailWidthPx: Float,
        tailHeightPx: Float,
        color: Int
    ) {
        require(widthPx > 0 && heightPx > 0) { "Overlay dimensions must be positive." }
        require(tailWidthPx >= 0f && tailHeightPx >= 0f) { "Tail dimensions cannot be negative." }
        size(widthPx, heightPx)
        draw { canvas ->
            val w = widthPx.toFloat()
            val h = heightPx.toFloat()
            val r = radiusPx.coerceIn(0f, minOf(w, h) / 2f)
            val tw = tailWidthPx.coerceIn(0f, w / 2f)
            val th = tailHeightPx.coerceIn(0f, h / 2f)
            val cx = w / 2f
            val bottom = h - th
            val path = Path().apply {
                moveTo(r, 0f)
                lineTo(w - r, 0f)
                quadTo(w, 0f, w, r)
                lineTo(w, bottom - r)
                quadTo(w, bottom, w - r, bottom)
                lineTo(cx + tw / 2f, bottom)
                cubicTo(cx + tw / 2f, bottom + th * 0.55f,
                    cx + tw * 0.22f, h, cx, h)
                cubicTo(cx - tw * 0.22f, h,
                    cx - tw / 2f, bottom + th * 0.55f,
                    cx - tw / 2f, bottom)
                lineTo(r, bottom)
                quadTo(0f, bottom, 0f, bottom - r)
                lineTo(0f, r)
                quadTo(0f, 0f, r, 0f)
                close()
            }
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
            canvas.drawPath(path, paint)
        }
    }

    internal fun attach(service: BareOverlayService, view: BareCanvasView) {
        overlayService = service
        overlayView = view
        service.refreshLayout()
        view.invalidate()
    }

    internal fun detach(service: BareOverlayService) {
        if (overlayService === service) {
            overlayView = null
            overlayService = null
        }
    }

    internal fun currentViewSize(): Pair<Int, Int> = widthPx to heightPx
    internal fun currentYOffset(): Int = yPx
    internal fun render(canvas: Canvas) {
        drawBlock?.invoke(canvas)
    }
}

internal class BareCanvasView(context: Context) : View(context) {
    init {
        setBackgroundColor(Color.TRANSPARENT)
        isClickable = false
        isFocusable = false
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        Island.render(canvas)
    }
}
