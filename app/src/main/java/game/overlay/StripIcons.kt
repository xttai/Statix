package game.overlay

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path

/** Original 24-unit glyphs. Geometry is shared across all redraws. */
internal object StripIcons {
    private val cube =
        Path().apply {
            moveTo(10.7f, 2.1f)
            quadTo(12f, 1.4f, 13.3f, 2.1f)
            lineTo(20.1f, 5.9f)
            quadTo(21.3f, 6.6f, 21.3f, 8f)
            lineTo(21.3f, 16f)
            quadTo(21.3f, 17.4f, 20.1f, 18.1f)
            lineTo(13.3f, 21.9f)
            quadTo(12f, 22.6f, 10.7f, 21.9f)
            lineTo(3.9f, 18.1f)
            quadTo(2.7f, 17.4f, 2.7f, 16f)
            lineTo(2.7f, 8f)
            quadTo(2.7f, 6.6f, 3.9f, 5.9f)
            close()
            moveTo(3.4f, 6.9f)
            lineTo(12f, 11.8f)
            lineTo(20.6f, 6.9f)
            moveTo(12f, 11.8f)
            lineTo(12f, 21.8f)
        }
    private val thermometer =
        Path().apply {
            moveTo(7f, 12.9f)
            lineTo(7f, 5f)
            cubicTo(7f, .5f, 13.6f, .5f, 13.6f, 5f)
            lineTo(13.6f, 12.9f)
            cubicTo(17.6f, 16f, 15.4f, 22.1f, 10.3f, 22.1f)
            cubicTo(5.2f, 22.1f, 3f, 16f, 7f, 12.9f)
            close()
        }
    private val bolt =
        Path().apply {
            moveTo(14.1f, 1.4f)
            quadTo(15.4f, .1f, 15.1f, 2.2f)
            lineTo(13.7f, 9.5f)
            lineTo(19.1f, 9.5f)
            quadTo(20.8f, 9.5f, 19.6f, 11.1f)
            lineTo(9.8f, 22.6f)
            quadTo(8.4f, 24f, 8.8f, 21.9f)
            lineTo(10.3f, 14.4f)
            lineTo(4.9f, 14.4f)
            quadTo(3.2f, 14.4f, 4.4f, 12.9f)
            close()
        }

    fun draw(c: Canvas, p: Paint, index: Int, data: MonitorData?) {
        c.save()
        c.scale(.046f, .046f)
        c.translate(-12f, -12f)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2f
        when (index) {
            0 -> {
                c.drawRoundRect(4.4f, 4.4f, 19.6f, 19.6f, 3.5f, 3.5f, p)
                for (j in 0..2) {
                    val x = 8f + 4 * j
                    c.drawLine(x, 1.7f, x, 4.4f, p)
                    c.drawLine(x, 19.6f, x, 22.3f, p)
                    c.drawLine(1.7f, x, 4.4f, x, p)
                    c.drawLine(19.6f, x, 22.3f, x, p)
                }
                p.style = Paint.Style.FILL
                c.drawRoundRect(8f, 8f, 16f, 16f, 1.7f, 1.7f, p)
            }
            1 -> c.drawPath(cube, p)
            2 -> {
                c.drawArc(1.9f, 3.1f, 22.1f, 23.3f, 146f, 248f, false, p)
                c.drawLine(12f, 14f, 17.2f, 8.6f, p)
                p.style = Paint.Style.FILL
                c.drawCircle(12f, 14f, 2.3f, p)
                for (i in 0..3) c.drawCircle(
                    5f + 2.35f * i,
                    13.2f - 2.32f * i + 0.33f * i * i,
                    1f,
                    p,
                )
            }
            3 -> {
                c.drawPath(thermometer, p)
                c.drawLine(10.3f, 9.8f, 10.3f, 17f, p)
                c.drawLine(17.4f, 5f, 20.1f, 5f, p)
                c.drawLine(17.4f, 9.1f, 19f, 9.1f, p)
                p.style = Paint.Style.FILL
                c.drawCircle(10.3f, 17f, 2.1f, p)
            }
            4 -> {
                c.drawRoundRect(.6f, 5.5f, 20f, 18.5f, 3.6f, 3.6f, p)
                c.drawLine(23.1f, 10.6f, 23.1f, 13.4f, p)
                p.style = Paint.Style.FILL
                if (data?.label == "充电") {
                    c.translate(10.3f, 12f)
                    c.scale(.48f, .48f)
                    c.translate(-12f, -12f)
                    c.drawPath(bolt, p)
                } else if (data?.available == true) {
                    val pct = data.value.toIntOrNull()?.coerceIn(0, 100) ?: 0
                    c.drawRoundRect(3f, 8f, 3f + 14.6f * pct / 100f, 16f, 1.4f, 1.4f, p)
                }
            }
            5 -> {
                c.drawCircle(12f, 12f, 9.9f, p)
                c.drawLine(12f, 5.9f, 12f, 12.1f, p)
                c.drawLine(12f, 12.1f, 16.3f, 14.7f, p)
            }
            6 -> {
                p.style = Paint.Style.FILL
                c.drawPath(bolt, p)
            }
        }
        c.restore()
    }
}
