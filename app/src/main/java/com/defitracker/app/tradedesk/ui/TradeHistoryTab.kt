package com.defitracker.app.tradedesk.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.TradeCalendar
import com.defitracker.app.tradedesk.domain.TradeDates
import com.defitracker.app.tradedesk.domain.TradeFormat
import com.defitracker.app.tradedesk.domain.TradePnl
import com.defitracker.app.tradedesk.domain.model.OperationRow
import com.defitracker.app.ui.theme.AppGold
import com.defitracker.app.ui.theme.AppGreen
import com.defitracker.app.ui.theme.AppRed
import com.defitracker.app.ui.theme.CardBg
import com.defitracker.app.ui.theme.TextGray

// Pestana Historial: una tarjeta por operacion, con su neto.
// (V) tabla_historial.py + plan §8.5
@Composable
fun HistoryTab(
    rows: List<OperationRow>,
    loading: Boolean,
    more: Boolean,
    onLoadMore: () -> Unit
) {
    var broker by rememberSaveable { mutableStateOf("") }
    var symbol by rememberSaveable { mutableStateOf("") }
    var hidden by rememberSaveable { mutableStateOf(false) }

    val brokers = remember(rows) { TradeCalendar.brokers(rows) }
    val symbols = remember(rows, broker) {
        TradeCalendar.pairs(rows.filter { broker.isEmpty() || it.exchange == broker })
    }
    val filtered = remember(rows, broker, symbol) { TradeCalendar.filter(rows, broker, symbol) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (rows.isEmpty()) "Sin operaciones en el historial"
                    else "${filtered.size} operaciones",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.weight(1f))
                TextButton(onClick = { hidden = !hidden }) {
                    Text(
                        text = if (hidden) "Mostrar montos" else "Ocultar montos",
                        color = AppGold,
                        fontSize = 12.sp
                    )
                }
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
                TradeFilter(
                    label = "Par",
                    options = symbols,
                    selected = symbol
                ) { symbol = it }
            }
        }
        itemsIndexed(
            items = filtered,
            key = { indice, fila -> "${fila.exchange}|${fila.key}|$indice" }
        ) { _, fila ->
            HistoryRow(fila, hidden)
        }
        item {
            when {
                loading -> Text("Cargando…", color = TextGray, fontSize = 12.sp)
                more -> TextButton(onClick = onLoadMore) {
                    Text("Ver más", color = AppGold, fontSize = 12.sp)
                }
                else -> Text("Sin más", color = TextGray, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun HistoryRow(fila: OperationRow, hidden: Boolean) {
    val lado = fila.side.uppercase()
    val neto = TradePnl.netOperation(fila.pnl, fila.fee)
    val estado = fila.state.ifEmpty { if (fila.isClosed) "Cerrada" else "Abierta" }
    val monto = "••••"

    Card(
        colors = CardDefaults.cardColors(containerColor = CardBg),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = fila.symbol,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(modifier = Modifier.weight(1f))
                BrokerDot(TradeBrokers.title(fila.exchange))
                Spacer(modifier = Modifier.padding(horizontal = 3.dp))
                Text(
                    text = TradeBrokers.title(fila.exchange),
                    color = TextGray,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.padding(horizontal = 5.dp))
                Text(
                    text = if (lado == "LONG") "LONG" else "SHORT",
                    color = if (lado == "LONG") AppGreen else AppRed,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(modifier = Modifier.padding(vertical = 2.dp))
            TradeField("Apertura", TradeDates.whenAt(fila.openedAt))
            TradeField(
                "Cierre",
                if (fila.closedAt > 0L) TradeDates.whenAt(fila.closedAt) else "—"
            )
            TradeField("Tamaño", "${TradeFormat.usdt(fila.qty * fila.entry)} USDT")
            TradeField(
                "Entrada",
                if (fila.entry > 0.0) TradeFormat.price(fila.entry) else "—"
            )
            TradeField(
                "Salida",
                if (fila.exit > 0.0) TradeFormat.price(fila.exit) else "—"
            )
            TradeField(
                "PnL",
                if (hidden) monto else "${TradeFormat.pnl(fila.pnl)} USDT",
                if (fila.pnl >= 0.0) AppGreen else AppRed
            )
            TradeField(
                "Fee",
                if (hidden) monto else TradeFormat.fee(fila.fee),
                if (fila.fee > 0.0) AppRed else TextGray
            )
            TradeField(
                "Neto",
                if (hidden) monto else "${TradeFormat.pnl(neto)} USDT",
                if (neto >= 0.0) AppGreen else AppRed
            )
            TradeField(
                "Estado",
                estado,
                when (estado) {
                    "Cerrada" -> AppGreen
                    "Parcial" -> AppGold
                    else -> TextGray
                }
            )
        }
    }
}
