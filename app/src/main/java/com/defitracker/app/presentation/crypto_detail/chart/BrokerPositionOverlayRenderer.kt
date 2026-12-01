package com.defitracker.app.presentation.crypto_detail.chart

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Color as AndroidColor
import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.TradePnl
import com.defitracker.app.tradedesk.domain.TradeTpsl
import com.defitracker.app.tradedesk.domain.TradeSymbols
import com.defitracker.app.tradedesk.domain.model.TradePosition
import com.defitracker.app.ui.theme.ChartColors
import com.github.mikephil.charting.components.YAxis
import java.util.Locale

internal data class BrokerOverlayHit(val position: TradePosition, val kind: String, val rect: RectF, val level: Double, val isChip: Boolean)

internal data class PendingBrokerLevel(val position: TradePosition, val kind: String, val price: Double)

private val BROKER_GREEN_INT = AndroidColor.parseColor(ChartColors.CHART_GREEN_HEX)
private val BROKER_RED_INT = AndroidColor.parseColor(ChartColors.CHART_RED_HEX)
private val BROKER_CARD_INT = AndroidColor.parseColor(ChartColors.CARD_HEX)
private val BROKER_CHIP_LABELS = arrayOf("TP", "SL", "BE")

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
    val firstExchange = positions.first().exchange
    val multiple = positions.any { it.exchange != firstExchange }
    val pt = chartScratchPt
    val rect = chartScratchRect
    positions.forEachIndexed { positionIndex, position ->
        val pnl = TradePnl.live(position, brokerLivePrice.takeIf { it > 0.0 } ?: position.markPrice)
        val color = if (pnl >= 0.0) BROKER_GREEN_INT else BROKER_RED_INT
        pt[0] = 0f
        pt[1] = position.entryPrice.toFloat()
        trans.pointValuesToPixel(pt)
        val entryY = pt[1]
        if (entryY in top..bottom) {
            brokerEntryPaint.color = color
            canvas.drawLine(left, entryY, right, entryY, brokerEntryPaint)
            val brokerInitial = TradeBrokers.initial(position.exchange)
            val prefix = if (multiple) "$brokerInitial " else ""
            val pct = if (position.margin > 0.0) pnl / position.margin * 100.0 else Double.NaN
            val pnlText = String.format(Locale.US, "%+.2f USDT", pnl)
            val pctText = if (pct.isFinite()) String.format(Locale.US, "(%+.1f%%)", pct) else "(—)"
            val label = "$prefix${position.side} ${position.leverage}x · $pnlText $pctText"
            val tagW = brokerLabelPaint.measureText(label) + 12f * density
            val tagH = 20f * density
            rect.set((right - tagW).coerceAtLeast(left), entryY - tagH - 2f, right, entryY - 2f)
            brokerChipPaint.color = BROKER_CARD_INT
            canvas.drawRoundRect(rect, 4f * density, 4f * density, brokerChipPaint)
            brokerLabelPaint.color = color
            canvas.drawText(label, rect.left + 6f * density, rect.bottom - 5f * density, brokerLabelPaint)

            val chipW = 29f * density
            val chipH = 22f * density
            val gap = 3f * density
            val chipsRight = right - 2f * density
            val chipsTop = (entryY + 3f * density + positionIndex * (chipH + gap)).coerceAtMost(bottom - chipH)
            for (index in BROKER_CHIP_LABELS.indices) {
                val text = BROKER_CHIP_LABELS[index]
                rect.set(
                    chipsRight - (index + 1) * chipW - index * gap,
                    chipsTop,
                    chipsRight - index * (chipW + gap),
                    chipsTop + chipH
                )
                val enabled = text != "BE" || TradeTpsl.breakEvenPrice(
                    position,
                    position.side == "LONG",
                    TradeTpsl.beSlippageFor(position.exchange)
                ) != null
                brokerChipPaint.color = BROKER_CARD_INT
                canvas.drawRoundRect(rect, 4f * density, 4f * density, brokerChipPaint)
                brokerLabelPaint.color = if (enabled) AndroidColor.WHITE else AndroidColor.GRAY
                brokerLabelPaint.textSize = 10f * density
                canvas.drawText(text, rect.centerX() - brokerLabelPaint.measureText(text) / 2f, rect.centerY() + 3.5f * density, brokerLabelPaint)
                brokerOverlayHits += BrokerOverlayHit(position, text, RectF(rect.left - 5f * density, rect.top - 5f * density, rect.right + 5f * density, rect.bottom + 5f * density), position.entryPrice, true)
            }
        }
        drawBrokerLevelLine(canvas, position, "TP", position.tp, color, left, right, top, bottom, density, trans, pt)
        drawBrokerLevelLine(canvas, position, "SL", position.sl, color, left, right, top, bottom, density, trans, pt)
    }
}

private fun PriceCombinedChart.drawBrokerLevelLine(
    canvas: Canvas,
    position: TradePosition,
    kind: String,
    originalLevel: Double,
    color: Int,
    left: Float,
    right: Float,
    top: Float,
    bottom: Float,
    density: Float,
    trans: com.github.mikephil.charting.utils.Transformer,
    pt: FloatArray
) {
    val preview = brokerPreview?.takeIf {
        it.position.positionId == position.positionId && (it.kind == kind || (it.kind == "BE" && kind == "SL"))
    }
    val level = preview?.price ?: originalLevel
    if (level <= 0.0) return
    pt[0] = 0f
    pt[1] = level.toFloat()
    trans.pointValuesToPixel(pt)
    val y = pt[1]
    if (y in top..bottom) {
        brokerLevelPaint.color = color
        canvas.drawLine(left, y, right, y, brokerLevelPaint)
        brokerOverlayHits += BrokerOverlayHit(position, kind, RectF(left, y - 10f * density, right, y + 10f * density), level, false)
    }
}

internal fun PriceCombinedChart.brokerOverlayHit(x: Float, y: Float): BrokerOverlayHit? =
    brokerOverlayHits.firstOrNull { it.isChip && it.rect.contains(x, y) }
        ?: brokerOverlayHits.lastOrNull { it.rect.contains(x, y) }
