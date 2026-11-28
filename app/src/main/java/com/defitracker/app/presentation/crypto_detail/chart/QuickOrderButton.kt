package com.defitracker.app.presentation.crypto_detail.chart

import android.graphics.Canvas

internal fun PriceCombinedChart.drawQuickOrderButton(canvas: Canvas) {
    quickOrderHitRect.setEmpty()
    if (!priceTagExpanded || toolRef.value != DrawingTool.NONE || lastPriceTagRect.isEmpty) return

    val segmentWidth = 30f * density
    val right = lastPriceTagRect.left
    val left = right - segmentWidth
    if (left < viewPortHandler.contentLeft()) return

    val top = lastPriceTagRect.top
    val bottom = lastPriceTagRect.bottom
    val radius = 6f
    quickOrderHitRect.set(left, top, right, bottom)

    // mismo color que el precio: el "+" forma un control pegado al pill
    quickOrderPaint.color = lastPriceTagPaint.color
    canvas.drawRoundRect(left, top, right, bottom, radius, radius, quickOrderPaint)
    canvas.drawRect(left + radius, top, right, bottom, quickOrderPaint)
    canvas.drawRect(right - radius, top, right + radius, bottom, quickOrderPaint)

    quickOrderPlusPaint.strokeWidth = 1.5f
    canvas.drawLine(right, top + 6f, right, bottom - 6f, quickOrderPlusPaint)
    val cx = (left + right) / 2f
    val cy = (top + bottom) / 2f
    val arm = segmentWidth * .22f
    quickOrderPlusPaint.strokeWidth = 2f
    canvas.drawLine(cx - arm, cy, cx + arm, cy, quickOrderPlusPaint)
    canvas.drawLine(cx, cy - arm, cx, cy + arm, quickOrderPlusPaint)
}

internal fun PriceCombinedChart.quickOrderHit(x: Float, y: Float): Boolean =
    !quickOrderHitRect.isEmpty && quickOrderHitRect.contains(x, y)

internal fun PriceCombinedChart.quickOrderIsAvailable(): Boolean = toolRef.value == DrawingTool.NONE
