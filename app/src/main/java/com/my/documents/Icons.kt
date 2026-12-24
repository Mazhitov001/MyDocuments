package com.my.documents

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View

/** Минималистичные линейные иконки, нарисованные кодом (без картинок и библиотек). */
class IconView(
    context: Context,
    private val kind: String,
    private val tintColor: Int,
    strokeW: Float = 1.75f
) : View(context) {

    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = strokeW
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = tintColor
    }
    private val f = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = tintColor
    }
    private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = tintColor
        textSize = 5.6f
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val r = RectF()

    override fun onDraw(canvas: Canvas) {
        canvas.save()
        canvas.scale(width / 24f, height / 24f)
        drawIcon(canvas)
        canvas.restore()
    }

    private fun rr(c: Canvas, l: Float, tp: Float, rt: Float, b: Float, rad: Float) {
        r.set(l, tp, rt, b)
        c.drawRoundRect(r, rad, rad, p)
    }

    private fun ln(c: Canvas, x1: Float, y1: Float, x2: Float, y2: Float) =
        c.drawLine(x1, y1, x2, y2, p)

    private fun circ(c: Canvas, x: Float, y: Float, rad: Float) = c.drawCircle(x, y, rad, p)

    private fun page(c: Canvas) {
        val path = Path()
        path.moveTo(7f, 3f); path.lineTo(14f, 3f); path.lineTo(19f, 8f); path.lineTo(19f, 19f)
        path.quadTo(19f, 21f, 17f, 21f); path.lineTo(7f, 21f)
        path.quadTo(5f, 21f, 5f, 19f); path.lineTo(5f, 5f); path.quadTo(5f, 3f, 7f, 3f)
        path.close()
        c.drawPath(path, p)
        val fold = Path()
        fold.moveTo(14f, 3f); fold.lineTo(14f, 6f); fold.quadTo(14f, 8f, 16f, 8f); fold.lineTo(19f, 8f)
        c.drawPath(fold, p)
    }

    private fun folder(c: Canvas) {
        val path = Path()
        path.moveTo(3f, 7f); path.quadTo(3f, 5.5f, 4.5f, 5.5f); path.lineTo(9f, 5.5f)
        path.lineTo(11f, 8f); path.lineTo(19.5f, 8f); path.quadTo(21f, 8f, 21f, 9.5f)
        path.lineTo(21f, 17.5f); path.quadTo(21f, 19f, 19.5f, 19f); path.lineTo(4.5f, 19f)
        path.quadTo(3f, 19f, 3f, 17.5f); path.close()
        c.drawPath(path, p)
    }

    private fun person(c: Canvas, cx: Float, cy: Float) {
        circ(c, cx, cy, 2f)
        val path = Path()
        path.moveTo(cx - 3.3f, cy + 5.5f)
        path.quadTo(cx, cy + 1.5f, cx + 3.3f, cy + 5.5f)
        c.drawPath(path, p)
    }

    private fun drawIcon(c: Canvas) {
        when (kind) {
            "folder" -> folder(c)
            "newfolder" -> {
                folder(c)
                ln(c, 12f, 11.5f, 12f, 16.5f); ln(c, 9.5f, 14f, 14.5f, 14f)
            }
            "file" -> page(c)
            "text" -> {
                page(c)
                ln(c, 8.5f, 13f, 15.5f, 13f); ln(c, 8.5f, 16.5f, 13f, 16.5f)
            }
            "requisites" -> {
                rr(c, 3.5f, 4.5f, 20.5f, 19.5f, 3f)
                ln(c, 7.5f, 9.5f, 16.5f, 9.5f)
                ln(c, 7.5f, 13f, 13.5f, 13f)
                c.drawCircle(16.2f, 15.5f, 1.3f, f)
                ln(c, 7.5f, 16.5f, 11.5f, 16.5f)
            }
            "copy" -> {
                rr(c, 8.5f, 8.5f, 19.5f, 19.5f, 2.2f)
                val back = Path()
                back.moveTo(15.5f, 8.5f); back.lineTo(15.5f, 6.2f)
                back.quadTo(15.5f, 4.5f, 13.8f, 4.5f); back.lineTo(6.2f, 4.5f)
                back.quadTo(4.5f, 4.5f, 4.5f, 6.2f); back.lineTo(4.5f, 13.8f)
                back.quadTo(4.5f, 15.5f, 6.2f, 15.5f); back.lineTo(8.5f, 15.5f)
                c.drawPath(back, p)
            }
            "doc" -> {
                page(c)
                ln(c, 8.5f, 12f, 15.5f, 12f); ln(c, 8.5f, 15f, 15.5f, 15f); ln(c, 8.5f, 18f, 12.5f, 18f)
            }
            "pdf" -> {
                page(c)
                c.drawText("PDF", 12f, 17f, t)
            }
            "sheet" -> {
                page(c)
                rr(c, 8f, 11.5f, 16f, 18f, 1f)
                ln(c, 8f, 14.7f, 16f, 14.7f); ln(c, 12f, 11.5f, 12f, 18f)
            }
            "slides" -> {
                rr(c, 3.5f, 5f, 20.5f, 16f, 2f)
                ln(c, 12f, 16f, 12f, 20f); ln(c, 8f, 20f, 16f, 20f)
            }
            "image" -> {
                rr(c, 3.5f, 5f, 20.5f, 19f, 2.5f)
                circ(c, 9f, 10f, 1.6f)
                val path = Path()
                path.moveTo(4f, 17.5f); path.lineTo(10f, 12.5f); path.lineTo(14f, 16f)
                path.lineTo(16.5f, 13.5f); path.lineTo(20f, 17f)
                c.drawPath(path, p)
            }
            "archive" -> {
                rr(c, 4f, 8f, 20f, 20f, 2f)
                rr(c, 3f, 4f, 21f, 8f, 1.5f)
                ln(c, 10f, 13f, 14f, 13f)
            }
            "audio" -> {
                circ(c, 8f, 17f, 2.5f); circ(c, 17f, 15f, 2.5f)
                ln(c, 10.5f, 17f, 10.5f, 6f); ln(c, 19.5f, 15f, 19.5f, 4f); ln(c, 10.5f, 6f, 19.5f, 4f)
            }
            "video" -> {
                rr(c, 3f, 5f, 21f, 19f, 3f)
                val path = Path()
                path.moveTo(10f, 9f); path.lineTo(15f, 12f); path.lineTo(10f, 15f); path.close()
                c.drawPath(path, p)
            }
            "id" -> {
                rr(c, 3f, 5f, 21f, 19f, 2.5f)
                person(c, 8.5f, 10.5f)
                ln(c, 14f, 10f, 18f, 10f); ln(c, 14f, 13f, 18f, 13f)
            }
            "license" -> {
                rr(c, 3f, 5f, 21f, 19f, 2.5f)
                rr(c, 5.5f, 8f, 11.5f, 14f, 1.2f)
                ln(c, 14f, 9f, 18.5f, 9f); ln(c, 14f, 12f, 18.5f, 12f); ln(c, 5.5f, 16.3f, 18.5f, 16.3f)
            }
            "passport" -> {
                rr(c, 5f, 3f, 19f, 21f, 2.5f)
                circ(c, 12f, 10.5f, 3.6f)
                r.set(10.4f, 6.9f, 13.6f, 14.1f); c.drawOval(r, p)
                ln(c, 8.4f, 10.5f, 15.6f, 10.5f)
                ln(c, 8.5f, 17.5f, 15.5f, 17.5f)
            }
            "card" -> {
                rr(c, 3f, 5f, 21f, 19f, 2.5f)
                ln(c, 3f, 10f, 21f, 10f); ln(c, 6.5f, 15f, 10.5f, 15f)
            }
            "health" -> {
                val path = Path()
                path.moveTo(10f, 4f); path.lineTo(14f, 4f); path.lineTo(14f, 10f); path.lineTo(20f, 10f)
                path.lineTo(20f, 14f); path.lineTo(14f, 14f); path.lineTo(14f, 20f); path.lineTo(10f, 20f)
                path.lineTo(10f, 14f); path.lineTo(4f, 14f); path.lineTo(4f, 10f); path.lineTo(10f, 10f)
                path.close()
                c.drawPath(path, p)
            }
            "home" -> {
                val roof = Path()
                roof.moveTo(3.5f, 11f); roof.lineTo(12f, 4f); roof.lineTo(20.5f, 11f)
                c.drawPath(roof, p)
                val body = Path()
                body.moveTo(6f, 9.5f); body.lineTo(6f, 20f); body.lineTo(18f, 20f); body.lineTo(18f, 9.5f)
                c.drawPath(body, p)
                ln(c, 10f, 20f, 10f, 14f); ln(c, 14f, 20f, 14f, 14f); ln(c, 10f, 14f, 14f, 14f)
            }
            "car" -> {
                val path = Path()
                path.moveTo(4f, 15f); path.lineTo(5.6f, 10.2f); path.quadTo(6.1f, 8.5f, 7.8f, 8.5f)
                path.lineTo(16.2f, 8.5f); path.quadTo(17.9f, 8.5f, 18.4f, 10.2f)
                path.lineTo(20f, 15f); path.lineTo(20f, 18f); path.lineTo(4f, 18f); path.close()
                c.drawPath(path, p)
                circ(c, 8f, 18.3f, 1.7f); circ(c, 16f, 18.3f, 1.7f)
                ln(c, 4f, 14f, 20f, 14f)
            }
            "work" -> {
                rr(c, 3f, 8f, 21f, 20f, 2.5f)
                val h = Path()
                h.moveTo(9f, 8f); h.lineTo(9f, 6f); h.quadTo(9f, 5f, 10f, 5f); h.lineTo(14f, 5f)
                h.quadTo(15f, 5f, 15f, 6f); h.lineTo(15f, 8f)
                c.drawPath(h, p)
                ln(c, 3f, 13f, 21f, 13f)
            }
            "check_off" -> circ(c, 12f, 12f, 8.5f)
            "check_on" -> {
                circ(c, 12f, 12f, 8.5f)
                c.drawCircle(12f, 12f, 4.8f, f)
            }
            "close" -> {
                ln(c, 6f, 6f, 18f, 18f); ln(c, 18f, 6f, 6f, 18f)
            }
            "plus" -> {
                ln(c, 12f, 5f, 12f, 19f); ln(c, 5f, 12f, 19f, 12f)
            }
            "back" -> {
                ln(c, 5f, 12f, 19f, 12f)
                val a = Path()
                a.moveTo(11f, 6f); a.lineTo(5f, 12f); a.lineTo(11f, 18f)
                c.drawPath(a, p)
            }
            "next" -> {
                ln(c, 5f, 12f, 19f, 12f)
                val a = Path()
                a.moveTo(13f, 6f); a.lineTo(19f, 12f); a.lineTo(13f, 18f)
                c.drawPath(a, p)
            }
            "external" -> {
                val box = Path()
                box.moveTo(11f, 6f); box.lineTo(6.5f, 6f); box.quadTo(4.5f, 6f, 4.5f, 8f)
                box.lineTo(4.5f, 17.5f); box.quadTo(4.5f, 19.5f, 6.5f, 19.5f)
                box.lineTo(16f, 19.5f); box.quadTo(18f, 19.5f, 18f, 17.5f); box.lineTo(18f, 13f)
                c.drawPath(box, p)
                val ar = Path()
                ar.moveTo(14f, 4.5f); ar.lineTo(19.5f, 4.5f); ar.lineTo(19.5f, 10f)
                c.drawPath(ar, p)
                ln(c, 19.5f, 4.5f, 11f, 13f)
            }
            "more" -> {
                c.drawCircle(12f, 5.5f, 1.6f, f); c.drawCircle(12f, 12f, 1.6f, f); c.drawCircle(12f, 18.5f, 1.6f, f)
            }
            "search" -> {
                circ(c, 10.5f, 10.5f, 5.5f); ln(c, 14.5f, 14.5f, 19.5f, 19.5f)
            }
            "theme" -> {
                circ(c, 12f, 12f, 8f)
                val half = Path()
                half.moveTo(12f, 4f)
                r.set(4f, 4f, 20f, 20f)
                half.arcTo(r, -90f, 180f)
                half.close()
                c.drawPath(half, f)
            }
            "settings" -> {
                val ys = floatArrayOf(7f, 12f, 17f)
                val xs = floatArrayOf(15f, 8f, 14f)
                for (i in 0..2) {
                    ln(c, 4f, ys[i], xs[i] - 2.6f, ys[i])
                    ln(c, xs[i] + 2.6f, ys[i], 20f, ys[i])
                    circ(c, xs[i], ys[i], 2.6f)
                }
            }
            "lock" -> {
                rr(c, 5f, 11f, 19f, 20f, 2.5f)
                val s = Path()
                s.moveTo(8f, 11f); s.lineTo(8f, 8f)
                r.set(8f, 4f, 16f, 12f)
                s.arcTo(r, 180f, 180f)
                s.lineTo(16f, 11f)
                c.drawPath(s, p)
                c.drawCircle(12f, 15.5f, 1.1f, f)
            }
            else -> page(c)
        }
    }
}
