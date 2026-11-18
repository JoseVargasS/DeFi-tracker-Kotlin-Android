package com.defitracker.app.tradedesk.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.TradeDates
import com.defitracker.app.tradedesk.domain.TradeFormat
import com.defitracker.app.tradedesk.domain.model.OperationRow
import com.defitracker.app.tradedesk.domain.model.TradeOpenOrder
import com.defitracker.app.tradedesk.domain.model.TradePosition
import com.defitracker.app.ui.theme.AppGold
import com.defitracker.app.ui.theme.CardBg
import com.defitracker.app.ui.theme.LineDiv
import com.defitracker.app.ui.theme.SurfaceColor
import com.defitracker.app.ui.theme.TextGray

// Las cuatro pestanas de la mesa: como en el escritorio, cada una es una
// lista (no una tabla), con la misma informacion y el mismo orden.
// (V) plan §8.3–§8.6
private val PESTANAS = listOf("Posiciones", "Órdenes", "Historial", "Calendario")

@Composable
fun TradeTabs(
    positions: List<TradePosition>,
    orders: List<TradeOpenOrder>,
    history: List<OperationRow>,
    historyLoading: Boolean,
    historyMore: Boolean,
    tab: Int,
    onTab: (Int) -> Unit,
    onLoadMore: () -> Unit,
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
            0 -> PositionsTab(positions)
            1 -> OrdersTab(orders)
            2 -> HistoryTab(history, historyLoading, historyMore, onLoadMore)
            else -> CalendarTab(history, historyLoading, historyMore, onLoadMore, onMessage)
        }
    }
}

// ------------------------------------------------------------------ posiciones

@Composable
fun PositionsTab(positions: List<TradePosition>) {
    LazyColumn(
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
            PositionRow(posicion)
        }
    }
}

@Composable
private fun PositionRow(posicion: TradePosition) {
    val lado = posicion.side.uppercase()
    val nocional = posicion.qty * posicion.entryPrice
    val tp = if (posicion.tp > 0.0) TradeFormat.price(posicion.tp) else "—"
    val sl = if (posicion.sl > 0.0) TradeFormat.price(posicion.sl) else "—"

    Card(
        colors = CardDefaults.cardColors(containerColor = CardBg),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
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
            TradeField(
                label = "PnL",
                value = "${TradeFormat.pnl(posicion.pnl)} USDT",
                valueColor = pnlColor(posicion.pnl)
            )
            TradeField(
                label = "Fee · %mrg / pos",
                value = if (posicion.fee > 0.0 || posicion.funding > 0.0) {
                    "${TradeFormat.fee(posicion.fee)} USDT · funding ${TradeFormat.fee(posicion.funding)}"
                } else {
                    "—"
                }
            )
            TradeField("TP / SL", "TP: Last=$tp    SL: Last=$sl")
            TradeField("Margen", posicion.marginMode.ifEmpty { "Aislado" })
        }
    }
}

// -------------------------------------------------------------------- órdenes

@Composable
fun OrdersTab(orders: List<TradeOpenOrder>) {
    LazyColumn(
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text(
                text = "${orders.size} pendientes",
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
        }
        if (orders.isEmpty()) {
            item { Text("Sin órdenes pendientes", color = TextGray, fontSize = 12.sp) }
        }
        itemsIndexed(
            items = orders,
            key = { _, orden -> "${orden.exchange}|${orden.symbol}|${orden.orderId}" }
        ) { _, orden ->
            OrderRow(orden)
        }
    }
}

@Composable
private fun OrderRow(orden: TradeOpenOrder) {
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
        }
    }
}