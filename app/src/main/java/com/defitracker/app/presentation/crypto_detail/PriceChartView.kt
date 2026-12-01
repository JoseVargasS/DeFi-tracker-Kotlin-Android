package com.defitracker.app.presentation.crypto_detail

import com.defitracker.app.presentation.crypto_detail.chart.*
import com.defitracker.app.presentation.crypto_detail.sheets.*

import android.annotation.SuppressLint
import android.app.Activity
import android.content.pm.ActivityInfo
import android.graphics.Canvas
import android.graphics.Color as GraphicsColor
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.widget.TextView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.ChangeHistory
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.HorizontalRule
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FormatColorFill
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import com.defitracker.app.presentation.components.PillGrid
import com.defitracker.app.presentation.components.PillOption
import com.defitracker.app.presentation.components.SheetSectionTitle
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.toColorInt
import androidx.hilt.navigation.compose.hiltViewModel
import com.defitracker.app.R
import com.defitracker.app.core.Brokers
import com.defitracker.app.core.Timeframes
import com.defitracker.app.ui.theme.AppGold
import com.defitracker.app.ui.theme.AppGreen
import com.defitracker.app.ui.theme.AppRed
import com.defitracker.app.ui.theme.Black
import com.defitracker.app.ui.theme.CardBg
import com.defitracker.app.ui.theme.ChartColors
import com.defitracker.app.ui.theme.Geist
import com.defitracker.app.ui.theme.InputBg
import com.defitracker.app.ui.theme.LineDiv
import com.defitracker.app.ui.theme.SheetBg
import com.defitracker.app.tradedesk.domain.TradeSymbols
import com.github.mikephil.charting.charts.BarChart
import com.github.mikephil.charting.charts.BarLineChartBase
import com.github.mikephil.charting.charts.CombinedChart
import com.github.mikephil.charting.charts.LineChart
import com.github.mikephil.charting.components.LimitLine
import com.github.mikephil.charting.components.XAxis
import com.github.mikephil.charting.components.YAxis
import com.github.mikephil.charting.data.*
import com.github.mikephil.charting.formatter.ValueFormatter
import com.github.mikephil.charting.highlight.Highlight

import com.github.mikephil.charting.listener.ChartTouchListener
import com.github.mikephil.charting.listener.OnChartGestureListener
import com.github.mikephil.charting.renderer.XAxisRenderer
import com.github.mikephil.charting.utils.MPPointF
import com.github.mikephil.charting.utils.Transformer
import com.github.mikephil.charting.utils.Utils
import com.github.mikephil.charting.utils.ViewPortHandler
import com.github.mikephil.charting.components.MarkerView
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// ─── PRICE CHART ────────────────────────────────────────────────────────────
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
@Suppress("UNUSED_PARAMETER")
fun PriceChart(
    state: CryptoDetailState,
    prefs: IndicatorPrefs,
    viewModel: CryptoDetailViewModel,
    chartExpanded: MutableState<Boolean>,
    onOpenIndicators: () -> Unit,
    priceChartRef: MutableState<CombinedChart?>,
    stochChartRef: MutableState<LineChart?>,
    rsiChartRef: MutableState<LineChart?>,
    macdChartRef: MutableState<CombinedChart?> = mutableStateOf(null),
    takerChartRef: MutableState<BarLineChartBase<*>?> = mutableStateOf(null),
    crossX: MutableFloatState = mutableFloatStateOf(-1f),
    onPositioned: () -> Unit = {}
) {
    val tradeViewModel: com.defitracker.app.tradedesk.ui.TradeViewModel = hiltViewModel()
    val tradeOwner = remember(tradeViewModel) { Any() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val showQuickOrder = remember { mutableStateOf(false) }
    val canonicalSymbol = remember(state.symbol) { TradeSymbols.canonical(state.symbol) }
    val brokerPositionsFlow = remember(tradeViewModel, canonicalSymbol) {
        tradeViewModel.state.positions
            .map { list -> list.filter { TradeSymbols.canonical(it.symbol) == canonicalSymbol } }
            .distinctUntilChanged()
    }
    val brokerPositions by brokerPositionsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val pendingBrokerLevel = remember { mutableStateOf<PendingBrokerLevel?>(null) }
    val pendingBrokerLevelReady = remember { mutableStateOf(false) }
    DisposableEffect(tradeViewModel, tradeOwner, lifecycleOwner) {
        val lifecycle = lifecycleOwner.lifecycle
        var acquired = false
        fun syncOwner() {
            val shouldAcquire = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            if (shouldAcquire == acquired) return
            acquired = shouldAcquire
            if (shouldAcquire) {
                tradeViewModel.acquire(tradeOwner, com.defitracker.app.tradedesk.session.TradeSessionMode.CHART)
            } else {
                tradeViewModel.release(tradeOwner)
            }
        }
        val observer = LifecycleEventObserver { _, _ -> syncOwner() }
        lifecycle.addObserver(observer)
        syncOwner()
        onDispose {
            lifecycle.removeObserver(observer)
            if (acquired) tradeViewModel.release(tradeOwner)
        }
    }
    LaunchedEffect(pendingBrokerLevel.value, pendingBrokerLevelReady.value) {
        if (pendingBrokerLevelReady.value && pendingBrokerLevel.value != null) {
            kotlinx.coroutines.delay(8_000L)
            pendingBrokerLevel.value = null
            pendingBrokerLevelReady.value = false
            (priceChartRef.value as? PriceCombinedChart)?.apply { brokerPreview = null; invalidate() }
        }
    }
    val stateRef = remember { mutableStateOf(state) }
    // onDraw del chart es closure de fabrica, lee prefs via ref o queda stale
    val prefsRef = remember { mutableStateOf(prefs) }
    val lastRenderedDataKey = remember { mutableStateOf<String?>(null) }
    // cambio de ajustes reconstruye datos sin resetear el zoom
    val lastPrefsKey = remember { mutableStateOf<String?>(null) }
    // pa' saber si es primera carga o cambio de TF (lo unico que recentra)
    val lastCandleCount = remember { mutableStateOf(0) }
    val lastCandleInterval = remember { mutableStateOf("") }
    // primera vela dibujada: distingue "llego historia vieja" de "crecio la cola"
    val lastFirstCandleTime = remember { mutableStateOf(0L) }
    // tanda de historia vieja ya aplicada al viewport
    val lastPrependSeq = remember { mutableStateOf(0) }
    val drawingTool = remember { mutableStateOf(DrawingTool.NONE) }
    val showDrawingSheet = remember { mutableStateOf(false) }
    val showFibLevels = remember { mutableStateOf(false) }
    val showDeleteAllDrawings = remember { mutableStateOf(false) }
    // pulso: analisis del momento en bottom sheet
    val showAnalysis = remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (viewModel.openAnalysisInitially) {
            viewModel.setAnalysisOpen(true)
            showAnalysis.value = true
        }
    }
    val rangeSelection = remember { mutableStateOf<MeasureZone?>(null) }
    val fibPendingStart = remember { mutableStateOf<FibAnchor?>(null) }
    val drawPendingStart = remember { mutableStateOf<FibAnchor?>(null) }
    // varios fibos, cada uno con su estilo; el seleccionado muestra su barrita
    val fibOverlays = viewModel.fibOverlays.value
    val selectedFibId = viewModel.selectedFibId.value
    val overlaysRef = remember { mutableStateOf<List<FibOverlay>>(emptyList()) }
    val selectedFibRef = remember { mutableStateOf<String?>(null) }
    // dibujos OKX por simbolo, mismo esquema que los fibos
    val drawOverlays = viewModel.drawOverlays.value
    val selectedDrawId = viewModel.selectedDrawId.value
    val drawsRef = remember { mutableStateOf<List<DrawOverlay>>(emptyList()) }
    val selectedDrawRef = remember { mutableStateOf<String?>(null) }
    // posiciones LONG/SHORT por simbolo, mismo esquema
    val positionOverlays = viewModel.positionOverlays.value
    val selectedPositionId = viewModel.selectedPositionId.value
    val positionsRef = remember { mutableStateOf<List<PositionOverlay>>(emptyList()) }
    val selectedPositionRef = remember { mutableStateOf<String?>(null) }
    val showPositionConfig = remember { mutableStateOf(false) }
    val drawKindRef = remember { mutableStateOf<DrawKind?>(null) }
    val pendingDrawStartRef = remember { mutableStateOf<FibAnchor?>(null) }
    val magnetRef = remember { mutableStateOf(false) }
    val toolRef = remember { mutableStateOf(DrawingTool.NONE) }
    val pendingStartRef = remember { mutableStateOf<FibAnchor?>(null) }
    val currentViewportKey = state.viewportKey()

    // la medicion vive por indice de vela: solo se invalida si cambia la ventana, el
    // par o el TF. Una vela nueva al final NO la borra (asi sobrevive al cierre de vela)
    val measureContext = measureContextKey(state.symbol, state.selectedInterval, state.candles)
    LaunchedEffect(measureContext) {
        rangeSelection.value = null
    }
    LaunchedEffect(currentViewportKey) {
        // los fibos NO se borran, viven por tiempo y se remapean solos
        fibPendingStart.value = null
        pendingStartRef.value = null
        drawPendingStart.value = null
        pendingDrawStartRef.value = null
    }
    LaunchedEffect(fibOverlays) { overlaysRef.value = fibOverlays }
    LaunchedEffect(selectedFibId) { selectedFibRef.value = selectedFibId }
    LaunchedEffect(drawOverlays) { drawsRef.value = drawOverlays }
    LaunchedEffect(selectedDrawId) { selectedDrawRef.value = selectedDrawId }
    LaunchedEffect(positionOverlays) { positionsRef.value = positionOverlays }
    LaunchedEffect(selectedPositionId) { selectedPositionRef.value = selectedPositionId }
    LaunchedEffect(drawingTool.value) { toolRef.value = drawingTool.value }
    LaunchedEffect(fibPendingStart.value) { pendingStartRef.value = fibPendingStart.value }
    LaunchedEffect(drawPendingStart.value) { pendingDrawStartRef.value = drawPendingStart.value }

    // retickea el countdown del precio actual cada segundo
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(1000L)
            (priceChartRef.value as? PriceCombinedChart)?.invalidateCountdownIfChanged()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context ->
            PriceCombinedChart(
                context = context,
                initialState = state,
                initialPrefs = prefs,
                crossX = crossX,
                stochChartRef = stochChartRef,
                rsiChartRef = rsiChartRef,
                macdChartRef = macdChartRef,
                takerChartRef = takerChartRef
            ).apply {
                setupCommonChartParams()
                // eje X en 2 lineas (fecha|hora) + aire abajo
                setXAxisRenderer(TwoLineXAxisRenderer(viewPortHandler, xAxis, getTransformer(YAxis.AxisDependency.LEFT)))
                extraBottomOffset = 18f
                marker = OKXChartMarker(context) { stateRef.value }
                // etiquetas del canvas con Geist semibold, numeros mas definidos
                chartTypeface(context)?.let { tf ->
                    labelPaint.typeface = tf
                    selectionTextPaint.typeface = tf
                    tagTextPaint.typeface = tf
                    lastPriceTextPaint.typeface = tf
                    fibLabelPaint.typeface = tf
                    smcBullLabelPaint.typeface = tf
                    smcBearLabelPaint.typeface = tf
                    smcEqLabelPaint.typeface = tf
                    smcFvgTagPaint.typeface = tf
                    smcConfluenceTagPaint.typeface = tf
                    smcBslLabelPaint.typeface = tf
                    smcSslLabelPaint.typeface = tf
                    smcSweepLabelPaint.typeface = tf
                    maTagTextPaint.typeface = tf
                }

                // eje a la derecha SOBRE el grafico, las velas pasan por detras
                // labels nativos off, se dibujan fijos a pantalla (drawPinnedYLabels)
                axisRight.apply {
                    isEnabled = true
                    setDrawLabels(false)
                    setDrawGridLines(false)
                    setDrawAxisLine(false)
                    setPosition(YAxis.YAxisLabelPosition.INSIDE_CHART)
                    setLabelCount(6, false)
                    textColor = ChartColors.TEXT_SECONDARY_HEX.toColorInt()
                    valueFormatter = object : ValueFormatter() {
                        override fun getFormattedValue(value: Float): String {
                            return formatAxisPrice(
                                value.toDouble(),
                                stateRef.value.candles.lastOrNull()?.close ?: 0.0,
                                stateRef.value.daySubDollar
                            )
                        }
                    }
                }

                axisLeft.apply {
                    setDrawLabels(false)
                    setDrawGridLines(true)
                    gridColor = ChartColors.CARD_HEX.toColorInt()
                    setDrawAxisLine(false)
                    setLabelCount(6, false)
                    valueFormatter = object : ValueFormatter() {
                        override fun getFormattedValue(value: Float): String {
                            return formatPriceForChart(value.toDouble(), stateRef.value.daySubDollar)
                        }
                    }
                }

                setOnChartValueSelectedListener(object : com.github.mikephil.charting.listener.OnChartValueSelectedListener {
                    override fun onValueSelected(e: Entry?, h: Highlight?) {
                        syncHighlights(this@apply, stochChartRef.value, rsiChartRef.value, macdChartRef.value, takerChartRef.value)
                    }
                    override fun onNothingSelected() {
                        syncHighlights(this@apply, stochChartRef.value, rsiChartRef.value, macdChartRef.value, takerChartRef.value)
                    }
                })

                // retroceder al borde izquierdo pide la pagina de historia anterior.
                // El disparo vive en el onDraw del chart (ChartGestureController no
                // llama a super, asi que los callbacks de gesto de MPAndroidChart no
                // se disparan nunca).
                onNeedOlder = { viewModel.loadOlderHistory() }

                priceChartRef.value = this
                onQuickOrderTap = { showQuickOrder.value = true }
                onBrokerLevelCommit = { position, kind, price ->
                    pendingBrokerLevel.value = PendingBrokerLevel(position, kind, price)
                    pendingBrokerLevelReady.value = true
                    brokerPreview = PendingBrokerLevel(position, kind, price)
                }
                // al completar el trazo se sale del modo colocacion solo
                onFibLive = { id, next ->
                    viewModel.setFibLive(id, next)
                    overlaysRef.value = overlaysRef.value.map { if (it.id == id) next else it }
                }
                onFibCommit = { id ->
                    viewModel.commitFib(id)
                }
                onFibSelect = { id ->
                    viewModel.selectFib(id)
                    selectedFibRef.value = id
                }
                onDrawLive = { id, next ->
                    viewModel.setDrawLive(id, next)
                    drawsRef.value = drawsRef.value.map { if (it.id == id) next else it }
                }
                onDrawCommit = { id ->
                    viewModel.commitDraw(id)
                }
                onDrawSelect = { id ->
                    viewModel.selectDraw(id)
                    selectedDrawRef.value = id
                }
                onPositionLive = { id, next ->
                    viewModel.setPositionLive(id, next)
                    positionsRef.value = positionsRef.value.map { if (it.id == id) next else it }
                }
                onPositionCommit = { id ->
                    viewModel.commitPosition(id)
                }
                onPositionSelect = { id ->
                    viewModel.selectPosition(id)
                    selectedPositionRef.value = id
                }
                onPositionTap = { anchor, long ->
                    val candles = stateRef.value.candles
                    if (candles.isNotEmpty() && anchor.price > 0) {
                        val half = fibStepMs(candles, stateRef.value.selectedInterval) * 10
                        viewModel.addPosition(long, anchor.time, anchor.price, half)?.let { created ->
                            positionsRef.value = viewModel.positionOverlays.value
                            selectedPositionRef.value = created.id
                        }
                        drawingTool.value = DrawingTool.NONE
                    }
                    invalidate()
                }
                onDrawTap = { anchor ->
                    val kind = drawKindRef.value ?: DrawKind.SEGMENT
                    if (kind == DrawKind.PRICE_LINE) {
                        viewModel.addDraw(kind, anchor, anchor)?.let { created ->
                            drawsRef.value = viewModel.drawOverlays.value
                            selectedDrawRef.value = created.id
                        }
                        drawingTool.value = DrawingTool.NONE
                        toolRef.value = DrawingTool.NONE
                    } else {
                        val pending = pendingDrawStartRef.value
                        if (pending == null) {
                            drawPendingStart.value = anchor
                            pendingDrawStartRef.value = anchor
                        } else {
                            viewModel.addDraw(kind, FibAnchor(pending.time, pending.price), anchor)?.let { created ->
                                drawsRef.value = viewModel.drawOverlays.value
                                selectedDrawRef.value = created.id
                            }
                            drawPendingStart.value = null
                            pendingDrawStartRef.value = null
                            drawingTool.value = DrawingTool.NONE
                            toolRef.value = DrawingTool.NONE
                        }
                    }
                    invalidate()
                }
                onFibTap = { anchor ->
                    val pending = pendingStartRef.value
                    if (pending == null) {
                        fibPendingStart.value = anchor
                        pendingStartRef.value = anchor
                    } else {
                        viewModel.addFib(FibAnchor(pending.time, pending.price), anchor)?.let { created ->
                            overlaysRef.value = viewModel.fibOverlays.value
                            selectedFibRef.value = created.id
                        }
                        fibPendingStart.value = null
                        pendingStartRef.value = null
                        drawingTool.value = DrawingTool.NONE
                        toolRef.value = DrawingTool.NONE
                    }
                    invalidate()
                }
            }
        },
        update = { chart ->
            chart.onQuickOrderTap = { showQuickOrder.value = true }
            chart.brokerPositions = brokerPositions
            chart.brokerLivePrice = state.detail?.price?.toDoubleOrNull() ?: state.candles.lastOrNull()?.close ?: 0.0
            chart.onBrokerLevelCommit = { position, kind, price ->
                pendingBrokerLevel.value = PendingBrokerLevel(position, kind, price)
                pendingBrokerLevelReady.value = true
                chart.brokerPreview = PendingBrokerLevel(position, kind, price)
            }
            chart.onBrokerLevelDrag = { position, kind, price ->
                pendingBrokerLevel.value = PendingBrokerLevel(position, kind, price)
                chart.brokerPreview = PendingBrokerLevel(position, kind, price)
            }
            chart.updateState(
                state = state,
                prefs = prefs,
                fibOverlays = viewModel.fibOverlays.value,
                selectedFibId = viewModel.selectedFibId.value,
                drawOverlays = viewModel.drawOverlays.value,
                selectedDrawId = viewModel.selectedDrawId.value,
                positionOverlays = viewModel.positionOverlays.value,
                selectedPositionId = viewModel.selectedPositionId.value,
                drawingTool = drawingTool.value,
                rangeSelection = rangeSelection.value,
                fibPendingStart = fibPendingStart.value,
                drawPendingStart = drawPendingStart.value,
                drawKind = drawKindRef.value,
                magnetOn = magnetRef.value
            )
            // el medidor nace en el chart: la pantalla se queda con la copia buena
            chart.onRangeSelection = { rangeSelection.value = it }
            stateRef.value = state
            prefsRef.value = prefs
            overlaysRef.value = viewModel.fibOverlays.value
            selectedFibRef.value = viewModel.selectedFibId.value
            drawsRef.value = viewModel.drawOverlays.value
            selectedDrawRef.value = viewModel.selectedDrawId.value
            positionsRef.value = viewModel.positionOverlays.value
            selectedPositionRef.value = viewModel.selectedPositionId.value
            chart.onPositionLive = { id, next ->
                viewModel.setPositionLive(id, next)
                positionsRef.value = positionsRef.value.map { if (it.id == id) next else it }
            }
            chart.onPositionCommit = { id ->
                viewModel.commitPosition(id)
            }
            chart.onPositionSelect = { id ->
                viewModel.selectPosition(id)
                selectedPositionRef.value = id
            }
            chart.onPositionTap = { anchor, long ->
                val candles = state.candles
                if (candles.isNotEmpty() && anchor.price > 0) {
                    val half = fibStepMs(candles, state.selectedInterval) * 10
                    viewModel.addPosition(long, anchor.time, anchor.price, half)?.let { created ->
                        positionsRef.value = viewModel.positionOverlays.value
                        selectedPositionRef.value = created.id
                    }
                    drawingTool.value = DrawingTool.NONE
                }
                chart.invalidate()
            }
            chart.onFibLive = { id, next ->
                viewModel.setFibLive(id, next)
                overlaysRef.value = overlaysRef.value.map { if (it.id == id) next else it }
            }
            chart.onFibCommit = { id ->
                viewModel.commitFib(id)
            }
            chart.onFibSelect = { id ->
                viewModel.selectFib(id)
                selectedFibRef.value = id
            }
            chart.onDrawLive = { id, next ->
                viewModel.setDrawLive(id, next)
                drawsRef.value = drawsRef.value.map { if (it.id == id) next else it }
            }
            chart.onDrawCommit = { id ->
                viewModel.commitDraw(id)
            }
            chart.onDrawSelect = { id ->
                viewModel.selectDraw(id)
                selectedDrawRef.value = id
            }
            chart.onDrawTap = { anchor ->
                val kind = drawKindRef.value ?: DrawKind.SEGMENT
                if (kind == DrawKind.PRICE_LINE) {
                    viewModel.addDraw(kind, anchor, anchor)?.let { created ->
                        drawsRef.value = viewModel.drawOverlays.value
                        selectedDrawRef.value = created.id
                    }
                    drawingTool.value = DrawingTool.NONE
                    toolRef.value = DrawingTool.NONE
                } else {
                    val pending = pendingDrawStartRef.value
                    if (pending == null) {
                        drawPendingStart.value = anchor
                        pendingDrawStartRef.value = anchor
                    } else {
                        viewModel.addDraw(kind, FibAnchor(pending.time, pending.price), anchor)?.let { created ->
                            drawsRef.value = viewModel.drawOverlays.value
                            selectedDrawRef.value = created.id
                        }
                        drawPendingStart.value = null
                        pendingDrawStartRef.value = null
                        drawingTool.value = DrawingTool.NONE
                        toolRef.value = DrawingTool.NONE
                    }
                }
                chart.invalidate()
            }
            chart.onFibTap = { anchor ->
                val pending = pendingStartRef.value
                if (pending == null) {
                    fibPendingStart.value = anchor
                    pendingStartRef.value = anchor
                } else {
                    viewModel.addFib(FibAnchor(pending.time, pending.price), anchor)?.let { created ->
                        overlaysRef.value = viewModel.fibOverlays.value
                        selectedFibRef.value = created.id
                    }
                    fibPendingStart.value = null
                    pendingStartRef.value = null
                    drawingTool.value = DrawingTool.NONE
                    toolRef.value = DrawingTool.NONE
                }
                chart.invalidate()
            }
            val viewportKey = state.viewportKey()
            val isNewDataset = lastRenderedDataKey.value != viewportKey
            val prefsKey = prefs.prefsKey()
            // cambio de TF en curso: el estado todavia arrastra las velas del TF anterior
            // (isLoading ya cambio el interval). Repintarlas aca ensucia el zoom/marco,
            // asi que el chart se queda con lo que ya tenia hasta que lleguen las nuevas.
            val intervalChanged = state.selectedInterval != lastCandleInterval.value
            val tfSwitching = state.isLoading &&
                isNewDataset &&
                state.candles.isNotEmpty() &&
                intervalChanged
            // lo dibujado tiene que ser SIEMPRE las velas del estado y de este TF.
            // si el dataset quedo corto/largo (TF nuevo, cola que crecio, recarga) o el
            // interval no es el pintado, se reconstruye: parchear en sitio con indices
            // de otra lista es lo que metia velas viejas y mechones fuera de escala.
            val drawnCandles = chart.data?.candleData
                ?.takeIf { it.dataSetCount > 0 }
                ?.getDataSetByIndex(0)
                ?.entryCount ?: 0
            val datasetStale = drawnCandles != state.candles.size
            val rebuildData = !tfSwitching && (
                isNewDataset ||
                    lastPrefsKey.value != prefsKey ||
                    intervalChanged ||
                    datasetStale
                )

            chart.xAxis.applyTimeAxis(state)

            if (rebuildData) {
                val candleEntries = ArrayList<CandleEntry>(state.candles.size)
                state.candles.forEachIndexed { index, candle ->
                    candleEntries.add(
                        CandleEntry(
                            index.toFloat(),
                            candle.high.toFloat(),
                            candle.low.toFloat(),
                            candle.open.toFloat(),
                            candle.close.toFloat()
                        )
                    )
                }
                val combinedData = CombinedData()
                val showLines = !prefs.overlaysHidden
                if (showLines && prefs.bbVisible && state.bbUpper.isNotEmpty()) {
                    val upperEntries = ArrayList<Entry>(state.bbUpper.size)
                    state.bbUpper.forEachIndexed { index, value ->
                        val offsetIndex = index + (state.candles.size - state.bbUpper.size)
                        upperEntries.add(Entry(offsetIndex.toFloat(), value.second.toFloat()))
                    }
                    val middleEntries = ArrayList<Entry>(state.bbMiddle.size)
                    state.bbMiddle.forEachIndexed { index, value ->
                        val offsetIndex = index + (state.candles.size - state.bbMiddle.size)
                        middleEntries.add(Entry(offsetIndex.toFloat(), value.second.toFloat()))
                    }
                    val lowerEntries = ArrayList<Entry>(state.bbLower.size)
                    state.bbLower.forEachIndexed { index, value ->
                        val offsetIndex = index + (state.candles.size - state.bbLower.size)
                        lowerEntries.add(Entry(offsetIndex.toFloat(), value.second.toFloat()))
                    }
                    val bbColor = GraphicsColor.parseColor(ChartColors.ORANGE_HEX)
                    val middleColor = GraphicsColor.parseColor(ChartColors.PINK_HEX)
                    val areaEntries = ArrayList<CandleEntry>(state.bbUpper.size)
                    state.bbUpper.forEachIndexed { index, value ->
                        val offsetIndex = index + (state.candles.size - state.bbUpper.size)
                        val lower = state.bbLower.getOrNull(index)?.second ?: value.second
                        areaEntries.add(
                            CandleEntry(
                                offsetIndex.toFloat(),
                                value.second.toFloat(),
                                lower.toFloat(),
                                lower.toFloat(),
                                value.second.toFloat()
                            )
                        )
                    }
                    val areaDs = CandleDataSet(areaEntries, "BBArea").apply {
                        axisDependency = YAxis.AxisDependency.RIGHT
                        setDrawValues(false)
                        shadowWidth = 0f
                        barSpace = 0f
                        val fillColor = GraphicsColor.argb(15, 255, 152, 0)
                        decreasingColor = fillColor
                        increasingColor = fillColor
                        decreasingPaintStyle = Paint.Style.FILL
                        increasingPaintStyle = Paint.Style.FILL
                        isHighlightEnabled = false
                        setDrawHorizontalHighlightIndicator(false)
                        setDrawVerticalHighlightIndicator(false)
                    }
                    val candleDataSet = createCandleDataSet(candleEntries)
                    val candleData = CandleData(candleDataSet)
                    candleData.addDataSet(areaDs)
                    combinedData.setData(candleData)
                    val lineData = LineData()
                    lineData.addDataSet(createBBLineDataSet(upperEntries, "Upper", bbColor, axisDependency = YAxis.AxisDependency.RIGHT))
                    lineData.addDataSet(createBBLineDataSet(lowerEntries, "Lower", bbColor, axisDependency = YAxis.AxisDependency.RIGHT))
                    lineData.addDataSet(createBBLineDataSet(middleEntries, "Middle", middleColor, 1.2f, axisDependency = YAxis.AxisDependency.RIGHT))
                    if (showLines) prefs.mas.filter { it.visible }.forEach { ma ->
                        maLineDataSet(ma, state.maLines[ma.id] ?: emptyList())?.let {
                            lineData.addDataSet(it)
                        }
                    }
                    combinedData.setData(lineData)
                } else {
                    combinedData.setData(CandleData(createCandleDataSet(candleEntries)))
                    val maOnly = LineData()
                    if (showLines) prefs.mas.filter { it.visible }.forEach { ma ->
                        maLineDataSet(ma, state.maLines[ma.id] ?: emptyList())?.let {
                            maOnly.addDataSet(it)
                        }
                    }
                    if (maOnly.dataSetCount > 0) {
                        combinedData.setData(maOnly)
                    }
                }
                chart.data = combinedData
                // Rebuild CombinedChart renderer buffers after replacing the
                // CandleData/LineData objects from Compose.
                // tu zoom/posicion mandan; solo TF nuevo o primera carga recentran
                val keepZoom = lastCandleCount.value > 0 &&
                    state.selectedInterval == lastCandleInterval.value
                val delta = state.candles.size - lastCandleCount.value
                val savedMatrix = if (keepZoom) Matrix(chart.viewPortHandler.matrixTouch) else null
                val wasAtRight = keepZoom && delta > 0 &&
                    chart.highestVisibleX >= (lastCandleCount.value - 1f) - 1f
                val firstTime = state.candles.firstOrNull()?.time ?: 0L
                // historia vieja pegada a la izquierda: las velas que mirabas corrieron
                // de indice, asi que el viewport corre lo mismo y no salta al pasado
                val prepended = when {
                    !keepZoom -> 0
                    state.prependSeq != lastPrependSeq.value -> state.prependedCount
                    lastFirstCandleTime.value > 0L &&
                        firstTime > 0L && firstTime < lastFirstCandleTime.value ->
                        (state.candles.size - lastCandleCount.value).coerceAtLeast(0)
                    else -> 0
                }
                chart.notifyDataSetChanged()
                chart.invalidate()
                if (keepZoom && savedMatrix != null) {
                    // el zoom no es px/vela: la base es el ancho de contenido entre n-1 velas
                    val oldCount = lastCandleCount.value
                    fun shiftedMatrix(): Matrix {
                        val vals = FloatArray(9)
                        savedMatrix.getValues(vals)
                        val width = chart.viewPortHandler.contentWidth()
                        if (prepended > 0) {
                            prependMatrixValues(vals, prepended, oldCount, state.candles.size, width)
                        } else {
                            vals[Matrix.MTRANS_X] -=
                                delta * pixelsPerCandle(width, state.candles.size, vals[Matrix.MSCALE_X])
                        }
                        return Matrix().apply { setValues(vals) }
                    }
                    if (wasAtRight || prepended > 0) {
                        // siguiendo el vivo, o historia vieja a la izquierda: corre la matriz
                        chart.viewPortHandler.matrixTouch.set(shiftedMatrix())
                        if (prepended > 0) {
                            // alignViewportXWith recalcula los offsets despues de este bloque:
                            // se re-ancla con el ancho de contenido definitivo
                            chart.post {
                                chart.viewPortHandler.matrixTouch.set(shiftedMatrix())
                                chart.invalidate()
                                syncSubCharts(chart, stochChartRef.value, rsiChartRef.value, macdChartRef.value, takerChartRef.value)
                            }
                        }
                    } else {
                        chart.viewPortHandler.matrixTouch.set(savedMatrix)
                    }
                    chart.invalidate()
                    syncSubCharts(chart, stochChartRef.value, rsiChartRef.value, macdChartRef.value, takerChartRef.value)
                    syncHighlights(chart, stochChartRef.value, rsiChartRef.value, macdChartRef.value, takerChartRef.value)
                } else if (isNewDataset) {
                    // primera carga o TF nuevo: Y solo con velas, las MAs no mandan
                    chart.applySyncAndInitialZoom(state.candles, resetViewport = true, resetCustomY = false, fitYToCandles = true, onPositioned = {
                        syncSubCharts(chart, stochChartRef.value, rsiChartRef.value, macdChartRef.value, takerChartRef.value)
                        onPositioned()
                    })
                    syncHighlights(chart, stochChartRef.value, rsiChartRef.value, macdChartRef.value, takerChartRef.value)
                }
            } else if (!tfSwitching && state.candles.isNotEmpty()) {
                updateLastCandleInPlace(chart, state)
                updateLastMAInPlace(chart, state)
            }
            if (rebuildData) {
                lastRenderedDataKey.value = viewportKey
                lastPrefsKey.value = prefsKey
                lastCandleCount.value = state.candles.size
                lastCandleInterval.value = state.selectedInterval
                lastFirstCandleTime.value = state.candles.firstOrNull()?.time ?: 0L
                lastPrependSeq.value = state.prependSeq
            }
            // panes con el mismo rect X para que la cruz del overlay calce en todos (OKX)
            chart.alignViewportXWith(isNewDataset && !tfSwitching, stochChartRef.value, rsiChartRef.value, macdChartRef.value, takerChartRef.value)
        }
    )

        // una sola fila arriba (leyendas que envuelven + botones) sin pisar el eje
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .padding(top = 4.dp, start = 8.dp, end = 8.dp),
            verticalAlignment = Alignment.Top
        ) {
            // pill oscuro pa' que las MAs no se pierdan sobre las velas
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
                    .background(ChartColors.darkOverlay, RoundedCornerShape(8.dp))
                    .padding(horizontal = 6.dp, vertical = 3.dp)
            ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth()
            ) {
                if (!prefs.overlaysHidden) prefs.mas.filter { it.visible }.forEach { ma ->
                    val last = state.maLines[ma.id]?.lastOrNull()?.second
                    if (last != null) {
                        Text(
                            text = "${maLegendLabel(ma)} ${formatAxisPrice(last, state.candles.lastOrNull()?.close ?: last, state.daySubDollar)}  ",
                            color = Color(ma.colorHex.toColorInt()),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = Geist
                        )
                    }
                }
            }
            }
            // atajos Medir/Fibo estilo TV justo encima de la fila de botones
            Column(horizontalAlignment = Alignment.End) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val measureActive = drawingTool.value == DrawingTool.MEASURE
            Box(
                modifier = Modifier
                    .background(
                        color = if (measureActive) ChartColors.activeGreen else ChartColors.activeSurface,
                        shape = RoundedCornerShape(6.dp)
                    )
                    .clickable {
                        drawingTool.value = if (drawingTool.value == DrawingTool.MEASURE) DrawingTool.NONE else DrawingTool.MEASURE
                        rangeSelection.value = null
                        fibPendingStart.value = null
                        pendingStartRef.value = null
                        drawPendingStart.value = null
                        pendingDrawStartRef.value = null
                        priceChartRef.value?.apply {
                            highlightValue(null)
                            syncHighlights(this, stochChartRef.value, rsiChartRef.value, macdChartRef.value, takerChartRef.value)
                            invalidate()
                        }
                    }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_measure),
                    contentDescription = "Medir",
                    tint = if (measureActive) Color.Black else Color.White,
                    modifier = Modifier.size(14.dp)
                )
            }
            val fiboActive = drawingTool.value == DrawingTool.FIBO
            Box(
                modifier = Modifier
                    .background(
                        color = if (fiboActive) ChartColors.activeGreen else ChartColors.activeSurface,
                        shape = RoundedCornerShape(6.dp)
                    )
                    .clickable {
                        drawingTool.value = DrawingTool.FIBO
                        fibPendingStart.value = null
                        pendingStartRef.value = null
                        priceChartRef.value?.invalidate()
                    }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_fib),
                    contentDescription = "Fibonacci",
                    tint = if (fiboActive) Color.Black else Color.White,
                    modifier = Modifier.size(14.dp)
                )
            }
            val longActive = drawingTool.value == DrawingTool.LONG_POS
            Box(
                modifier = Modifier
                    .background(
                        color = if (longActive) ChartColors.activeGreen else ChartColors.activeSurface,
                        shape = RoundedCornerShape(6.dp)
                    )
                    .clickable {
                        drawingTool.value = if (drawingTool.value == DrawingTool.LONG_POS) DrawingTool.NONE else DrawingTool.LONG_POS
                        fibPendingStart.value = null
                        pendingStartRef.value = null
                        drawPendingStart.value = null
                        pendingDrawStartRef.value = null
                        priceChartRef.value?.invalidate()
                    }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_long_tv),
                    contentDescription = "Posición Long",
                    tint = if (longActive) Color.Black else Color.White,
                    modifier = Modifier.size(14.dp)
                )
            }
            val shortActive = drawingTool.value == DrawingTool.SHORT_POS
            Box(
                modifier = Modifier
                    .background(
                        color = if (shortActive) ChartColors.activeRed else ChartColors.activeSurface,
                        shape = RoundedCornerShape(6.dp)
                    )
                    .clickable {
                        drawingTool.value = if (drawingTool.value == DrawingTool.SHORT_POS) DrawingTool.NONE else DrawingTool.SHORT_POS
                        fibPendingStart.value = null
                        pendingStartRef.value = null
                        drawPendingStart.value = null
                        pendingDrawStartRef.value = null
                        priceChartRef.value?.invalidate()
                    }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_short_tv),
                    contentDescription = "Posición Short",
                    tint = if (shortActive) Color.Black else Color.White,
                    modifier = Modifier.size(14.dp)
                )
            }
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // ojo: oculta lineas/medias/dibujos sobre el precio, velas y volumen intactos
            Box(
                modifier = Modifier
                    .background(
                        color = if (prefs.overlaysHidden) ChartColors.activeGreen else ChartColors.activeSurface,
                        shape = RoundedCornerShape(6.dp)
                    )
                    .clickable { viewModel.toggleOverlaysHidden() }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (prefs.overlaysHidden) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                    contentDescription = "Ocultar dibujos",
                    tint = if (prefs.overlaysHidden) Color.Black else Color.White,
                    modifier = Modifier.size(14.dp)
                )
            }
            Box(
                modifier = Modifier
                    .background(
                        color = ChartColors.activeSurface,
                        shape = RoundedCornerShape(6.dp)
                    )
                    .clickable { onOpenIndicators() }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_indicators_tv),
                    contentDescription = "Indicadores",
                    tint = Color.White,
                    modifier = Modifier.size(14.dp)
                )
            }
            // un solo boton Dibujo (pincel), adentro se elige Medir o Fibo
            val dibujoActive = drawingTool.value != DrawingTool.NONE
            Box(
                modifier = Modifier
                    .background(
                        color = if (dibujoActive) ChartColors.activeGreen else ChartColors.activeSurface,
                        shape = RoundedCornerShape(6.dp)
                    )
                    .clickable { showDrawingSheet.value = true }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_draw_tv),
                    contentDescription = "Dibujo",
                    tint = if (dibujoActive) Color.Black else Color.White,
                    modifier = Modifier.size(14.dp)
                )
            }
            }
            }
        }

        // barra del fibo seleccionado, solo cuando tocas uno (al entrar no hay seleccion)
        val selectedFib = fibOverlays.firstOrNull { it.id == selectedFibId }
        if (selectedFib != null && !prefs.overlaysHidden) {
            OverlayEditBar(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 44.dp),
                selectionKey = selectedFib.id,
                colorHex = selectedFib.colorHex,
                width = selectedFib.width,
                hidden = selectedFib.hidden,
                locked = selectedFib.locked,
                showLevels = true,
                onColor = { viewModel.setFibColor(selectedFib.id, it) },
                onWidth = { viewModel.setFibWidth(selectedFib.id, it) },
                onLevels = { showFibLevels.value = true },
                onToggleHide = {
                    viewModel.toggleFibHidden(selectedFib.id)
                    priceChartRef.value?.invalidate()
                },
                onToggleLock = {
                    viewModel.toggleFibLocked(selectedFib.id)
                    priceChartRef.value?.invalidate()
                },
                onDelete = {
                    viewModel.deleteFib(selectedFib.id)
                    overlaysRef.value = viewModel.fibOverlays.value
                    selectedFibRef.value = viewModel.selectedFibId.value
                    fibPendingStart.value = null
                    pendingStartRef.value = null
                    priceChartRef.value?.invalidate()
                }
            )
        }

        // barra del dibujo seleccionado, sin niveles
        val selectedDraw = drawOverlays.firstOrNull { it.id == selectedDrawId }
        if (selectedDraw != null && !prefs.overlaysHidden) {
            OverlayEditBar(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 44.dp),
                selectionKey = selectedDraw.id,
                colorHex = selectedDraw.colorHex,
                width = selectedDraw.width,
                hidden = selectedDraw.hidden,
                locked = selectedDraw.locked,
                showLevels = false,
                onColor = {
                    viewModel.setDrawColor(selectedDraw.id, it)
                    priceChartRef.value?.invalidate()
                },
                onWidth = {
                    viewModel.setDrawWidth(selectedDraw.id, it)
                    priceChartRef.value?.invalidate()
                },
                onLevels = {},
                showFill = selectedDraw.kind.supportsFill(),
                fillOn = selectedDraw.fill,
                fillAlpha = selectedDraw.fillAlpha,
                onToggleFill = {
                    viewModel.setDrawFill(selectedDraw.id, !selectedDraw.fill)
                    priceChartRef.value?.invalidate()
                },
                onFillAlpha = {
                    viewModel.setDrawFillAlpha(selectedDraw.id, it)
                    priceChartRef.value?.invalidate()
                },
                showText = true,
                label = selectedDraw.label,
                labelColorHex = selectedDraw.labelColorHex,
                labelSize = selectedDraw.labelSize,
                labelH = selectedDraw.labelH,
                labelV = selectedDraw.labelV,
                onLabel = {
                    viewModel.setDrawLabel(selectedDraw.id, it)
                    priceChartRef.value?.invalidate()
                },
                onLabelColor = {
                    viewModel.setDrawLabelColor(selectedDraw.id, it)
                    priceChartRef.value?.invalidate()
                },
                onLabelSize = {
                    viewModel.setDrawLabelSize(selectedDraw.id, it)
                    priceChartRef.value?.invalidate()
                },
                onLabelAlign = { h, v ->
                    viewModel.setDrawLabelAlign(selectedDraw.id, h, v)
                    priceChartRef.value?.invalidate()
                },
                onToggleHide = {
                    viewModel.toggleDrawHidden(selectedDraw.id)
                    priceChartRef.value?.invalidate()
                },
                onToggleLock = {
                    viewModel.toggleDrawLocked(selectedDraw.id)
                    priceChartRef.value?.invalidate()
                },
                onDelete = {
                    viewModel.deleteDraw(selectedDraw.id)
                    drawsRef.value = viewModel.drawOverlays.value
                    selectedDrawRef.value = viewModel.selectedDrawId.value
                    drawPendingStart.value = null
                    pendingDrawStartRef.value = null
                    priceChartRef.value?.invalidate()
                }
            )
        }

        // barra de la posicion seleccionada: pincel (transparencias), tuerca, tacho
        val selectedPos = positionOverlays.firstOrNull { it.id == selectedPositionId }
        if (selectedPos != null && !prefs.overlaysHidden) {
            PositionBar(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 44.dp),
                selectionKey = selectedPos.id,
                profitAlpha = selectedPos.profitAlpha,
                lossAlpha = selectedPos.lossAlpha,
                onProfitAlpha = {
                    viewModel.setPositionProfitAlpha(selectedPos.id, it)
                    priceChartRef.value?.invalidate()
                },
                onLossAlpha = {
                    viewModel.setPositionLossAlpha(selectedPos.id, it)
                    priceChartRef.value?.invalidate()
                },
                onConfig = { showPositionConfig.value = true },
                onDelete = {
                    viewModel.deletePosition(selectedPos.id)
                    positionsRef.value = viewModel.positionOverlays.value
                    selectedPositionRef.value = viewModel.selectedPositionId.value
                    priceChartRef.value?.invalidate()
                }
            )
        }

        // tuerca de la posicion: entrada, SL, TP, leverage, cantidad
        if (showPositionConfig.value) {
            val cfgPos = positionOverlays.firstOrNull { it.id == selectedPositionId }
            if (cfgPos != null) {
                ModalBottomSheet(
                    onDismissRequest = { showPositionConfig.value = false },
                    containerColor = SheetBg
                ) {
                    PositionConfigSheet(
                        pos = cfgPos,
                        currentPrice = state.detail?.price?.toDoubleOrNull() ?: state.candles.lastOrNull()?.close ?: cfgPos.entry,
                        extended = state.daySubDollar,
                        onLeverage = {
                            viewModel.setPositionLeverage(cfgPos.id, it)
                            priceChartRef.value?.invalidate()
                        },
                        onApply = { entry, sl, tp, qty ->
                            viewModel.setPositionLevels(cfgPos.id, entry, sl, tp)
                            viewModel.setPositionQty(cfgPos.id, qty)
                            priceChartRef.value?.invalidate()
                            showPositionConfig.value = false
                        }
                    )
                }
            } else {
                showPositionConfig.value = false
            }
        }

        if (showDrawingSheet.value) {
            ModalBottomSheet(
                onDismissRequest = { showDrawingSheet.value = false },
                containerColor = SheetBg
            ) {
                DrawingToolsSheet(
                    active = drawingTool.value,
                    drawKind = drawKindRef.value,
                    magnetOn = magnetRef.value,
                    fibCount = fibOverlays.size + drawOverlays.size,
                    // ocultar/eliminar funcionan con seleccion o con todos
                    hasFib = fibOverlays.isNotEmpty() || drawOverlays.isNotEmpty(),
                    onPickDraw = { kind ->
                        drawingTool.value = DrawingTool.DRAW
                        drawKindRef.value = kind
                        drawPendingStart.value = null
                        pendingDrawStartRef.value = null
                        showDrawingSheet.value = false
                        priceChartRef.value?.invalidate()
                    },
                    onToggleMagnet = {
                        magnetRef.value = !magnetRef.value
                    },
                    onHideSelected = {
                        // con seleccion oculta esa, sin seleccion alterna todos
                        if (selectedDraw != null) viewModel.toggleDrawHidden(selectedDraw.id)
                        else if (selectedFib != null) viewModel.toggleFibHidden(selectedFib.id)
                        else {
                            if (drawOverlays.any { !it.hidden }) viewModel.toggleAllDrawsHidden()
                            else if (fibOverlays.any { !it.hidden }) viewModel.toggleAllFibsHidden()
                            else {
                                viewModel.toggleAllDrawsHidden()
                                viewModel.toggleAllFibsHidden()
                            }
                            drawsRef.value = viewModel.drawOverlays.value
                            overlaysRef.value = viewModel.fibOverlays.value
                        }
                        showDrawingSheet.value = false
                        priceChartRef.value?.invalidate()
                    },
                    onDeleteSelected = {
                        // con seleccion borra esa, sin seleccion pide borrar todos
                        if (selectedDraw != null) {
                            viewModel.deleteDraw(selectedDraw.id)
                            drawsRef.value = viewModel.drawOverlays.value
                            selectedDrawRef.value = viewModel.selectedDrawId.value
                            fibPendingStart.value = null
                            pendingStartRef.value = null
                            drawPendingStart.value = null
                            pendingDrawStartRef.value = null
                            showDrawingSheet.value = false
                            priceChartRef.value?.invalidate()
                        } else if (selectedFib != null) {
                            viewModel.deleteFib(selectedFib.id)
                            overlaysRef.value = viewModel.fibOverlays.value
                            selectedFibRef.value = viewModel.selectedFibId.value
                            fibPendingStart.value = null
                            pendingStartRef.value = null
                            drawPendingStart.value = null
                            pendingDrawStartRef.value = null
                            showDrawingSheet.value = false
                            priceChartRef.value?.invalidate()
                        } else {
                            showDeleteAllDrawings.value = true
                        }
                    }
                )
            }
        }

        // borrar todos los trazados con confirmacion
        if (showDeleteAllDrawings.value) {
            AlertDialog(
                onDismissRequest = { showDeleteAllDrawings.value = false },
                containerColor = SheetBg,
                titleContentColor = Color.White,
                textContentColor = Color.Gray,
                title = { Text("Eliminar trazados") },
                text = { Text("¿Borrar los ${fibOverlays.size + drawOverlays.size} trazados de este símbolo?") },
                confirmButton = {
                    TextButton(onClick = {
                        viewModel.deleteAllFibs()
                        viewModel.deleteAllDraws()
                        overlaysRef.value = emptyList()
                        drawsRef.value = emptyList()
                        selectedFibRef.value = null
                        selectedDrawRef.value = null
                        fibPendingStart.value = null
                        pendingStartRef.value = null
                        drawPendingStart.value = null
                        pendingDrawStartRef.value = null
                        showDeleteAllDrawings.value = false
                        showDrawingSheet.value = false
                        priceChartRef.value?.invalidate()
                    }) { Text("Eliminar", color = AppRed) }
                },
                dismissButton = {
                    TextButton(onClick = { showDeleteAllDrawings.value = false }) { Text("Cancelar", color = Color.White) }
                }
            )
        }

        if (showFibLevels.value && selectedFib != null) {
            ModalBottomSheet(
                onDismissRequest = { showFibLevels.value = false },
                containerColor = SheetBg
            ) {
                FibLevelsSheet(
                    fib = selectedFib,
                    onToggle = {
                        viewModel.toggleFibLevel(selectedFib.id, it)
                        priceChartRef.value?.invalidate()
                    },
                    onColor = { viewModel.setFibColor(selectedFib.id, it) },
                    onWidth = {
                        viewModel.setFibWidth(selectedFib.id, it)
                        priceChartRef.value?.invalidate()
                    }
                )
            }
        }

        // boton fantasma del pulso, esquina inferior derecha sin tapar precio ni volumen
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 8.dp, bottom = 28.dp)
                .background(ChartColors.overlayBlack, CircleShape)
                .border(1.dp, Color.Gray.copy(alpha = 0.5f), CircleShape)
                .clickable {
                    viewModel.setAnalysisOpen(true)
                    viewModel.refreshAnalysis(force = true)
                    showAnalysis.value = true
                }
                .padding(8.dp),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.Bolt,
                contentDescription = "Pulso del momento",
                tint = AppGreen,
                modifier = Modifier.size(20.dp)
            )
        }

        // sheet de analisis del momento
        if (pendingBrokerLevelReady.value) {
            pendingBrokerLevel.value?.let { pending ->
                BrokerPositionConfirmBar(
                    pending = pending,
                    onCancel = { pendingBrokerLevel.value = null; pendingBrokerLevelReady.value = false; (priceChartRef.value as? PriceCombinedChart)?.apply { brokerPreview = null; invalidate() } },
                    onConfirm = {
                        if (pending.kind == "BE") tradeViewModel.breakEven(pending.position)
                        else {
                            val tp = if (pending.kind == "TP") pending.price else pending.position.tp.takeIf { it > 0.0 }
                            val sl = if (pending.kind == "SL") pending.price else pending.position.sl.takeIf { it > 0.0 }
                            tradeViewModel.applyTpsl(pending.position, tp, sl)
                        }
                        pendingBrokerLevel.value = null
                        pendingBrokerLevelReady.value = false
                        (priceChartRef.value as? PriceCombinedChart)?.apply { brokerPreview = null; invalidate() }
                    },
                    modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 8.dp, vertical = 6.dp)
                )
            }
        }
        if (showQuickOrder.value) {
            com.defitracker.app.tradedesk.ui.QuickOrderSheet(
                symbol = state.symbol,
                price = state.detail?.price?.toDoubleOrNull() ?: state.candles.lastOrNull()?.close ?: 0.0,
                viewModel = tradeViewModel,
                onDismiss = { showQuickOrder.value = false }
            )
        }
        if (showAnalysis.value) {
            ModalBottomSheet(
                onDismissRequest = {
                    viewModel.setAnalysisOpen(false)
                    showAnalysis.value = false
                },
                containerColor = SheetBg
            ) {
                AnalysisSheet(
                    analysis = viewModel.analysis.value,
                    onRefresh = { viewModel.refreshAnalysis(force = true) }
                )
            }
        }
    }
}

// la fuente se lee de disco una sola vez por proceso, no en cada montaje de chart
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