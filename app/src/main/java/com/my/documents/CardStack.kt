package com.my.documents

import android.content.Context
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import kotlin.math.abs
import kotlin.math.min

/** Стопка карточек: плавный свайп с затуханием и подъёмом следующей карточки. */
class CardStack(
    context: Context,
    private val cardH: Int,
    private val peek: Int
) : FrameLayout(context) {

    private val cards = ArrayList<View>()
    private val order = ArrayList<Int>() // order[0] — верхняя карточка

    var onTopChanged: ((Int) -> Unit)? = null
    var onTap: ((Int) -> Unit)? = null

    private var downX = 0f
    private var dragging = false
    private var busy = false
    private var velocityTracker: VelocityTracker? = null
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val maxVis = 3
    private val density = context.resources.displayMetrics.density
    private val settleEase = DecelerateInterpolator(1.8f)
    private val exitEase = DecelerateInterpolator(1.4f)

    init {
        clipChildren = false
        clipToPadding = false
    }

    fun setCards(list: List<View>) {
        removeAllViews()
        cards.clear()
        order.clear()
        val vis = min(list.size, maxVis)
        setPadding(0, peek * (vis - 1), 0, 0)
        for (i in list.indices) {
            cards.add(list[i])
            order.add(i)
            addView(list[i], LayoutParams(LayoutParams.MATCH_PARENT, cardH))
        }
        layoutStack(false)
    }

    private fun layoutStack(animate: Boolean) {
        for (depth in order.indices) {
            val v = cards[order[depth]]
            val d = min(depth, maxVis - 1)
            val ty = -(d * peek).toFloat()
            val sc = 1f - 0.045f * d
            val al = when {
                depth >= maxVis -> 0f
                depth == 0 -> 1f
                depth == 1 -> 0.94f
                else -> 0.84f
            }
            v.elevation = (cards.size - depth + 1) * 2.5f * density
            v.animate().cancel()
            if (animate) {
                v.animate()
                    .translationX(0f)
                    .translationY(ty)
                    .scaleX(sc)
                    .scaleY(sc)
                    .alpha(al)
                    .rotation(0f)
                    .setDuration(300)
                    .setInterpolator(settleEase)
                    .start()
            } else {
                v.translationX = 0f
                v.translationY = ty
                v.scaleX = sc
                v.scaleY = sc
                v.alpha = al
                v.rotation = 0f
            }
        }
    }

    private fun updateDragPreview(dx: Float) {
        val w = width.coerceAtLeast(1).toFloat()
        val progress = (abs(dx) / (w * 0.65f)).coerceIn(0f, 1f)
        val top = cards[order[0]]
        top.translationX = dx
        top.rotation = (dx / w) * 8f
        val topScale = 1f - progress * 0.04f
        top.scaleX = topScale
        top.scaleY = topScale
        top.alpha = (1f - progress * 0.72f).coerceIn(0.18f, 1f)

        // Плавно приподнимаем и проявляем нижние карточки вслед за пальцем
        for (depth in 1 until min(order.size, maxVis)) {
            val v = cards[order[depth]]
            val fromD = depth.toFloat()
            val toD = (depth - 1).toFloat()
            val curD = fromD + (toD - fromD) * progress
            v.translationY = -(curD * peek)
            val sc = 1f - 0.045f * curD
            v.scaleX = sc
            v.scaleY = sc
            val fromA = if (depth == 1) 0.94f else 0.84f
            val toA = if (depth == 1) 1f else 0.94f
            v.alpha = fromA + (toA - fromA) * progress
        }
    }

    private fun finishDrag(dx: Float, vx: Float) {
        val top = cards[order[0]]
        val w = width.coerceAtLeast(1).toFloat()
        val shouldDismiss = order.size > 1 && (abs(dx) > w * 0.22f || abs(vx) > 900f * density)
        if (shouldDismiss) {
            busy = true
            val dir = if (abs(dx) > 12f) {
                if (dx > 0) 1 else -1
            } else {
                if (vx >= 0) 1 else -1
            }
            top.animate().cancel()
            top.animate()
                .translationX(dir * w * 0.85f)
                .translationY(dp(-8).toFloat())
                .rotation(dir * 10f)
                .scaleX(0.92f)
                .scaleY(0.92f)
                .alpha(0f)
                .setDuration(260)
                .setInterpolator(exitEase)
                .withEndAction {
                    val idx = order.removeAt(0)
                    order.add(idx)
                    top.translationX = 0f
                    top.translationY = -(min(order.size - 1, maxVis - 1) * peek).toFloat()
                    top.rotation = 0f
                    top.scaleX = 0.88f
                    top.scaleY = 0.88f
                    top.alpha = 0f
                    layoutStack(true)
                    onTopChanged?.invoke(order[0])
                    busy = false
                }
                .start()
        } else {
            layoutStack(true)
        }
    }

    private fun dp(v: Int): Int = (v * density + 0.5f).toInt()

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (order.isEmpty() || busy) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain().apply { addMovement(e) }
                downX = e.x
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                velocityTracker?.addMovement(e)
                val dx = e.x - downX
                if (!dragging && abs(dx) > slop) {
                    dragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                if (dragging) updateDragPreview(dx)
            }
            MotionEvent.ACTION_UP -> {
                velocityTracker?.addMovement(e)
                velocityTracker?.computeCurrentVelocity(1000)
                val vx = velocityTracker?.xVelocity ?: 0f
                if (dragging) {
                    finishDrag(e.x - downX, vx)
                } else {
                    performClick()
                    onTap?.invoke(order[0])
                }
                dragging = false
                velocityTracker?.recycle()
                velocityTracker = null
            }
            MotionEvent.ACTION_CANCEL -> {
                if (dragging) layoutStack(true)
                dragging = false
                velocityTracker?.recycle()
                velocityTracker = null
            }
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()
}
