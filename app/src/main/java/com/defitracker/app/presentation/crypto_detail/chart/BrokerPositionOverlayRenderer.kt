package com.defitracker.app.presentation.crypto_detail.chart

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Color as AndroidColor
import com.defitracker.app.tradedesk.domain.TradePnl
import com.defitracker.app.tradedesk.domain.TradeTpsl
import com.defitracker.app.tradedesk.domain.TradeSymbols
import com.defitracker.app.tradedesk.domain.model.TradePosition
import com.defitracker.app.ui.theme.ChartColors
import com.github.mikephil.charting.components.YAxis
import java.util.Locale

internal data class BrokerOverlayHit(val position: TradePosition, val kind: String, val rect: RectF, val level: Double, val isChip: Boolean)

internal data class PendingBrokerLevel(val position: TradePosition, val kind: String, val price: Double)

internal fun PriceCombinedChart.drawBrokerPositions(canvas: Canvas) {
    brokerOverlayHits.clear()
    val state = stateRef.value
    val symbol = TradeSymbols.canonical(state.symbol)
    val positions = brokerPositions.filter { TradeSymbols.canonical(it.symbol) == symbol }
    if (positions.isEmpty() || state.candles.isEmpty()) return
    val trans = getTransformer(YAxis.AxisDependency.LEFT)
    val right = viewPortHandler.contentRight()
    val left = viewPortHandler.contentLeft()
    val top = viewPortHandler.contentTop()
    val bottom = viewPortHandler.contentBottom()
    val density = density.coerceAtLeast(1f)
    val multiple = positions.map { it.exchange }.distinct().size > 1
    positions.forEachIndexed { positionIndex, position ->
        val pnl = TradePnl.live(position, brokerLivePrice.takeIf { it > 0.0 } ?: position.markPrice)
        val color = AndroidColor.parseColor(if (pnl >= 0.0) ChartColors.CHART_GREEN_HEX else ChartColors.CHART_RED_HEX)
        val priceY = { value: Double ->
            floatArrayOf(0f, value.toFloat()).also { trans.pointValuesToPixel(it) }[1]
        }
        val entryY = priceY(position.entryPrice)
        if (entryY in top..bottom) {
            brokerEntryPaint.color = color
            canvas.drawLine(left, entryY, right, entryY, brokerEntryPaint)
            val brokerInitial = when (position.exchange) { "mexc" -> "M"; "bitunix" -> "U"; "bingx" -> "B"; else -> position.exchange.take(1).uppercase(Locale.US) }
            val prefix = if (multiple) "$brokerInitial " else ""
            val pct = if (position.margin > 0.0) pnl / position.margin * 100.0 else Double.NaN
            val pnlText = String.format(Locale.US, "%+.2f USDT", pnl)
            val pctText = if (pct.isFinite()) String.format(Locale.US, "(%+.1f%%)", pct) else "(—)"
            val label = "$prefix${position.side} ${position.leverage}x · $pnlText $pctText"
            val tagW = brokerLabelPaint.measureText(label) + 12f * density
            val tagH = 20f * density
            val labelRect = RectF((right - tagW).coerceAtLeast(left), entryY - tagH - 2f, right, entryY - 2f)
            canvas.drawRoundRect(labelRect, 4f * density, 4f * density, brokerChipPaint)
            brokerLabelPaint.color = color
            canvas.drawText(label, labelRect.left + 6f * density, labelRect.bottom - 5f * density, brokerLabelPaint)

            val chipW = 29f * density
            val chipH = 22f * density
            val gap = 3f * density
            val chipsRight = right - 2f * density
            val chipsTop = (entryY + 3f * density + positionIndex * (chipH + gap)).coerceAtMost(bottom - chipH)
            listOf("TP", "SL", "BE").forEachIndexed { index, text ->
                val rect = RectF(chipsRight - (index + 1) * chipW - index * gap, chipsTop,
                    chipsRight - index * (chipW + gap), chipsTop + chipH)
                val enabled = text != "BE" || TradeTpsl.breakEvenPrice(position, position.side == "LONG") != null
                brokerChipPaint.color = if (enabled) AndroidColor.parseColor(ChartColors.CARD_HEX) else AndroidColor.parseColor(ChartColors.CARD_HEX)
                canvas.drawRoundRect(rect, 4f * density, 4f * density, brokerChipPaint)
                brokerLabelPaint.color = if (enabled) AndroidColor.WHITE else AndroidColor.GRAY
                brokerLabelPaint.textSize = 10f * density
                canvas.drawText(text, rect.centerX() - brokerLabelPaint.measureText(text) / 2f, rect.centerY() + 3.5f * density, brokerLabelPaint)
                brokerOverlayHits += BrokerOverlayHit(position, text, RectF(rect.left - 5f * density, rect.top - 5f * density, rect.right + 5f * density, rect.bottom + 5f * density), position.entryPrice, true)
            }
        }
        listOf("TP" to position.tp, "SL" to position.sl).forEach { (kind, originalLevel) ->
            val preview = brokerPreview?.takeIf { it.position.positionId == position.positionId && (it.kind == kind || (it.kind == "BE" && kind == "SL")) }
            val level = preview?.price ?: originalLevel
            if (level > 0.0) {
                val y = priceY(level)
                if (y >= top && y <= bottom) {
                    brokerLevelPaint.color = color
                    canvas.drawLine(left, y, right, y, brokerLevelPaint)
                    brokerOverlayHits += BrokerOverlayHit(position, kind, RectF(left, y - 10f * density, right, y + 10f * density), level, false)
                }
            }
        }
    }
}

internal fun PriceCombinedChart.brokerOverlayHit(x: Float, y: Float): BrokerOverlayHit? =
    brokerOverlayHits.firstOrNull { it.isChip && it.rect.contains(x, y) }
        ?: brokerOverlayHits.lastOrNull { it.rect.contains(x, y) }
