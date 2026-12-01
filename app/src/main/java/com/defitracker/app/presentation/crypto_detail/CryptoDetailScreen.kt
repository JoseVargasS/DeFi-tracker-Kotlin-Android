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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CryptoDetailScreen(
    onBack: () -> Unit,
    viewModel: CryptoDetailViewModel = hiltViewModel()
) {
    val state = viewModel.state.value
    val prefs = viewModel.prefs.value
    // giro bloqueado en vertical solo aqui: sin recreate no hay parpadeo al rotar
    val context = androidx.compose.ui.platform.LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val lifecycle = lifecycleOwner.lifecycle
        val syncUpdates = {
            viewModel.setChartUpdatesActive(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
        }
        val observer = LifecycleEventObserver { _, _ -> syncUpdates() }
        lifecycle.addObserver(observer)
        syncUpdates()
        onDispose {
            lifecycle.removeObserver(observer)
            viewModel.setChartUpdatesActive(false)
        }
    }
    DisposableEffect(Unit) {
        val activity = context as? Activity
        val prev = activity?.requestedOrientation
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        onDispose {
            if (activity != null && prev != null) activity.requestedOrientation = prev
        }
    }
    val showIndicators = remember { mutableStateOf(false) }
    val showMaList = remember { mutableStateOf(false) }
    val showPriceAlerts = remember { mutableStateOf(false) }
    val priceAlerts by viewModel.priceAlertsFlow().collectAsStateWithLifecycle(initialValue = emptyList())
    // velo liviano: mientras carga se atenua el chart viejo + barrita, sin desmontar nada.
    // El cooldown cubre el reencuadre (post) que llega 1-2 frames despues de la data
    var cooling by remember { mutableStateOf(false) }
    LaunchedEffect(state.isLoading) {
        if (!state.isLoading) {
            cooling = true
            kotlinx.coroutines.delay(150)
            cooling = false
        }
    }
    val chartDim = state.candles.isNotEmpty() && (state.isLoading || cooling)
    // revelado del primer encuadre: el chart nace invisible y aparece ya posicionado.
    // El watchdog evita invisible eterno si la señal no llegara
    var revealed by remember { mutableStateOf(false) }
    LaunchedEffect(state.candles.isNotEmpty()) {
        if (state.candles.isNotEmpty()) {
            kotlinx.coroutines.delay(1500)
            revealed = true
        } else {
            revealed = false
        }
    }
    val revealAlpha by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (revealed) 1f else 0f,
        animationSpec = tween(250)
    )
    // modo expandir, el chart manda y los TFs bajan
    val chartExpanded = remember { mutableStateOf(true) }
    val tradingPair = splitTradingPair(state.detail?.symbol ?: state.symbol)

    Scaffold(
        topBar = {
            // header delgado en 2 filas pa' darle aire al chart
            Column(
                modifier = Modifier
                    .background(Black)
                    .statusBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ArrowBack,
                            contentDescription = "Back",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Text(
                        text = tradingPair.displayName,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp,
                        fontFamily = Geist
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    // badge de fuente siempre visible
                    Box(
                        modifier = Modifier
                            .background(
                                color = if (state.source == "MEXC") AppGreen.copy(alpha = 0.2f)
                                else ChartColors.blue.copy(alpha = 0.2f),
                                shape = RoundedCornerShape(8.dp)
                            )
                            .padding(horizontal = 5.dp, vertical = 2.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = sourceLabel(state.source),
                            color = if (state.source == "MEXC") AppGreen else ChartColors.lightBlue,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    // campanita de alertas LONG/SHORT de este par
                    Box(contentAlignment = Alignment.Center) {
                        IconButton(
                            onClick = { showPriceAlerts.value = true },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Notifications,
                                contentDescription = "Alertas de precio",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        val activeCount = priceAlerts.count { it.enabled }
                        if (activeCount > 0) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .background(AppGreen, CircleShape)
                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    text = activeCount.toString(),
                                    color = Color.Black,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
                // precio + % + H/L/Vol en una sola linea delgada
                state.detail?.let { detail ->
                    val stickyExt = state.daySubDollar
                    val quoteAsset = tradingPair.quoteAsset.ifBlank { "USDT" }
                    val vol = detail.quoteVolume.toDoubleValue()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 12.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = formatPriceForChart(detail.price.toDoubleValue(), stickyExt),
                            color = if (detail.isPositive) AppGreen else AppRed,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = Geist
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "${if (detail.isPositive) "+" else ""}${detail.priceChangePercent}%",
                            color = if (detail.isPositive) AppGreen else AppRed,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = Geist
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = buildString {
                                append("H ${formatPriceForChart(detail.highPrice.toDoubleValue(), stickyExt)}")
                                append("  L ${formatPriceForChart(detail.lowPrice.toDoubleValue(), stickyExt)}")
                                if (vol > 0) append("  Vol ${formatCompactVol(vol)} $quoteAsset")
                            },
                            color = Color.Gray,
                            fontSize = 10.sp,
                            fontFamily = Geist,
                            maxLines = 1
                        )
                    }
                }
            }
        },
        containerColor = Black
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(Black)
        ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Stacked Charts Area (subs compactos, el protagonista es el chart)
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val areaHpx = with(LocalDensity.current) { maxHeight.toPx() }
                // X de la cruz en px de columna, la publica el onDraw del chart de precio (OKX)
                val crossX = remember { mutableFloatStateOf(-1f) }
            Column(
                modifier = Modifier.fillMaxSize()
                    // cruz continua sobre todo el stack, arriba de los charts sin comerse toques (OKX)
                    .drawWithContent {
                        drawContent()
                        val x = crossX.floatValue
                        if (x >= 0f && x <= size.width) {
                            drawLine(
                                color = Color.White.copy(alpha = 0.86f),
                                start = Offset(x, 0f),
                                end = Offset(x, size.height),
                                strokeWidth = 1.5f,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f), 0f)
                            )
                        }
                    }
            ) {
                // refs y altos viven aqui: sobreviven al cambio de rama en cada carga de TF
                // Shared chart references for sync
                val priceChartRef = remember { mutableStateOf<CombinedChart?>(null) }
                val stochChartRef = remember { mutableStateOf<LineChart?>(null) }
                val rsiChartRef = remember { mutableStateOf<LineChart?>(null) }
                val macdChartRef = remember { mutableStateOf<CombinedChart?>(null) }
                val takerChartRef = remember { mutableStateOf<BarLineChartBase<*>?>(null) }
                val subRefs = remember { SubChartRefs(stochChartRef, rsiChartRef, macdChartRef, takerChartRef) }
                // altos arrastrables, subs mas altos por defecto
                var priceW by remember { mutableFloatStateOf(4f) }
                var stochW by remember { mutableFloatStateOf(0.7f) }
                var rsiW by remember { mutableFloatStateOf(0.7f) }
                var macdW by remember { mutableFloatStateOf(0.7f) }
                var takerW by remember { mutableFloatStateOf(0.7f) }
                val takerPanelVisible = prefs.takerVisible || prefs.volDeltaVisible
                val anySub = prefs.stochVisible || prefs.rsiVisible || prefs.macdVisible || takerPanelVisible
                val subsTotalW = (if (prefs.stochVisible) stochW else 0f) +
                    (if (prefs.rsiVisible) rsiW else 0f) +
                    (if (prefs.macdVisible) macdW else 0f) +
                    (if (takerPanelVisible) takerW else 0f)
                when {
                    state.candles.isNotEmpty() -> {
                        // fade al montar: suaviza la entrada sin tapar el layout.
                        // En carga no se desmonta (cero churn de vistas): solo se atenua + barrita
                        AnimatedVisibility(
                            visible = true,
                            enter = fadeIn(animationSpec = tween(300)),
                            modifier = Modifier
                                .weight(1f)
                                .alpha((if (chartDim) 0.35f else 1f) * revealAlpha)
                        ) {
                        Column(modifier = Modifier.fillMaxSize()) {
                        if (state.isLoading) {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(3.dp),
                                color = AppGreen,
                                trackColor = CardBg
                            )
                        }
                        if (state.error.isNotBlank() && state.candles.isNotEmpty()) {
                            Text(
                                text = "Datos temporalmente desactualizados: ${state.error}",
                                color = AppGold,
                                fontSize = 11.sp,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp)
                            )
                        }
                        Box(modifier = Modifier.weight(priceW).heightIn(min = 240.dp)) {
                            PriceChart(
                                state = state,
                                prefs = prefs,
                                viewModel = viewModel,
                                chartExpanded = chartExpanded,
                                onOpenIndicators = { showIndicators.value = true },
                                priceChartRef = priceChartRef,
                                stochChartRef = stochChartRef,
                                rsiChartRef = rsiChartRef,
                                macdChartRef = macdChartRef,
                                takerChartRef = takerChartRef,
                                crossX = crossX,
                                onPositioned = { revealed = true }
                            )
                        }
                        if (anySub) {
                            // divisor precio/subs
                            ChartResizeDivider { dy ->
                                var d = dy / areaHpx.coerceAtLeast(1f) * (priceW + stochW + rsiW + macdW + takerW)
                                val np = priceW + d
                                if (np < 1f) d = 1f - priceW
                                if (np > 6f) d = 6f - priceW
                                if (prefs.stochVisible) {
                                    var ns = stochW - d
                                    if (ns < 0.35f) { d = stochW - 0.35f; ns = 0.35f }
                                    if (ns > 3f) { d = stochW - 3f; ns = 3f }
                                    priceW += d
                                    stochW = ns
                                } else if (prefs.rsiVisible) {
                                    var ns = rsiW - d
                                    if (ns < 0.35f) { d = rsiW - 0.35f; ns = 0.35f }
                                    if (ns > 3f) { d = rsiW - 3f; ns = 3f }
                                    priceW += d
                                    rsiW = ns
                                } else if (prefs.macdVisible) {
                                    var ns = macdW - d
                                    if (ns < 0.35f) { d = macdW - 0.35f; ns = 0.35f }
                                    if (ns > 3f) { d = macdW - 3f; ns = 3f }
                                    priceW += d
                                    macdW = ns
                                } else {
                                    var ns = takerW - d
                                    if (ns < 0.35f) { d = takerW - 0.35f; ns = 0.35f }
                                    if (ns > 3f) { d = takerW - 3f; ns = 3f }
                                    priceW += d
                                    takerW = ns
                                }
                            }
                        }
                        // subs en contenedor propio: precio siempre visible, subs con scroll invisible si no entran
                        if (anySub) {
                            Box(modifier = Modifier.weight(subsTotalW)) {
                                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                                    val subN = (if (prefs.stochVisible) 1 else 0) +
                                        (if (prefs.rsiVisible) 1 else 0) +
                                        (if (prefs.macdVisible) 1 else 0) +
                                        (if (takerPanelVisible) 1 else 0)
                                    val subDivN = (if (prefs.stochVisible && prefs.rsiVisible) 1 else 0) +
                                        (if (prefs.macdVisible && prefs.rsiVisible) 1 else 0) +
                                        (if (prefs.macdVisible && prefs.stochVisible && !prefs.rsiVisible) 1 else 0) +
                                        (if (takerPanelVisible && (prefs.stochVisible || prefs.rsiVisible || prefs.macdVisible)) 1 else 0)
                                    val tight = maxHeight < 72.dp * subN + 10.dp * subDivN
                                    val sh = { w: Float -> (maxHeight * (w / subsTotalW)).coerceAtLeast(72.dp) }
                                    fun androidx.compose.foundation.layout.ColumnScope.subMod(w: Float): Modifier =
                                        if (tight) Modifier.fillMaxWidth().height(sh(w)) else Modifier.weight(w)
                                    Column(
                                        modifier = Modifier.fillMaxSize()
                                            .then(if (tight) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                                    ) {
                        if (prefs.stochVisible) {
                            Box(modifier = subMod(stochW)) {
                                StochRSIChart(state, stochChartRef, priceChartRef, subRefs)
                            }
                        }
                        if (prefs.stochVisible && prefs.rsiVisible) {
                            // divisor stoch/rsi
                            ChartResizeDivider { dy ->
                                var d = dy / areaHpx.coerceAtLeast(1f) * (stochW + rsiW)
                                val ns = stochW + d
                                if (ns < 0.35f) d = 0.35f - stochW
                                if (ns > 3f) d = 3f - stochW
                                var nr = rsiW - d
                                if (nr < 0.35f) { d = rsiW - 0.35f; nr = 0.35f }
                                if (nr > 3f) { d = rsiW - 3f; nr = 3f }
                                stochW += d
                                rsiW = nr
                            }
                        }
                        if (prefs.rsiVisible) {
                            Box(modifier = subMod(rsiW)) {
                                RsiChart(state, rsiChartRef, priceChartRef, prefs, subRefs)
                            }
                        }
                        if (prefs.macdVisible && prefs.rsiVisible) {
                            // divisor rsi/macd
                            ChartResizeDivider { dy ->
                                var d = dy / areaHpx.coerceAtLeast(1f) * (rsiW + macdW)
                                val nr = rsiW + d
                                if (nr < 0.35f) d = 0.35f - rsiW
                                if (nr > 3f) d = 3f - rsiW
                                var nm = macdW - d
                                if (nm < 0.35f) { d = macdW - 0.35f; nm = 0.35f }
                                if (nm > 3f) { d = macdW - 3f; nm = 3f }
                                rsiW += d
                                macdW = nm
                            }
                        }
                        if (prefs.macdVisible && prefs.stochVisible && !prefs.rsiVisible) {
                            // divisor stoch/macd cuando el rsi va apagado
                            ChartResizeDivider { dy ->
                                var d = dy / areaHpx.coerceAtLeast(1f) * (stochW + macdW)
                                val ns = stochW + d
                                if (ns < 0.35f) d = 0.35f - stochW
                                if (ns > 3f) d = 3f - stochW
                                var nm = macdW - d
                                if (nm < 0.35f) { d = macdW - 0.35f; nm = 0.35f }
                                if (nm > 3f) { d = macdW - 3f; nm = 3f }
                                stochW += d
                                macdW = nm
                            }
                        }
                        if (prefs.macdVisible) {
                            Box(modifier = subMod(macdW)) {
                                MacdChart(state, macdChartRef, priceChartRef, subRefs)
                            }
                        }
                        if (takerPanelVisible && (prefs.stochVisible || prefs.rsiVisible || prefs.macdVisible)) {
                            // divisor ultimo-sub/taker
                            ChartResizeDivider { dy ->
                                var d = dy / areaHpx.coerceAtLeast(1f) * (stochW + rsiW + macdW + takerW)
                                if (prefs.macdVisible) {
                                    val nm = macdW + d
                                    if (nm < 0.35f) d = 0.35f - macdW
                                    if (nm > 3f) d = 3f - macdW
                                    var nt = takerW - d
                                    if (nt < 0.35f) { d = takerW - 0.35f; nt = 0.35f }
                                    if (nt > 3f) { d = takerW - 3f; nt = 3f }
                                    macdW += d
                                    takerW = nt
                                } else if (prefs.rsiVisible) {
                                    val nr = rsiW + d
                                    if (nr < 0.35f) d = 0.35f - rsiW
                                    if (nr > 3f) d = 3f - rsiW
                                    var nt = takerW - d
                                    if (nt < 0.35f) { d = takerW - 0.35f; nt = 0.35f }
                                    if (nt > 3f) { d = takerW - 3f; nt = 3f }
                                    rsiW += d
                                    takerW = nt
                                } else {
                                    val ns = stochW + d
                                    if (ns < 0.35f) d = 0.35f - stochW
                                    if (ns > 3f) d = 3f - stochW
                                    var nt = takerW - d
                                    if (nt < 0.35f) { d = takerW - 0.35f; nt = 0.35f }
                                    if (nt > 3f) { d = takerW - 3f; nt = 3f }
                                    stochW += d
                                    takerW = nt
                                }
                            }
                        }
                        if (prefs.takerVisible) {
                            Box(modifier = subMod(takerW)) {
                                TakerChart(state, takerChartRef, priceChartRef, subRefs)
                            }
                        } else if (prefs.volDeltaVisible) {
                            Box(modifier = subMod(takerW)) {
                                VolDeltaChart(state, takerChartRef, priceChartRef, subRefs)
                            }
                        }
                                    }
                                }
                            }
                        }
                        // TFs al fondo, stack pegado estilo OKX
                        } // inner Column
                        } // AnimatedVisibility
                    }
                    state.isLoading -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            com.defitracker.app.presentation.components.OctopusLoader(message = "Cargando…")
                        }
                    }
                    state.error.isNotBlank() && state.candles.isEmpty() -> {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(state.error, color = Color.Gray, fontSize = 13.sp)
                            Spacer(modifier = Modifier.height(10.dp))
                            Button(
                                onClick = { viewModel.refreshAll() },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AppGreen,
                                    contentColor = Color.Black
                                )
                            ) { Text("Reintentar", fontWeight = FontWeight.Bold) }
                        }
                    }
                    // sin velas y sin error = todavia cargando, nunca el mensaje en ingles
                    else -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            com.defitracker.app.presentation.components.OctopusLoader(message = "Cargando…")
                        }
                    }
                }
                // TFs al fondo, stack pegado estilo OKX (siempre visible, ni en carga se esconde)
                IntervalRow(
                    selected = state.selectedInterval,
                    onPick = { viewModel.loadChartData(it) }
                )
            }
            }

            if (showIndicators.value) {
                ModalBottomSheet(
                    onDismissRequest = { showIndicators.value = false },
                    containerColor = SheetBg
                ) {
                    IndicatorsSheet(
                        prefs = prefs,
                        onToggleBB = { viewModel.toggleBB() },
                        onToggleProfile = { viewModel.toggleProfile() },
                        onToggleVolume = { viewModel.toggleVolumeSub() },
                        onToggleStoch = { viewModel.toggleStochSub() },
                        onToggleRsi = { viewModel.toggleRsiSub() },
                        onToggleMacd = { viewModel.toggleMacdSub() },
                        onToggleTaker = { viewModel.toggleTakerSub() },
                        onToggleVolDelta = { viewModel.toggleVolDeltaSub() },
                        onToggleRsiDiv = { viewModel.toggleRsiDiv() },
                        onToggleRsiDivHidden = { viewModel.toggleRsiDivHidden() },
                        // medias en su propio bottom sheet encima del de indicadores
                        onOpenMAs = { showMaList.value = true },
                        onToggleSmcStructure = { viewModel.toggleSmcStructure() },
                        onToggleSmcOB = { viewModel.toggleSmcOrderBlocks() },
                        onToggleSmcFvg = { viewModel.toggleSmcFvg() },
                        onToggleSmcPremium = { viewModel.toggleSmcPremium() },
                        onToggleSmcEqhl = { viewModel.toggleSmcEqhl() },
                        onToggleSmcLiq = { viewModel.toggleSmcLiquidity() }
                    )
                }
            }

            // lista de MAs en su propio sheet encima del de indicadores
            if (showMaList.value) {
                ModalBottomSheet(
                    onDismissRequest = { showMaList.value = false },
                    containerColor = SheetBg
                ) {
                    MaListSheet(
                        mas = prefs.mas,
                        onToggle = { id -> viewModel.toggleMAById(id) },
                        onAdd = { viewModel.addMA() },
                        onDelete = { id -> viewModel.deleteMA(id) },
                        onType = { id, t -> viewModel.setMAType(id, t) },
                        onPeriod = { id, p -> viewModel.setMAPeriod(id, p) },
                        onTimeframe = { id, tf -> viewModel.setMATimeframe(id, tf) },
                        onColor = { id, hex -> viewModel.setMAColorById(id, hex) },
                        onWidth = { id, w -> viewModel.setMAWidthById(id, w) }
                    )
                }
            }

            // campanita: alertas LONG/SHORT de este par
            if (showPriceAlerts.value) {
                val priceSound by viewModel.priceSoundFlow().collectAsStateWithLifecycle(initialValue = "")
                ModalBottomSheet(
                    onDismissRequest = { showPriceAlerts.value = false },
                    containerColor = SheetBg
                ) {
                    PriceAlertSheet(
                        symbol = state.detail?.symbol ?: state.symbol,
                        currentPrice = (state.detail?.price).toDoubleValue(),
                        alerts = priceAlerts,
                        soundUri = priceSound,
                        onAdd = { dir, target, lo, hi -> viewModel.addPriceAlert(dir, target, lo, hi) },
                        onDelete = { viewModel.deletePriceAlert(it) },
                        onToggle = { id, on -> viewModel.togglePriceAlert(id, on) },
                        onSoundPicked = { viewModel.setPriceSound(it) }
                    )
                }
            }
        }
        }
    }
}

// TFs arriba en normal, debajo del chart en expandir
@Composable
fun IntervalRow(selected: String, onPick: (String) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        // orden ascendente estilo OKX, cortos a la izq (misma lista del monitor)
        Timeframes.KEYS.forEach { tf ->
            val isSelected = selected == tf
            Box(
                modifier = Modifier
                    .width(42.dp)
                    .height(28.dp)
                    .clickable { onPick(tf) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = tf,
                    color = if (isSelected) Color.White else Color.Gray,
                    fontSize = 12.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                )
                if (isSelected) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .width(20.dp)
                            .height(2.dp)
                            .background(Color.White)
                    )
                }
            }
        }
    }
}

internal data class TradingPairParts(
    val baseAsset: String,
    val quoteAsset: String
) {
    val displayName: String = if (quoteAsset.isBlank()) baseAsset else "$baseAsset/$quoteAsset"
}

internal fun sourceLabel(source: String): String = Brokers.label(source)

internal fun splitTradingPair(symbol: String): TradingPairParts {
    if (symbol.isBlank()) return TradingPairParts("", "")

    // futuros: MEXC usa BTC_USDT y BingX BTC-USDT
    val separator = when {
        "_" in symbol -> "_"
        "-" in symbol -> "-"
        else -> null
    }
    if (separator != null) {
        return TradingPairParts(
            baseAsset = symbol.substringBefore(separator),
            quoteAsset = symbol.substringAfter(separator)
        )
    }

    val quoteAsset = knownQuoteAssets.firstOrNull { symbol.endsWith(it) }.orEmpty()
    return if (quoteAsset.isNotBlank() && symbol.length > quoteAsset.length) {
        TradingPairParts(
            baseAsset = symbol.removeSuffix(quoteAsset),
            quoteAsset = quoteAsset
        )
    } else {
        TradingPairParts(symbol, "")
    }
}

private val knownQuoteAssets = listOf(
    "USDT",
    "FDUSD",
    "USDC",
    "TUSD",
    "BUSD",
    "BTC",
    "ETH",
    "BNB",
    "BRL",
    "EUR",
    "TRY",
    "DAI"
)

// duracion de cada vela para el countdown al cierre

internal fun fibStepMs(candles: List<CandleData>, interval: String): Long {
    if (candles.size >= 2) {
        val s = candles.last().time - candles[candles.size - 2].time
        if (s > 0L) return s
    }
    return candleDurationMs(interval)
}

internal fun fibIndexToTime(candles: List<CandleData>, idx: Int, interval: String): Long {
    if (candles.isEmpty()) return 0L
    if (idx < candles.size) return candles[idx.coerceIn(0, candles.size - 1)].time
    val step = fibStepMs(candles, interval)
    if (step <= 0L) return candles.last().time
    return candles.last().time + (idx - (candles.size - 1)) * step
}

// tiempos futuros mapean a indice virtual, el pasado usa timeToIndex
internal fun fibTimeToIndexVirtual(candles: List<CandleData>, time: Long, interval: String): Int {
    if (candles.isEmpty()) return 0
    if (time <= candles.last().time) return timeToIndex(candles, time)
    val step = fibStepMs(candles, interval)
    if (step <= 0L) return candles.size - 1
    val k = ((time - candles.last().time + step - 1) / step).toInt()
    return candles.size - 1 + k.coerceIn(1, FIB_VIRTUAL_EXTEND)
}

internal fun formatCandleCountdown(interval: String, candleTime: Long): String {
    val dur = candleDurationMs(interval)
    if (dur <= 0L) return "--:--"
    val now = System.currentTimeMillis()
    // al cerrar la vela se rola al siguiente borde, nunca se clava en 00:00
    val elapsed = now - candleTime
    val remainingMs = if (elapsed < 0L) {
        candleTime + dur - now
    } else {
        dur - (elapsed % dur)
    }
    val totalSec = (remainingMs.coerceAtLeast(0L)) / 1000L
    return when {
        totalSec >= 86_400L -> String.format(
            Locale.US,
            "%dd %02d:%02d:%02d",
            totalSec / 86_400L,
            (totalSec % 86_400L) / 3600L,
            (totalSec % 3600L) / 60L,
            totalSec % 60L
        )
        totalSec >= 3600L -> String.format(
            Locale.US,
            "%02d:%02d:%02d",
            totalSec / 3600L,
            (totalSec % 3600L) / 60L,
            totalSec % 60L
        )
        else -> String.format(Locale.US, "%02d:%02d", totalSec / 60L, totalSec % 60L)
    }
}

internal fun String.isCalendarInterval(): Boolean {
    return trim() in Timeframes.CALENDAR_KEYS
}

internal fun List<CandleData>.spansMultipleYears(): Boolean {
    val first = firstOrNull()?.time ?: return false
    val last = lastOrNull()?.time ?: return false
    return last - first >= 365L * 24L * 60L * 60L * 1000L
}

internal fun CryptoDetailState.viewportKey(): String {
    // la ventana de velas SI manda: si entra una vela nueva (o historia al panear)
    // el dataset dibujado tiene que reconstruirse, si no el chart se queda congelado
    // mientras las velas de estado siguen avanzando. Cambia ~1 vez por cierre de vela.
    val first = candles.firstOrNull()?.time ?: 0L
    val last = candles.lastOrNull()?.time ?: 0L
    return "$symbol-$selectedInterval-${candles.size}-$first-$last"
}

internal fun List<Pair<Long, Double>>.getValueAtCandleIndex(index: Int): Double? {
    val direct = getOrNull(index)
    if (direct != null && direct.first.toInt() == index) return direct.second
    return firstOrNull { it.first.toInt() == index }?.second
}




// ─── STOCHRSI CHART ──────────────────────────────────────────────────────────
// nota: refs compartidas para que cada sub pueda panear al precio y resincronizar a sus hermanos




// 4 decimales como en tradingview, 2 si la escala es grande

// tick en vivo actualiza el ultimo punto del MACD sin reconstruir

// ─── TAKER C/V ───────────────────────────────────────────────────────────────

// miles/millones compactos como en OKX (504.204K)

// ─── INITIAL ZOOM / SCROLL ───────────────────────────────────────────────────

// cola identica de los 4 updates de subs: eje, zoom inicial, clavado al precio y cruz OKX



// panes con el mismo rect X para que la cruz del overlay calce en todos (OKX)


// estandar subs: LineChart acepta highlightValue(x, 0); CombinedChart necesita
// setDataIndex (el constructor Highlight(x, 0, 0) deja dataIndex -1 y CombinedData revienta)


// ─── COMMON CHART SETUP ──────────────────────────────────────────────────────

// el XAxis de MPChart dibuja 1 linea; este parte fecha|hora en 2



// subs compactos estilo OKX: numeros chicos y poco aire vertical

// ─── DATASET HELPERS ─────────────────────────────────────────────────────────


// una MA = un LineDataSet con su color/grosor, etiqueta MA|<id> para el tick en vivo

// etiqueta corta de leyenda con tipo/TF

// tick en vivo actualiza el ultimo punto de cada MA sin reconstruir

// ─── IN-PLACE UPDATE HELPERS ─────────────────────────────────────────────────


// tick en vivo actualiza el ultimo punto del RSI sin reconstruir

// ─── INITIAL ZOOM / SCROLL ───────────────────────────────────────────────────


// ─── INDICATORS SHEET ─────────────────────────────────────────────────────────

// lista de MAs en su propio bottom sheet (se abre desde Indicadores)



// picker simple: presets + cuadrado saturacion/valor + barra de tonos, sin librerias



// ─── PULSO: SHEET DE ANALISIS DEL MOMENTO ───────────────────────────────────


// ─── DIBUJO: SHEET + BARRA FIBO ─────────────────────────────────────────────





// ─── POSICION: BARRA FLOTANTE (pincel, tuerca, tacho) ────────────────────────







// Extracted chart and sheet components remain in their focused files.
