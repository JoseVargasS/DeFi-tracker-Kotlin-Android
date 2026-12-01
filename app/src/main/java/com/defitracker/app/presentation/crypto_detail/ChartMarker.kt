package com.defitracker.app.presentation.crypto_detail

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color as GraphicsColor
import android.graphics.Typeface
import android.widget.TextView
import com.defitracker.app.R
import com.defitracker.app.ui.theme.ChartColors
import com.github.mikephil.charting.charts.BarLineChartBase
import com.github.mikephil.charting.components.MarkerView
import com.github.mikephil.charting.data.Entry
import com.github.mikephil.charting.highlight.Highlight
import com.github.mikephil.charting.utils.MPPointF
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Marcador OHLCV del chart y su typeface cacheada, fuera del archivo del
// composable: no comparten estado con nada mas. (V) docs/CHART_PIPELINE.md §9

// la fuente se lee de disco una sola vez por proceso, no en cada montaje de chart

import com.defitracker.app.core.formatPriceForChart
import com.defitracker.app.core.formatCompactVol
internal var cachedChartTypeface: android.graphics.Typeface? = null

// ─── FIX 2 & 3: OKX MARKER ───────────────────────────────────────────────────
/**
 * Full OKX-style marker: shows OHLCV card next to the candle.
 * Fix 3: accepts a lambda so it always reads the latest [CryptoDetailState].
 */
@SuppressLint("ViewConstructor", "SetTextI18n")
class OKXChartMarker(
    context: android.content.Context,
    private val stateProvider: () -> CryptoDetailState
) : MarkerView(context, R.layout.chart_marker) {

    private val tvTime: TextView = findViewById(R.id.tvTime)
    private val tvOpen: TextView = findViewById(R.id.tvOpen)
    private val tvHigh: TextView = findViewById(R.id.tvHigh)
    private val tvLow: TextView = findViewById(R.id.tvLow)
    private val tvClose: TextView = findViewById(R.id.tvClose)
    private val tvChange: TextView = findViewById(R.id.tvChange)
    private val tvChangePct: TextView = findViewById(R.id.tvChangePct)
    private val tvVolume: TextView = findViewById(R.id.tvVolume)

    private val daySdf = SimpleDateFormat("MM/dd", Locale.US)
    private val yearSdf = SimpleDateFormat("yyyy/MM/dd", Locale.US)
    private val hourSdf = SimpleDateFormat("MM/dd, HH:mm", Locale.US)

    private var lastHighlight: Highlight? = null
    override fun refreshContent(e: Entry?, highlight: Highlight?) {
        lastHighlight = highlight
        e?.let {
            val state = stateProvider()
            val index = it.x.toInt()
            if (index >= 0 && index < state.candles.size) {
                val candle = state.candles[index]
                val change = candle.close - candle.open
                val changePct = if (candle.open != 0.0) change / candle.open * 100 else 0.0
                val isUp = change >= 0
                val changeColor = if (isUp)
                    GraphicsColor.parseColor(ChartColors.APP_GREEN_HEX)
                else
                    GraphicsColor.parseColor(ChartColors.APP_RED_HEX)

                val isDaily = state.selectedInterval.isCalendarInterval()
                val sdf = when {
                    state.candles.spansMultipleYears() -> yearSdf
                    isDaily -> daySdf
                    else -> hourSdf
                }
                tvTime.text = sdf.format(Date(candle.time))
                val markerExt = state.daySubDollar
                tvOpen.text = formatPriceForChart(candle.open, markerExt)
                tvHigh.text = formatPriceForChart(candle.high, markerExt)
                tvLow.text = formatPriceForChart(candle.low, markerExt)
                tvClose.text = formatPriceForChart(candle.close, markerExt)
                tvChange.text = (if (isUp) "+" else "") + formatPriceForChart(change, markerExt)
                tvChange.setTextColor(changeColor)
                tvChangePct.text = (if (isUp) "+" else "") + String.format(Locale.US, "%.2f", changePct) + "%"
                tvChangePct.setTextColor(changeColor)
                tvVolume.text = formatCompactVol(candle.volume)
            } else if (index >= state.candles.size && state.candles.isNotEmpty()) {
                // zona virtual: hora proyectada, sin OHLC
                val t = fibIndexToTime(state.candles, index, state.selectedInterval)
                tvTime.text = hourSdf.format(Date(t))
                tvOpen.text = "—"
                tvHigh.text = "—"
                tvLow.text = "—"
                tvClose.text = "—"
                tvChange.text = "—"
                tvChangePct.text = "—"
                tvVolume.text = "—"
            }
        }
        super.refreshContent(e, highlight)
    }

    override fun getOffset(): com.github.mikephil.charting.utils.MPPointF {
        val chart = chartView as? BarLineChartBase<*>
        val x = lastHighlight?.x ?: 0f
        val midX = if (chart != null) (chart.lowestVisibleX + chart.highestVisibleX) / 2f else 0f

        // If selection is in right half of screen, show marker on left, else on right
        val xOffset = if (x > midX) {
            -width.toFloat() - 40f
        } else {
            40f
        }

        return com.github.mikephil.charting.utils.MPPointF(xOffset, -height.toFloat() / 2f)
    }
}
