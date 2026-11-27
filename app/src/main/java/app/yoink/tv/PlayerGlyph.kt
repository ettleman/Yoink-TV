package app.yoink.tv

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable

/** Crisp, matching player icons at any TV density. Labels remain available to accessibility. */
class PlayerGlyph(private val kind: String) : Drawable() {
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).also { it.color = Color.WHITE; it.strokeWidth = 1.8f; it.strokeCap = Paint.Cap.ROUND; it.strokeJoin = Paint.Join.ROUND }
    override fun draw(canvas: Canvas) {
        canvas.save(); canvas.translate(bounds.left.toFloat(), bounds.top.toFloat()); canvas.scale(bounds.width() / 24f, bounds.height() / 24f)
        fun path(fill: Boolean = false, points: Path.() -> Unit) { pen.style = if (fill) Paint.Style.FILL else Paint.Style.STROKE; canvas.drawPath(Path().apply(points), pen) }
        when (kind) {
            "play" -> path(true) { moveTo(7f, 4f); lineTo(21f, 12f); lineTo(7f, 20f); close() }
            "pause" -> { pen.style = Paint.Style.FILL; canvas.drawRoundRect(6f, 4f, 10f, 20f, 1.3f, 1.3f, pen); canvas.drawRoundRect(14f, 4f, 18f, 20f, 1.3f, 1.3f, pen) }
            "rewind", "forward" -> {
                if (kind == "rewind") { canvas.translate(24f, 0f); canvas.scale(-1f, 1f) }
                path(true) { moveTo(2f, 5f); lineTo(12f, 12f); lineTo(2f, 19f); close(); moveTo(12f, 5f); lineTo(22f, 12f); lineTo(12f, 19f); close() }
            }
            "captions" -> {
                pen.style = Paint.Style.STROKE; canvas.drawRoundRect(2f, 4f, 22f, 20f, 3f, 3f, pen)
                path { moveTo(10f, 9f); cubicTo(5f, 6f, 5f, 18f, 10f, 15f); moveTo(18f, 9f); cubicTo(13f, 6f, 13f, 18f, 18f, 15f) }
            }
            "mini" -> {
                pen.style = Paint.Style.STROKE; canvas.drawRoundRect(2f, 4f, 22f, 20f, 2f, 2f, pen)
                pen.style = Paint.Style.FILL; canvas.drawRoundRect(12f, 12f, 19f, 17f, 1f, 1f, pen)
            }
            "rotate" -> { pen.style = Paint.Style.STROKE; canvas.drawArc(4f, 4f, 20f, 20f, -70f, 290f, false, pen); path { moveTo(11f, 1f); lineTo(17f, 4f); lineTo(12f, 8f) } }
            "close" -> path { moveTo(6f, 6f); lineTo(18f, 18f); moveTo(18f, 6f); lineTo(6f, 18f) }
        }
        canvas.restore()
    }
    override fun setAlpha(alpha: Int) { pen.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(filter: ColorFilter?) { pen.colorFilter = filter; invalidateSelf() }
    @Deprecated("Drawable opacity is not used") override fun getOpacity() = PixelFormat.TRANSLUCENT
    override fun getIntrinsicWidth() = 24
    override fun getIntrinsicHeight() = 24
}
