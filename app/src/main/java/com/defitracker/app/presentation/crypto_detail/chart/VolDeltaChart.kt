package com.defitracker.app.presentation.crypto_detail.chart

import android.graphics.Canvas
import android.graphics.Color as GraphicsColor
import android.graphics.Paint
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.viewinterop.AndroidView
import com.defitracker.app.presentation.crypto_detail.CryptoDetailState
import com.defitracker.app.presentation.crypto_detail.getValueAtCandleIndex
import com.defitracker.app.presentation.crypto_detail.splitTradingPair
import com.defitracker.app.presentation.crypto_detail.viewportKey
import com.defitracker.app.ui.theme.ChartColors
import com.github.mikephil.charting.charts.BarLineChartBase
import com.github.mikephil.charting.charts.CombinedChart
import com.github.mikephil.charting.components.LimitLine
import com.github.mikephil.charting.components.YAxis
import com.github.mikephil.charting.data.BarData
import com.github.mikephil.charting.data.BarDataSet
import com.github.mikephil.charting.data.BarEntry
import com.github.mikephil.charting.data.CombinedData
import com.github.mikephil.charting.formatter.ValueFormatter
import java.util.Locale

@Composable
fun VolDeltaChart(
    state: CryptoDetailState,
    chartRef: MutableState<BarLineChartBase<*>?>,
    priceChartRef: MutableState<CombinedChart?> = mutableStateOf(null),
    peers: SubChartRefs? = null,
    resizing: Boolean = false
) {
    val stateRef = remember { mutableStateOf(state) }
    val lastRenderedDataKey = remember { mutableStateOf<String?>(null) }
    val lastDeltaDataKey = remember { mutableStateOf<String?>(null) }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context ->
            object : CombinedChart(context) {
                private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = GraphicsColor.parseColor(ChartColors.TEXT_SECONDARY_HEX)
                    textSize = context.resources.displayMetrics.density * 8f
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                }
                private val deltaPositivePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = GraphicsColor.parseColor(ChartColors.CHART_GREEN_HEX)
                    textSize = context.resources.displayMetrics.density * 8f
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                }
                private val deltaNegativePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = GraphicsColor.parseColor(ChartColors.APP_RED_HEX)
                    textSize = context.resources.displayMetrics.density * 8f
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                }
                private val panForwarder = SubPanForwarder()

                override fun onTouchEvent(event: android.view.MotionEvent?): Boolean =
                    panForwarder.onTouch(this, event, priceChartRef, peers)

                override fun onDraw(canvas: Canvas) {
                    super.onDraw(canvas)
                    if (viewPortHandler.contentRight() <= viewPortHandler.contentLeft() ||
                        viewPortHandler.contentBottom() <= viewPortHandler.contentTop()
                    ) return

                    val current = stateRef.value
                    var x = viewPortHandler.contentLeft() + resources.displayMetrics.density * 5f
                    val y = viewPortHandler.contentTop() + resources.displayMetrics.density * 11f
                    val base = splitTradingPair(current.symbol).baseAsset
                    canvas.drawText("Vol Delta  ", x, y, labelPaint)
                    x += labelPaint.measureText("Vol Delta  ")

                    val highlightIndex = highlighted?.firstOrNull()?.x?.toInt()
                    val delta = highlightIndex?.let { current.volDelta.getValueAtCandleIndex(it) }
                        ?: current.volDelta.lastOrNull()?.second
                    if (delta == null) {
                        canvas.drawText("Sin datos taker en este TF/par", x, y, labelPaint)
                        return
                    }

                    val deltaText = "Delta($base) ${formatVolDelta(delta)}  "
                    val deltaPaint = if (delta >= 0.0) deltaPositivePaint else deltaNegativePaint
                    canvas.drawText(deltaText, x, y, deltaPaint)
                }
            }.apply {
                setupCommonChartParams()
                setTouchEnabled(false)
                isDragEnabled = false
                setScaleEnabled(true)
                isScaleYEnabled = false
                setPinchZoom(false)
                drawOrder = arrayOf(CombinedChart.DrawOrder.BAR)
                axisLeft.apply {
                    setLabelCount(3, true)
                    setPosition(YAxis.YAxisLabelPosition.INSIDE_CHART)
                    valueFormatter = object : ValueFormatter() {
                        override fun getFormattedValue(value: Float): String = formatVolDelta(value.toDouble())
                    }
                    addLimitLine(LimitLine(0f).apply {
                        lineColor = GraphicsColor.parseColor(ChartColors.TEXT_SECONDARY_HEX)
                        lineWidth = 0.7f
                    })
                }
                applyCompactSubAxes()
                chartRef.value = this
            }
        },
        update = chartUpdate@{ chart ->
            // divisor en arrastre: solo cambia el alto, no los datos
            if (resizing) return@chartUpdate
            stateRef.value = state
            val viewportKey = state.viewportKey()
            val dataKey = "$viewportKey:${state.takerRevision}"
            val firstMount = lastRenderedDataKey.value == null
            val isNewDataset = lastRenderedDataKey.value != viewportKey

            if (lastDeltaDataKey.value != dataKey || chart.data == null) {
                val green = GraphicsColor.parseColor(ChartColors.CHART_GREEN_HEX)
                val red = GraphicsColor.parseColor(ChartColors.APP_RED_HEX)
                val entries = ArrayList<BarEntry>(state.candles.size)
                val colors = ArrayList<Int>(state.candles.size)
                // una entrada por cada vela (sin match = 0.0 invisible) para calzar 1:1
                // con velas/volumen en cualquier zoom; UN solo dataSet: con dos, MPAndroidChart
                // desplaza cada barra de su vela (groupWidth) y nunca calza
                buildVolDeltaBars(state.candles.size, state.volDelta).forEach { bar ->
                    entries.add(BarEntry(bar.x, bar.value))
                    colors.add(if (bar.positive) green else red)
                }
                val bars = BarData()
                bars.barWidth = 0.7f
                if (entries.isNotEmpty()) {
                    bars.addDataSet(BarDataSet(entries, "Delta").apply {
                        setColors(colors)
                        setDrawValues(false)
                        isHighlightEnabled = true
                    })
                }
                chart.data = CombinedData().apply { setData(bars) }
                lastDeltaDataKey.value = dataKey
            }

            chart.syncSubFrame(
                state,
                priceChartRef,
                lastRenderedDataKey,
                viewportKey,
                isNewDataset,
                firstMount = firstMount,
                storeKey = true
            )
        }
    )
}

private fun formatVolDelta(value: Double): String {
    val magnitude = kotlin.math.abs(value)
    val formatted = when {
        magnitude >= 1_000_000.0 -> String.format(Locale.US, "%.3fM", magnitude / 1_000_000.0)
        magnitude >= 1_000.0 -> String.format(Locale.US, "%.3fK", magnitude / 1_000.0)
        else -> String.format(Locale.US, "%.2f", magnitude)
    }
    return if (value < 0.0) "-$formatted" else formatted
}
