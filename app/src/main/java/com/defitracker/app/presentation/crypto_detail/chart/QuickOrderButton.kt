package com.defitracker.app.presentation.crypto_detail.chart

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import com.defitracker.app.ui.theme.ChartColors

internal fun PriceCombinedChart.drawQuickOrderButton(canvas: Canvas) {
    if (toolRef.value != DrawingTool.NONE || yTagRect.isEmpty) {
        quickOrderHitRect.setEmpty()
        return
    }
    val diameter = 28f * density
    val hitSize = 48f * density
    val cx = yTagRect.left - diameter * .62f
    val cy = yTagRect.centerY()
    quickOrderHitRect.set(cx - hitSize / 2, cy - hitSize / 2, cx + hitSize / 2, cy + hitSize / 2)
    quickOrderCircleRect.set(cx - diameter / 2, cy - diameter / 2, cx + diameter / 2, cy + diameter / 2)
    quickOrderPaint.color = android.graphics.Color.parseColor(ChartColors.BLUE_HEX)
    canvas.drawCircle(cx, cy, diameter / 2, quickOrderPaint)
    val stroke = diameter * .075f
    canvas.drawLine(cx - diameter * .23f, cy, cx + diameter * .23f, cy, quickOrderPlusPaint.apply { strokeWidth = stroke })
    canvas.drawLine(cx, cy - diameter * .23f, cx, cy + diameter * .23f, quickOrderPlusPaint)
}

internal fun PriceCombinedChart.quickOrderHit(x: Float, y: Float): Boolean =
    !quickOrderHitRect.isEmpty && quickOrderHitRect.contains(x, y)

internal fun PriceCombinedChart.quickOrderIsAvailable(): Boolean = toolRef.value == DrawingTool.NONE
