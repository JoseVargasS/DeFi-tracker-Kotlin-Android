package com.defitracker.app.tradedesk.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.TradeCalendar
import com.defitracker.app.tradedesk.domain.TradeDates
import com.defitracker.app.tradedesk.domain.TradeFormat
import com.defitracker.app.tradedesk.domain.TradePnl
import com.defitracker.app.tradedesk.domain.monthCurve
import com.defitracker.app.tradedesk.domain.model.OperationRow
import com.defitracker.app.ui.theme.AppGold
import com.defitracker.app.ui.theme.AppGreen
import com.defitracker.app.ui.theme.AppRed
import com.defitracker.app.ui.theme.CardBg
import com.defitracker.app.ui.theme.InputBg
import com.defitracker.app.ui.theme.LineDiv
import com.defitracker.app.ui.theme.TextGray
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

// Pestana Calendario: el mes en cuadricula, el detalle del dia elegido y las
// metricas del periodo. No pide nada a la red: usa el historial ya cargado.
// (V) qt/calendario.py
@Composable
fun CalendarTab(
    rows: List<OperationRow>,
    loading: Boolean,
    more: Boolean,
    onLoadMore: () -> Unit,
    onMessage: (TradeMessage) -> Unit
) {
    val today = remember { LocalDate.now() }
    var year by rememberSaveable { mutableStateOf(today.year) }
    var month by rememberSaveable { mutableStateOf(today.monthValue) }
    var selectedIso by rememberSaveable { mutableStateOf<String?>(null) }
    var broker by rememberSaveable { mutableStateOf("") }
    var symbol by rememberSaveable { mutableStateOf("") }
    var hidden by rememberSaveable { mutableStateOf(false) }

    val selected = selectedIso?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    val brokers = remember(rows) { TradeCalendar.brokers(rows) }
    val symbols = remember(rows, broker) {
        TradeCalendar.pairs(rows.filter { broker.isEmpty() || it.exchange == broker })
    }
    val filtered = remember(rows, broker, symbol) { TradeCalendar.filter(rows, broker, symbol) }
    val days = remember(filtered) { TradeCalendar.byDay(filtered) }
    val monthRows = remember(filtered, year, month) { TradeCalendar.inMonth(filtered, year, month) }
    val total = remember(days, year, month) { TradeCalendar.summary(days, year, month) }
    val metrics = remember(monthRows) { TradeCalendar.metrics(monthRows) }
    val weeks = remember(days, year, month) { TradeCalendar.weeks(days, year, month) }
    val cells = remember(year, month) { TradeCalendar.daysOfMonth(year, month) }
    // Puntos (dia del mes, acumulado) de la curva; oculto no se dibuja.
    val curva = remember(monthRows, year, month) {
        TradeCalendar.curve(monthRows, year, month).map { (fecha, valor) -> fecha.dayOfMonth to valor }
    }
    val diasDelMes = remember(year, month) { YearMonth.of(year, month).lengthOfMonth() }

    // Exportar CSV: ACTION_CREATE_DOCUMENT y se escribe en el Uri devuelto.
    val context = LocalContext.current
    var pendingCsv by remember { mutableStateOf<String?>(null) }
    val exporter = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        val csv = pendingCsv
        pendingCsv = null
        if (uri == null) return@rememberLauncherForActivityResult
        val result = runCatching {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(csv.orEmpty().toByteArray())
            } ?: error("sin acceso al archivo")
        }
        onMessage(
            if (result.isSuccess) {
                TradeMessage("CSV guardado en ${uri.lastPathSegment ?: uri}")
            } else {
                TradeMessage(
                    "No se pudo guardar el CSV: ${result.exceptionOrNull()?.message ?: "error"}",
                    true
                )
            }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // ---------------------------------------------------------------- barra
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { moveMonth(year, month, -1) { y, m -> year = y; month = m } }) {
                    Text("‹", color = Color.White, fontSize = 18.sp)
                }
                Text(
                    text = TradeCalendar.MESES[month - 1].replaceFirstChar { it.uppercase() },
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { moveMonth(year, month, 1) { y, m -> year = y; month = m } }) {
                    Text("›", color = Color.White, fontSize = 18.sp)
                }
                TextButton(onClick = {
                    year = today.year
                    month = today.monthValue
                }) { Text("Hoy", color = AppGold, fontSize = 12.sp) }
                Text("$year", color = TextGray, fontSize = 12.sp)
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TradeFilter(
                    label = "Broker",
                    options = brokers.map { brokerTitle(it) },
                    selected = if (broker.isEmpty()) "" else brokerTitle(broker)
                ) { picked ->
                    broker = brokers.firstOrNull { brokerTitle(it) == picked } ?: ""
                    symbol = ""
                }
                TradeFilter(label = "Par", options = symbols, selected = symbol) { symbol = it }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { hidden = !hidden }) {
                    Text(
                        if (hidden) "Mostrar montos" else "Ocultar montos",
                        color = AppGold,
                        fontSize = 12.sp
                    )
                }
                TextButton(onClick = {
                    pendingCsv = TradeCalendar.toCsv(filtered)
                    exporter.launch(String.format(Locale.US, "operaciones-%d-%02d.csv", year, month))
                }) { Text("Exportar CSV", color = AppGold, fontSize = 12.sp) }
                Spacer(modifier = Modifier.weight(1f))
                TextButton(onClick = onLoadMore, enabled = more && !loading) {
                    Text(
                        if (loading) "Cargando…" else if (more) "Ver más" else "Sin más",
                        color = if (more && !loading) AppGold else TextGray,
                        fontSize = 12.sp
                    )
                }
            }
        }

        // ------------------------------------------------------------- cuadricula
        item {
            Row {
                TradeCalendar.DIAS.forEach { nombre ->
                    Text(
                        text = nombre,
                        color = TextGray,
                        fontSize = 10.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
        items(cells.size / 7) { fila ->
            Row {
                cells.subList(fila * 7, fila * 7 + 7).forEach { fecha ->
                    val dentro = fecha.year == year && fecha.monthValue == month
                    DayCell(
                        modifier = Modifier.weight(1f),
                        date = fecha,
                        inMonth = dentro,
                        info = if (dentro) days[fecha] else null,
                        isToday = dentro && fecha == today,
                        isSelected = dentro && fecha == selected,
                        hidden = hidden,
                        onClick = { selectedIso = fecha.toString() }
                    )
                }
            }
        }

        // --------------------------------------------------------------- detalle
        if (selected != null) {
            val info = days[selected]
            item {
                Text(
                    text = detalleTexto(selected, info, hidden),
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            items(
                count = info?.rows?.size ?: 0,
                key = { indice -> "${selected}|${info?.rows?.get(indice)?.key}|$indice" }
            ) { indice ->
                info?.rows?.get(indice)?.let { CalendarDayRow(it, hidden) }
            }
        }

        // --------------------------------------------------------------- metricas
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = CardBg),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text("Neto del mes", color = TextGray, fontSize = 10.sp)
                    Text(
                        text = if (hidden) "••••" else "${TradeFormat.pnl(total.net)} USDT",
                        color = if (total.net >= 0.0) AppGreen else AppRed,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${metrics.operations} " +
                            (if (metrics.operations == 1) "operación" else "operaciones") +
                            " · ${TradeFormat.share(metrics.winRate * 100)} win rate",
                        color = TextGray,
                        fontSize = 10.sp
                    )
                    // Curva acumulada del mes (escritorio: CurvaMes).
                    MonthCurveChart(
                        points = if (hidden) emptyList() else curva,
                        daysInMonth = diasDelMes
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    MetricRow("Mejor día", dayText(metrics.bestDay, hidden), AppGreen)
                    MetricRow("Peor día", dayText(metrics.worstDay, hidden), AppRed)
                    MetricRow("Profit factor", profitFactor(metrics.profitFactor), Color.White)
                    MetricRow(
                        "Drawdown máx.",
                        if (hidden) "••••" else TradeFormat.pnl(metrics.drawdown),
                        AppRed
                    )
                    MetricRow(
                        "Rachas",
                        "${metrics.winningStreak} ganadora" +
                            (if (metrics.winningStreak == 1) "" else "s") + " / " +
                            "${metrics.losingStreak} perdedora" +
                            (if (metrics.losingStreak == 1) "" else "s"),
                        Color.White
                    )
                    MetricRow(
                        "Fees totales",
                        if (hidden) "••••" else TradeFormat.fee(metrics.fee),
                        Color.White
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(LineDiv))
                    Spacer(modifier = Modifier.height(6.dp))
                    if (metrics.byBroker.isEmpty()) {
                        Text("—", color = TextGray, fontSize = 12.sp)
                    }
                    metrics.byBroker.entries.sortedBy { it.key }.forEach { (nombre, info) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            BrokerDot(TradeBrokers.title(nombre))
                            Spacer(modifier = Modifier.padding(horizontal = 4.dp))
                            Text("${info.operations}", color = TextGray, fontSize = 10.sp)
                            Text(
                                text = TradeBrokers.title(nombre),
                                color = Color.White,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(start = 4.dp)
                            )
                            Text(
                                text = if (hidden) "••••" else TradeFormat.pnl(info.net),
                                color = if (info.net >= 0.0) AppGreen else AppRed,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    val conDatos = weeks.filter { it.operations > 0 }
                    if (conDatos.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = buildAnnotatedString {
                                conDatos.forEachIndexed { indice, semana ->
                                    if (indice > 0) append("  ·  ")
                                    withStyle(
                                        SpanStyle(color = if (semana.net >= 0.0) AppGreen else AppRed)
                                    ) {
                                        append(semana.label)
                                        append(" ")
                                        append(if (hidden) "••••" else TradeFormat.pnl(semana.net))
                                    }
                                }
                            },
                            fontSize = 10.sp
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        "Neto = PnL − comisión. No incluye el funding.",
                        color = TextGray,
                        fontSize = 10.sp
                    )
                }
            }
        }
    }
}

// ------------------------------------------------------------------ piezas

// La curva acumulada del mes: polilinea con el area debajo y el punto del
// ultimo dia. Oculta no se dibuja, igual que `set_curva([], ...)`.
// (V) qt/calendario_widgets.py: CurvaMes
@Composable
private fun MonthCurveChart(points: List<Pair<Int, Double>>, daysInMonth: Int) {
    val color = when {
        points.isEmpty() -> TextGray
        points.last().second >= 0.0 -> AppGreen
        else -> AppRed
    }
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(28.dp)
            .padding(horizontal = 1.dp, vertical = 4.dp)
    ) {
        val trazado = monthCurve(points, daysInMonth, size.width, size.height)
        if (trazado.points.isEmpty()) return@Canvas
        val base = trazado.zeroY ?: size.height
        if (trazado.zeroY != null) {
            drawLine(LineDiv, Offset(0f, base), Offset(size.width, base), strokeWidth = 1f)
        }
        val linea = Path().apply {
            moveTo(trazado.points.first().first, trazado.points.first().second)
            trazado.points.drop(1).forEach { (x, y) -> lineTo(x, y) }
        }
        val area = Path().apply {
            addPath(linea)
            lineTo(trazado.points.last().first, base)
            lineTo(trazado.points.first().first, base)
            close()
        }
        drawPath(area, lerp(CardBg, color, 0.16f))
        drawPath(linea, color, style = Stroke(width = 2f))
        val ultimo = trazado.points.last()
        drawCircle(color, radius = 3f, center = Offset(ultimo.first, ultimo.second))
    }
}

@Composable
private fun DayCell(
    modifier: Modifier = Modifier,
    date: LocalDate,
    inMonth: Boolean,
    info: TradeCalendar.DayInfo?,
    isToday: Boolean,
    isSelected: Boolean,
    hidden: Boolean,
    onClick: () -> Unit
) {
    val net = info?.net ?: 0.0
    Box(
        modifier = modifier
            .padding(2.dp)
            .height(40.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (isToday) AppGold.copy(alpha = 0.18f) else Color.Transparent)
            .then(
                if (isSelected) Modifier.border(1.dp, AppGold, RoundedCornerShape(8.dp))
                else Modifier
            )
            .clickable(enabled = inMonth, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (inMonth) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "${date.dayOfMonth}",
                    color = if (info == null) TextGray else Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
                if (info != null) {
                    Text(
                        text = if (hidden) "••" else TradeFormat.pnl(net),
                        color = if (net >= 0.0) AppGreen else AppRed,
                        fontSize = 8.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 1.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun CalendarDayRow(fila: OperationRow, hidden: Boolean) {
    val lado = fila.side.uppercase()
    val net = TradePnl.netOperation(fila.pnl, fila.fee)
    Card(
        colors = CardDefaults.cardColors(containerColor = InputBg),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = fila.symbol,
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = if (lado == "LONG") "LONG" else "SHORT",
                    color = if (lado == "LONG") AppGreen else AppRed,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.padding(horizontal = 4.dp))
                BrokerDot(TradeBrokers.title(fila.exchange), size = 6)
                Spacer(modifier = Modifier.padding(horizontal = 3.dp))
                Text(TradeBrokers.title(fila.exchange), color = TextGray, fontSize = 10.sp)
            }
            TradeField("Apertura", TradeDates.whenAt(fila.openedAt))
            TradeField(
                "Entrada / Salida",
                "${if (fila.entry > 0.0) TradeFormat.price(fila.entry) else "—"} / " +
                    "${if (fila.exit > 0.0) TradeFormat.price(fila.exit) else "—"}"
            )
            TradeField("Tamaño", "${TradeFormat.usdt(fila.qty * fila.entry)} USDT")
            TradeField(
                "Neto",
                if (hidden) "••••" else "${TradeFormat.pnl(net)} USDT",
                if (net >= 0.0) AppGreen else AppRed
            )
        }
    }
}

@Composable
private fun MetricRow(label: String, value: String, color: Color) {
    Row(
        modifier = Modifier.padding(vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = TextGray, fontSize = 10.sp, modifier = Modifier.weight(1f))
        Text(value, color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

// ------------------------------------------------------------------ calculos

private fun moveMonth(year: Int, month: Int, delta: Int, apply: (Int, Int) -> Unit) {
    val base = LocalDate.of(year, month, 1).plusMonths(delta.toLong())
    apply(base.year, base.monthValue)
}

private fun detalleTexto(
    day: LocalDate,
    info: TradeCalendar.DayInfo?,
    hidden: Boolean
): String {
    val dia = String.format(Locale.US, "%02d %s", day.dayOfMonth, TradeCalendar.MESES[day.monthValue - 1].take(3))
    val cuenta = info?.count ?: 0
    if (cuenta == 0) return "$dia · sin operaciones"
    val texto = "$dia · $cuenta " + (if (cuenta == 1) "operación" else "operaciones")
    return if (hidden) texto else "$texto · ${TradeFormat.pnl(info?.net ?: 0.0)}"
}

private fun dayText(best: Pair<LocalDate, Double>?, hidden: Boolean): String {
    if (best == null) return "—"
    val dia = String.format(
        Locale.US,
        "%02d %s",
        best.first.dayOfMonth,
        TradeCalendar.MESES[best.first.monthValue - 1].take(3)
    )
    return if (hidden) dia else "$dia · ${TradeFormat.pnl(best.second)}"
}

private fun profitFactor(value: Double?): String = when {
    value == null -> "—"
    value.isInfinite() -> "∞"
    else -> TradeFormat.price(value)
}
