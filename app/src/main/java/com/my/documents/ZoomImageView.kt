package com.my.documents

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.RectF
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.ImageView
import kotlin.math.min

/** Картинка с увеличением двумя пальцами, перетаскиванием и двойным нажатием. */
class ZoomImageView(context: Context) : ImageView(context) {

    var onTap: (() -> Unit)? = null

    private val m = Matrix()
    private var bw = 0
    private var bh = 0
    private var minScale = 1f
    private var cur = 1f
    private var lastX = 0f
    private var lastY = 0f

    private val scaler = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                zoomBy(d.scaleFactor, d.focusX, d.focusY)
                return true
            }
        }
    )

    private val taps = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                onTap?.invoke()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (cur > minScale * 1.2f) fit() else zoomBy(2.5f, e.x, e.y)
                return true
            }
        }
    )

    init {
        scaleType = ScaleType.MATRIX
    }

    override fun setImageBitmap(bm: Bitmap?) {
        super.setImageBitmap(bm)
        bw = bm?.width ?: 0
        bh = bm?.height ?: 0
        fit()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        fit()
    }

    private fun fit() {
        if (bw == 0 || bh == 0 || width == 0 || height == 0) return
        val s = min(width / bw.toFloat(), height / bh.toFloat())
        minScale = s
        cur = s
        m.reset()
        m.postScale(s, s)
        m.postTranslate((width - bw * s) / 2f, (height - bh * s) / 2f)
        imageMatrix = m
    }

    private fun zoomBy(factor: Float, px: Float, py: Float) {
        if (bw == 0) return
        val target = (cur * factor).coerceIn(minScale, minScale * 6f)
        val f = target / cur
        cur = target
        m.postScale(f, f, px, py)
        clamp()
        imageMatrix = m
    }

    private fun clamp() {
        if (bw == 0 || bh == 0) return
        val r = RectF(0f, 0f, bw.toFloat(), bh.toFloat())
        m.mapRect(r)
        var dx = 0f
        var dy = 0f
        if (r.width() <= width) {
            dx = (width - r.width()) / 2f - r.left
        } else {
            if (r.left > 0) dx = -r.left
            if (r.right < width) dx = width - r.right
        }
        if (r.height() <= height) {
            dy = (height - r.height()) / 2f - r.top
        } else {
            if (r.top > 0) dy = -r.top
            if (r.bottom < height) dy = height - r.bottom
        }
        m.postTranslate(dx, dy)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        scaler.onTouchEvent(e)
        taps.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = e.x
                lastY = e.y
            }
            MotionEvent.ACTION_MOVE -> {
                if (!scaler.isInProgress && e.pointerCount == 1) {
                    m.postTranslate(e.x - lastX, e.y - lastY)
                    lastX = e.x
                    lastY = e.y
                    clamp()
                    imageMatrix = m
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val i = if (e.actionIndex == 0) 1 else 0
                lastX = e.getX(i)
                lastY = e.getY(i)
            }
        }
        return true
    }
}
