package com.extrack.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextUtils
import android.text.TextPaint
import android.util.AttributeSet
import android.view.View
import com.extrack.app.util.Money
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

data class SpendingSlice(
    val label: String,
    val color: Int,
    val amountPaise: Long
)

class SpendPieChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private var slices: List<SpendingSlice> = emptyList()
    private val sectorPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val separatorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        strokeWidth = dp(1.5f)
    }
    private val legendDotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val legendTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.ink)
        textSize = dp(11f)
        typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
    }
    private val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.line)
        style = Paint.Style.FILL
    }
    private val emptyTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.ink_muted)
        textSize = dp(12f)
    }

    fun setSlices(newSlices: List<SpendingSlice>) {
        slices = newSlices.filter { it.amountPaise > 0L }
        contentDescription = if (slices.isEmpty()) {
            "No expenses this month"
        } else {
            "This month by category: " + slices.joinToString { "${it.label} ${Money.format(it.amountPaise)}" }
        }
        requestLayout()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val rows = max(1, slices.size)
        val desiredHeight = max(dp(156f).toInt(), dp((rows * 25 + 20).toFloat()).toInt())
        val desiredWidth = dp(320f).toInt()
        setMeasuredDimension(
            resolveSize(desiredWidth, widthMeasureSpec),
            resolveSize(desiredHeight + paddingTop + paddingBottom, heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val contentWidth = (width - paddingLeft - paddingRight).toFloat()
        val contentHeight = (height - paddingTop - paddingBottom).toFloat()
        if (contentWidth <= 0f || contentHeight <= 0f) return

        val pieSize = min(dp(150f), min(contentHeight, contentWidth * 0.43f))
        val centerX = paddingLeft + pieSize / 2f + dp(2f)
        val centerY = paddingTop + contentHeight / 2f
        val radius = pieSize / 2f
        val pieBounds = RectF(centerX - radius, centerY - radius, centerX + radius, centerY + radius)
        val legendLeft = pieBounds.right + dp(15f)
        val legendWidth = (width - paddingRight - legendLeft).coerceAtLeast(dp(36f))

        if (slices.isEmpty()) {
            canvas.drawOval(pieBounds, emptyPaint)
            emptyTextPaint.textAlign = Paint.Align.CENTER
            val emptyLabel = "No expenses yet"
            canvas.drawText(emptyLabel, legendLeft + legendWidth / 2f, centerY + emptyTextPaint.textSize / 3f, emptyTextPaint)
            return
        }

        val total = slices.sumOf { it.amountPaise }.coerceAtLeast(1L)
        var angle = -90f
        slices.forEach { slice ->
            val sweep = (slice.amountPaise.toDouble() / total.toDouble() * 360.0).toFloat()
            sectorPaint.color = slice.color
            canvas.drawArc(pieBounds, angle, sweep, true, sectorPaint)
            val radians = Math.toRadians(angle.toDouble())
            canvas.drawLine(
                centerX,
                centerY,
                centerX + cos(radians).toFloat() * radius,
                centerY + sin(radians).toFloat() * radius,
                separatorPaint
            )
            angle += sweep
        }
        sectorPaint.color = Color.WHITE
        sectorPaint.style = Paint.Style.STROKE
        sectorPaint.strokeWidth = dp(1f)
        canvas.drawOval(pieBounds, sectorPaint)
        sectorPaint.style = Paint.Style.FILL

        val rowHeight = contentHeight / slices.size
        slices.forEachIndexed { index, slice ->
            val centerYForRow = paddingTop + rowHeight * (index + 0.5f)
            legendDotPaint.color = slice.color
            canvas.drawCircle(legendLeft + dp(5f), centerYForRow, dp(4.5f), legendDotPaint)
            val text = "${slice.label}  ${Money.format(slice.amountPaise)}"
            val fitted = TextUtils.ellipsize(
                text,
                 legendTextPaint,
                (legendWidth - dp(18f)).coerceAtLeast(dp(24f)),
                TextUtils.TruncateAt.END
            ).toString()
            val baseline = centerYForRow - (legendTextPaint.ascent() + legendTextPaint.descent()) / 2f
            canvas.drawText(fitted, legendLeft + dp(16f), baseline, legendTextPaint)
        }
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
