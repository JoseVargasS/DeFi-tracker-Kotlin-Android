package com.defitracker.app.presentation.crypto_detail.chart

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF

// chip unico del chart: fondo redondeado + texto. Antes cada tag repetia su propio
// drawRoundRect + drawText con otro radio y otro padding, y se veian distintos.
// El rect lo calcula el llamador porque cada tag clampa contra un borde distinto.
private const val CHIP_RADIUS = 4f
private const val CHIP_PAD_X = 7f

internal fun drawChartChip(
    canvas: Canvas,
    text: String,
    textPaint: Paint,
    bg: Paint,
    rect: RectF,
    radius: Float = CHIP_RADIUS,
    padX: Float = CHIP_PAD_X
) {
    canvas.drawRoundRect(rect, radius, radius, bg)
    val x = when (textPaint.textAlign) {
        Paint.Align.CENTER -> rect.centerX()
        Paint.Align.RIGHT -> rect.right - padX
        else -> rect.left + padX
    }
    // 0.35 de la altura de texto deja la linea base centrada, no pegada al borde
    canvas.drawText(text, x, rect.centerY() + textPaint.textSize * 0.35f, textPaint)
}
