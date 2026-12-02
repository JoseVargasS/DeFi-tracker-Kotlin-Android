package com.defitracker.app.tradedesk.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.TradeDates
import com.defitracker.app.tradedesk.domain.TradeFormat
import com.defitracker.app.tradedesk.domain.TradeForms
import com.defitracker.app.tradedesk.domain.TradePnl
import com.defitracker.app.tradedesk.domain.TradeSizing
import com.defitracker.app.tradedesk.domain.model.OperationRow
import com.defitracker.app.tradedesk.domain.model.TradeOpenOrder
import com.defitracker.app.tradedesk.domain.model.TradePosition
import com.defitracker.app.ui.theme.AppGold
import com.defitracker.app.ui.theme.AppGreen
import com.defitracker.app.ui.theme.AppRed
import com.defitracker.app.ui.theme.CardBg
import com.defitracker.app.ui.theme.InputBg
import com.defitracker.app.ui.theme.LineDiv
import com.defitracker.app.ui.theme.SurfaceColor
import com.defitracker.app.ui.theme.TextGray
import kotlin.math.ceil

// Las cuatro pestanas de la mesa: como en el escritorio, cada una es una
// lista (no una tabla), con la misma informacion y el mismo orden.
// (V) docs/TRADE_DESK.md §2
private val PESTANAS = listOf("Posiciones", "Órdenes", "Historial", "Calendario")

@Composable
fun TradeTabs(
    positions: List<TradePosition>,
    orders: List<TradeOpenOrder>,
    history: List<OperationRow>,
    historyLoading: Boolean,
    historyMore: Boolean,
    selected: Set<String>,
    tab: Int,
    // una escritura esta viajando: los botones de escritura quedan apagados
    busy: Boolean = false,
    onTab: (Int) -> Unit,
    onLoadMore: () -> Unit,
    onRefresh: () -> Unit,
    onToggle: (TradePosition) -> Unit,
    onClose: (TradePosition, Double, Double?) -> Unit,
    onCloseSelected: () -> Unit,
    onCloseAll: () -> Unit,
    onTpsl: (TradePosition) -> Unit,
    onBreakEven: (TradePosition) -> Unit,
    onBreakEvenAll: () -> Unit,
    onMargin: (TradePosition) -> Unit,
    onReverse: (TradePosition) -> Unit,
    onCancelOrder: (TradeOpenOrder) -> Unit,
    onCancelAllOrders: () -> Unit,
    onEditOrder: (TradeOpenOrder) -> Unit,
    onMessage: (TradeMessage) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        ScrollableTabRow(
            selectedTabIndex = tab,
            containerColor = SurfaceColor,
            contentColor = Color.White,
            edgePadding = 8.dp,
            divider = {
                Spacer(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(LineDiv)
                )
            }
        ) {
            PESTANAS.forEachIndexed { indice, titulo ->
                Tab(
                    selected = tab == indice,
                    onClick = { onTab(indice) },
                    text = {
                        Text(
                            text = titulo,
                            fontSize = 13.sp,
                            fontWeight = if (tab == indice) FontWeight.Bold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            }
        }
        when (tab) {
            0 -> Column(modifier = Modifier.weight(1f)) {
                PositionsTab(
                    positions = positions,
                    selected = selected,
                    busy = busy,
                    onToggle = onToggle,
                    onClose = onClose,
                    onTpsl = onTpsl,
                    onBreakEven = onBreakEven,
                    onMargin = onMargin,
                    onReverse = onReverse,
                    modifier = Modifier.weight(1f)
                )
                PositionsBar(
                    marcadas = selected.size,
                    total = positions.size,
                    busy = busy,
                    onCloseSelected = onCloseSelected,
                    onBreakEvenAll = onBreakEvenAll,
                    onCloseAll = onCloseAll
                )
            }
            1 -> OrdersTab(
                orders = orders,
                busy = busy,
                onCancel = onCancelOrder,
                onCancelAll = onCancelAllOrders,
                onEdit = onEditOrder
            )
            2 -> TradePullRefresh(refreshing = historyLoading, onRefresh = onRefresh) {
                HistoryTab(history, historyLoading, historyMore, onLoadMore)
            }
            else -> TradePullRefresh(refreshing = historyLoading, onRefresh = onRefresh) {
                CalendarTab(history, historyLoading, historyMore, onLoadMore, onMessage)
            }
        }
    }
}

// ------------------------------------------------------------------ posiciones

@Composable
fun PositionsTab(
    positions: List<TradePosition>,
    selected: Set<String>,
    busy: Boolean = false,
    onToggle: (TradePosition) -> Unit,
    onClose: (TradePosition, Double, Double?) -> Unit,
    onTpsl: (TradePosition) -> Unit,
    onBreakEven: (TradePosition) -> Unit,
    onMargin: (TradePosition) -> Unit,
    onReverse: (TradePosition) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text(
                text = "${positions.size} abiertas",
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
        }
        if (positions.isEmpty()) {
            item {
                Text("Sin posiciones abiertas", color = TextGray, fontSize = 12.sp)
            }
        }
        itemsIndexed(
            items = positions,
            key = { _, posicion -> "${posicion.exchange}|${posicion.symbol}|${posicion.positionId}" }
        ) { _, posicion ->
            PositionRow(
                posicion = posicion,
                marcada = clavePosicion(posicion) in selected,
                busy = busy,
                onToggle = { onToggle(posicion) },
                onClose = { pct, precio -> onClose(posicion, pct, precio) },
                onTpsl = { onTpsl(posicion) },
                onBreakEven = { onBreakEven(posicion) },
                onMargin = { onMargin(posicion) },
                onReverse = { onReverse(posicion) }
            )
        }
    }
}

// La barra de abajo: cerrar las marcadas, ponerlas a BE y cerrar todo.
// (V) docs/TRADE_DESK.md §4
@Composable
private fun PositionsBar(
    marcadas: Int,
    total: Int,
    busy: Boolean,
    onCloseSelected: () -> Unit,
    onBreakEvenAll: () -> Unit,
    onCloseAll: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(SurfaceColor)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Button(
            onClick = onCloseSelected,
            enabled = marcadas > 0 && !busy,
            colors = ButtonDefaults.buttonColors(containerColor = InputBg, contentColor = Color.White),
            modifier = Modifier.weight(1f)
        ) {
            Text("Cerrar ($marcadas)", fontSize = 11.sp, maxLines = 1)
        }
        Button(
            onClick = onBreakEvenAll,
            enabled = marcadas > 0 && !busy,
            colors = ButtonDefaults.buttonColors(containerColor = InputBg, contentColor = AppGold),
            modifier = Modifier.weight(1f)
        ) {
            Text("BE ($marcadas)", fontSize = 11.sp, maxLines = 1)
        }
        Button(
            onClick = onCloseAll,
            enabled = total > 0 && !busy,
            colors = ButtonDefaults.buttonColors(containerColor = AppRed, contentColor = Color.White),
            modifier = Modifier.weight(1f)
        ) {
            Text("CERRAR TODO", fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

@Composable
private fun PositionRow(
    posicion: TradePosition,
    marcada: Boolean,
    busy: Boolean,
    onToggle: () -> Unit,
    onClose: (Double, Double?) -> Unit,
    onTpsl: () -> Unit,
    onBreakEven: () -> Unit,
    onMargin: () -> Unit,
    onReverse: () -> Unit
) {
    var pct by remember { mutableStateOf(100f) }
    // cierre a mercado (por defecto) o limite con precio
    var limite by remember { mutableStateOf(false) }
    var precio by remember { mutableStateOf("") }
    val lado = posicion.side.uppercase()
    val nocional = posicion.notional
    val tp = if (posicion.tp > 0.0) TradeFormat.price(posicion.tp) else "—"
    val sl = if (posicion.sl > 0.0) TradeFormat.price(posicion.sl) else "—"
    val unidad = if (posicion.exchange == TradeBrokers.MEXC) "contratos" else "monedas"
    val paso = if (posicion.qtyStep > 0.0) posicion.qtyStep else 1.0
    val vol = TradeForms.closeVolume(posicion.qty, pct.toDouble(), paso)
    // el % mas chico que todavia deja una unidad entera: por debajo, cerrar
    // redondearia a 0 y el boton se apaga
    val minPct = if (posicion.qty > paso) {
        ceil(paso / posicion.qty * 100.0).toInt().coerceIn(1, 100)
    } else {
        100
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = CardBg),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = marcada,
                    onCheckedChange = { onToggle() },
                    modifier = Modifier.size(28.dp)
                )
                Text(
                    text = posicion.symbol,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Text("Perpetual", color = TextGray, fontSize = 10.sp)
                Spacer(modifier = Modifier.weight(1f))
                BrokerDot(TradeBrokers.title(posicion.exchange))
                Spacer(modifier = Modifier.padding(horizontal = 3.dp))
                Text(
                    text = TradeBrokers.title(posicion.exchange),
                    color = TextGray,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.padding(horizontal = 5.dp))
                Text(
                    text = "${posicion.leverage}X $lado",
                    color = if (lado == "LONG") pnlColor(1.0) else pnlColor(-1.0),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(modifier = Modifier.padding(vertical = 2.dp))
            TradeField("Apertura", TradeDates.whenAt(posicion.openedAt))
            TradeField(
                "Posición",
                "${TradeFormat.usdt(nocional)} USDT",
                Color.White
            )
            TradeField(
                label = "Entrada",
                value = if (posicion.entryPrice > 0.0) TradeFormat.price(posicion.entryPrice) else "—"
            )
            TradeField(
                label = "Mark price",
                value = TradeFormat.price(posicion.markPrice),
                valueColor = Color.White
            )
            TradeField(
                label = "Liquidación",
                value = if (posicion.liqPrice > 0.0) TradeFormat.price(posicion.liqPrice) else "—",
                valueColor = AppGold
            )
            // estimacion propia, al lado de la que publica el broker: en cruzado
            // no se puede calcular (depende del saldo) y queda en "—"
            TradeField(
                label = "Liq. estimada",
                value = TradeSizing.liquidation(
                    entry = posicion.entryPrice,
                    long = lado == "LONG",
                    leverage = posicion.leverage,
                    crossed = posicion.marginMode == "Cruzado",
                    mmr = TradeSizing.mmrFor(null)
                )?.let { TradeFormat.price(it) } ?: "—",
                valueColor = TextGray
            )
            TradeField(
                label = "PnL",
                value = "${TradeFormat.pnl(posicion.pnl)} USDT",
                valueColor = pnlColor(posicion.pnl)
            )
            // fee y funding como los muestra la app del broker (su signo) y con color, como
// el PnL: BingX firma el income, MEXC y Bitunix lo mandan como costo positivo.
val feeVisto = TradePnl.visto(posicion.exchange, posicion.fee)
            val fundingVisto = TradePnl.visto(posicion.exchange, posicion.funding)
            TradeField(
                label = "Fee",
                value = if (feeVisto != 0.0) "${TradeFormat.feeSigned(feeVisto)} USDT" else "—",
                valueColor = if (feeVisto != 0.0) pnlColor(feeVisto) else TextGray
            )
            TradeField(
                label = "Funding",
                value = if (fundingVisto != 0.0) "${TradeFormat.feeSigned(fundingVisto)} USDT" else "—",
                valueColor = if (fundingVisto != 0.0) pnlColor(fundingVisto) else TextGray
            )
            TradeField("TP / SL", "TP: Last=$tp    SL: Last=$sl")
            TradeField("Margen", posicion.marginMode.ifEmpty { "Aislado" })

            // gestion de la posicion: TP/SL, break-even y margen (pasa con DRY-RUN)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TradeMini("TP/SL", enabled = !busy, onClick = onTpsl)
                TradeMini("BE", enabled = !busy, onClick = onBreakEven)
                TradeMini("Margen", enabled = !busy, onClick = onMargin)
                TradeMini("Reverse", enabled = !busy, onClick = onReverse)
            }

            Spacer(modifier = Modifier.padding(vertical = 4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Slider(
                    value = pct,
                    onValueChange = { pct = it },
                    valueRange = 0f..100f,
                    steps = 19,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "${pct.toInt()}%",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.width(44.dp)
                )
            }
            Text(
                text = if (vol > 0.0) {
                    "Cierra ${TradeFormat.qty(vol)} $unidad"
                } else {
                    "mínimo $minPct% para 1 $unidad"
                },
                color = if (vol > 0.0) TextGray else AppGold,
                fontSize = 11.sp
            )

            // mercado o limite: el cierre con precio tambien existe
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                TradeMini(if (limite) "Límite" else "Mercado", enabled = !busy) { limite = !limite }
                if (limite) {
                    TradeInput(
                        value = precio,
                        onValueChange = { precio = it },
                        modifier = Modifier.weight(1f),
                        numeric = true,
                        placeholder = "Precio de cierre"
                    )
                }
            }

            val precioLimite = if (limite) TradeForms.parseNumber(precio) else null
            Button(
                onClick = { onClose(pct.toDouble(), precioLimite?.takeIf { it > 0.0 }) },
                // si ese % redondea a 0 no se puede cerrar: se explica arriba
                enabled = vol > 0.0 && !busy && (!limite || (precioLimite ?: 0.0) > 0.0),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (posicion.pnl >= 0.0) AppGreen else AppRed,
                    contentColor = if (posicion.pnl >= 0.0) Color.Black else Color.White
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Cerrar $lado",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

// -------------------------------------------------------------------- órdenes

@Composable
fun OrdersTab(
    orders: List<TradeOpenOrder>,
    busy: Boolean = false,
    onCancel: (TradeOpenOrder) -> Unit,
    onCancelAll: () -> Unit,
    onEdit: (TradeOpenOrder) -> Unit
) {
    LazyColumn(
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${orders.size} pendientes",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                if (orders.isNotEmpty()) {
                    TradeMiniDanger("Cancelar todo", enabled = !busy) { onCancelAll() }
                }
            }
        }
        if (orders.isEmpty()) {
            item { Text("Sin órdenes pendientes", color = TextGray, fontSize = 12.sp) }
        }
        itemsIndexed(
            items = orders,
            key = { _, orden -> "${orden.exchange}|${orden.symbol}|${orden.orderId}" }
        ) { _, orden ->
            OrderRow(
                orden = orden,
                busy = busy,
                onCancel = { onCancel(orden) },
                onEdit = { onEdit(orden) }
            )
        }
    }
}

@Composable
private fun OrderRow(
    orden: TradeOpenOrder,
    busy: Boolean,
    onCancel: () -> Unit,
    onEdit: () -> Unit
) {
    val lado = orden.side.uppercase()
    val esMexc = orden.exchange == TradeBrokers.MEXC
    val monto = orden.qty * orden.price
    val tp = if (orden.tp > 0.0) TradeFormat.price(orden.tp) else "—"
    val sl = if (orden.sl > 0.0) TradeFormat.price(orden.sl) else "—"
    val tipo = if (orden.type.equals("Limite", ignoreCase = true)) {
        "Límite ${TradeFormat.price(orden.price)}"
    } else {
        "Mercado"
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = CardBg),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = orden.symbol,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Text("Perpetual", color = TextGray, fontSize = 10.sp)
                Spacer(modifier = Modifier.weight(1f))
                BrokerDot(TradeBrokers.title(orden.exchange))
                Spacer(modifier = Modifier.padding(horizontal = 3.dp))
                Text(
                    text = TradeBrokers.title(orden.exchange),
                    color = TextGray,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.padding(vertical = 2.dp))
            TradeField("Fecha", TradeDates.whenAt(orden.timeMs))
            TradeField(
                label = "Dirección",
                value = if (lado == "LONG") "Compra LONG" else "Venta SHORT",
                valueColor = if (lado == "LONG") pnlColor(1.0) else pnlColor(-1.0)
            )
            TradeField("Tipo", tipo)
            TradeField(
                label = "Precio",
                value = if (orden.price > 0.0) TradeFormat.price(orden.price) else "—"
            )
            TradeField(
                label = "Monto",
                value = if (monto > 0.0) "${TradeFormat.usdt(monto)} USDT" else "—"
            )
            TradeField(
                label = if (esMexc) "Contratos" else "Cantidad",
                value = if (orden.qty > 0.0) TradeFormat.qty(orden.qty) else "—"
            )
            TradeField("TP / SL", "TP: Last=$tp    SL: Last=$sl")
            TradeField("Estado", orden.status.ifEmpty { "Pendiente" })

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TradeMini("Editar", enabled = !busy, onClick = onEdit)
                TradeMiniDanger("Cancelar", enabled = !busy, onClick = onCancel)
            }
        }
    }
}

// Un boton chico de la fila (TP/SL, BE, Margen).
// Apagado mientras hay una escritura en curso: el toque no hace nada.
@Composable
private fun TradeMini(texto: String, enabled: Boolean = true, onClick: () -> Unit) {
    Text(
        text = texto,
        color = if (enabled) AppGold else TextGray,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(InputBg)
            .clickable(
                enabled = enabled,
                role = androidx.compose.ui.semantics.Role.Button
            ) { onClick() }
            .padding(horizontal = 10.dp, vertical = 6.dp)
    )
}

// El mismo boton chico para lo destructivo (cancelar).
@Composable
private fun TradeMiniDanger(texto: String, enabled: Boolean = true, onClick: () -> Unit) {
    Text(
        text = texto,
        color = if (enabled) AppRed else TextGray,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(InputBg)
            .clickable(
                enabled = enabled,
                role = androidx.compose.ui.semantics.Role.Button
            ) { onClick() }
            .padding(horizontal = 10.dp, vertical = 6.dp)
    )
}