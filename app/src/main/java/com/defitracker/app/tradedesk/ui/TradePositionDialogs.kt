package com.defitracker.app.tradedesk.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.defitracker.app.tradedesk.domain.TradeFormat
import com.defitracker.app.tradedesk.domain.TradeForms
import com.defitracker.app.tradedesk.domain.TradePnl
import com.defitracker.app.tradedesk.domain.TradeSizing
import com.defitracker.app.tradedesk.domain.TradeTpsl
import com.defitracker.app.tradedesk.domain.model.TradeOpenOrder
import com.defitracker.app.tradedesk.domain.model.TradePosition
import com.defitracker.app.ui.theme.AppGold
import com.defitracker.app.ui.theme.AppGreen
import com.defitracker.app.ui.theme.AppRed
import com.defitracker.app.ui.theme.CardBg
import com.defitracker.app.ui.theme.InputBg
import com.defitracker.app.ui.theme.LineDiv
import com.defitracker.app.ui.theme.TextGray
import kotlin.math.abs

// Dialogos de la mesa que trabajan sobre una posicion abierta: TP/SL y margen.
// Mismo esquema que los del escritorio: filas etiqueta/valor, campos chicos y
// las lineas de PnL estimado en vivo.
// (V) qt/tpsl.py, qt/be.py y controller_tpsl.py

// El panel oscuro que comparten los dialogos de la mesa.
@Composable
internal fun TradeDialog(
    title: String,
    onDismiss: () -> Unit,
    buttons: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = CardBg,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(8.dp))
                content()
                Spacer(modifier = Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(0.5.dp)
                        .background(LineDiv)
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                    content = buttons
                )
            }
        }
    }
}

// ------------------------------------------------------------------ TP / SL
// Dos campos con lo que ya esta puesto. Debajo, el PnL que dejaria cada nivel
// (sobre el margen) y el aviso si un nivel cae del lado que el broker rechaza.
@Composable
fun TpslDialog(
    position: TradePosition,
    onSave: (tp: Double?, sl: Double?) -> Unit,
    onDismiss: () -> Unit
) {
    val long = position.side == "LONG"
    var tp by remember { mutableStateOf(texto(position.tp)) }
    var sl by remember { mutableStateOf(texto(position.sl)) }

    val tpValor = TradeForms.parseNumber(tp)?.takeIf { it > 0.0 }
    val slValor = TradeForms.parseNumber(sl)?.takeIf { it > 0.0 }
    val marca = position.markPrice.takeIf { it > 0.0 }
        ?: TradeTpsl.markFromPnl(position, long)
    val be = TradeTpsl.breakEvenPrice(position, long, TradeTpsl.beSlippageFor(position.exchange))
    val bePasado = be != null && marca > 0.0 && if (long) marca > be.price else marca < be.price

    // el aviso corto: lo que el broker rechazaria con el precio de ahora
    val aviso = when {
        tpValor != null && if (long) tpValor <= marca else tpValor >= marca ->
            "TP del lado equivocado: tiene que quedar " +
                (if (long) "por encima" else "por debajo") + " de ${TradeFormat.price(marca)}."
        slValor != null && if (long) slValor >= marca else slValor <= marca ->
            "SL del lado de la ganancia: el broker lo rechaza o lo guarda como TP."
        else -> null
    }

    TradeDialog(
        title = "TP/SL · ${position.symbol}",
        onDismiss = onDismiss,
        buttons = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar", color = TextGray, fontSize = 13.sp)
            }
            if (be != null) {
                TextButton(
                    onClick = {
                        // el boton solo rellena el SL: se manda al Guardar
                        sl = TradeFormat.priceExact(be.price, position.priceScale)
                    },
                    enabled = bePasado
                ) {
                    Text(
                        text = "Break-even ${TradeFormat.priceExact(be.price, position.priceScale)}",
                        color = if (bePasado) AppGold else TextGray,
                        fontSize = 12.sp
                    )
                }
            }
            Button(
                onClick = { onSave(tpValor, slValor) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = AppGold,
                    contentColor = Color.Black
                ),
                modifier = Modifier.height(36.dp)
            ) {
                Text("Guardar", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    ) {
        TradeField("Par", position.symbol)
        TradeField("Lado", "${position.leverage}x ${position.side}")
        TradeField(
            "Entrada · marca",
            "${TradeFormat.price(position.entryPrice)} · ${TradeFormat.price(marca)}"
        )
        // liquidez estimada junto a los niveles: el broker publica la real en la
        // tarjeta, esta es el calculo aislado con la tasa de mantenimiento generica
        TradeField(
            "Liq. estimada",
            TradeSizing.liquidation(
                entry = position.entryPrice,
                long = long,
                leverage = position.leverage,
                crossed = position.marginMode == "Cruzado",
                mmr = TradeSizing.mmrFor(null)
            )?.let { TradeFormat.price(it) } ?: "—"
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TradeInput(
                value = tp,
                onValueChange = { tp = it },
                modifier = Modifier.weight(1f),
                numeric = true,
                placeholder = "TP"
            )
            TradeInput(
                value = sl,
                onValueChange = { sl = it },
                modifier = Modifier.weight(1f),
                numeric = true,
                placeholder = "SL"
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = resumenNiveles(position, long, tpValor, slValor),
            color = TextGray,
            fontSize = 10.sp,
            maxLines = 2
        )
        if (aviso != null) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(aviso, color = AppGold, fontSize = 10.sp)
        }
    }
}

// PnL estimado de cada nivel sobre el margen inicial, que es la base que usa el broker.
private fun resumenNiveles(
    position: TradePosition,
    long: Boolean,
    tp: Double?,
    sl: Double?
): String {
    if (tp == null && sl == null) return "Sin niveles: se borra el TP/SL de la posicion."
    val coins = position.qty * position.contractSize
    val base = TradePnl.initialMargin(position)
    fun linea(nombre: String, precio: Double?): String? {
        if (precio == null) return null
        val pnl = (precio - position.entryPrice) * coins * if (long) 1.0 else -1.0
        val mrg = if (base > 0.0) " (${TradeFormat.pct(pnl / base * 100.0)})" else ""
        return "$nombre ${TradeFormat.pnl(pnl)} USDT$mrg"
    }
    return listOfNotNull(linea("TP", tp), linea("SL", sl)).joinToString(" · ")
}

// ------------------------------------------------------------------- margen
@Composable
fun MarginDialog(
    position: TradePosition,
    onSave: (amount: Double, add: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var monto by remember { mutableStateOf("") }
    val valor = TradeForms.parseNumber(monto)?.takeIf { it > 0.0 }

    TradeDialog(
        title = "Margen · ${position.symbol}",
        onDismiss = onDismiss,
        buttons = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar", color = TextGray, fontSize = 13.sp)
            }
            Button(
                onClick = { valor?.let { onSave(it, false) } },
                enabled = valor != null,
                colors = ButtonDefaults.buttonColors(
                    containerColor = InputBg,
                    contentColor = AppRed
                ),
                modifier = Modifier.height(36.dp)
            ) {
                Text("Quitar", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(modifier = Modifier.width(6.dp))
            Button(
                onClick = { valor?.let { onSave(it, true) } },
                enabled = valor != null,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AppGold,
                    contentColor = Color.Black
                ),
                modifier = Modifier.height(36.dp)
            ) {
                Text("Añadir", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    ) {
        TradeField(
            "Margen actual",
            if (position.margin > 0.0) "${TradeFormat.usdt(position.margin)} USDT" else "—"
        )
        TradeField("PnL", "${TradeFormat.pnl(position.pnl)} USDT", pnlColor(position.pnl))
        Spacer(modifier = Modifier.height(6.dp))
        TradeInput(
            value = monto,
            onValueChange = { monto = it },
            modifier = Modifier.fillMaxWidth(),
            numeric = true,
            placeholder = "Monto en USDT"
        )
    }
}

// ------------------------------------------------------------ editor de orden
// Monto, precio y TP/SL de una orden viva. Bitunix la modifica sin cancelar;
// MEXC y BingX cancelan y reenvian (el aviso lo dice).
// (V) qt/editor_orden.py
@Composable
fun OrderEditorDialog(
    order: TradeOpenOrder,
    native: Boolean,
    onSave: (monto: Double, precio: Double, tp: Double?, sl: Double?) -> Unit,
    onDismiss: () -> Unit
) {
    var monto by remember {
        mutableStateOf(texto(if (order.leverage > 0) order.notional / order.leverage else 0.0))
    }
    var precio by remember { mutableStateOf(texto(order.price)) }
    var tp by remember { mutableStateOf(texto(order.tp)) }
    var sl by remember { mutableStateOf(texto(order.sl)) }

    val montoValor = TradeForms.parseNumber(monto)?.takeIf { it > 0.0 }
    val precioValor = TradeForms.parseNumber(precio)?.takeIf { it > 0.0 }
    val tpValor = TradeForms.parseNumber(tp)?.takeIf { it > 0.0 }
    val slValor = TradeForms.parseNumber(sl)?.takeIf { it > 0.0 }
    val nocional = (montoValor ?: 0.0) * order.leverage.coerceAtLeast(1)

    TradeDialog(
        title = "Modificar orden · ${order.symbol}",
        onDismiss = onDismiss,
        buttons = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar", color = TextGray, fontSize = 13.sp)
            }
            Button(
                onClick = { if (montoValor != null && precioValor != null) onSave(montoValor, precioValor, tpValor, slValor) },
                enabled = montoValor != null && precioValor != null,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AppGold,
                    contentColor = Color.Black
                ),
                modifier = Modifier.height(36.dp)
            ) {
                Text(
                    text = if (native) "Guardar y verificar" else "Guardar y reenviar",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    ) {
        TradeField("Par", order.symbol)
        TradeField("Lado", "${order.leverage}x ${order.side}")
        TradeField(
            "Tipo",
            if (order.type.equals("Limite", ignoreCase = true)) "Límite" else "Mercado"
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TradeInput(
                value = monto,
                onValueChange = { monto = it },
                modifier = Modifier.weight(1f),
                numeric = true,
                placeholder = "Monto USDT"
            )
            TradeInput(
                value = precio,
                onValueChange = { precio = it },
                modifier = Modifier.weight(1f),
                numeric = true,
                placeholder = "Precio"
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TradeInput(
                value = tp,
                onValueChange = { tp = it },
                modifier = Modifier.weight(1f),
                numeric = true,
                placeholder = "TP"
            )
            TradeInput(
                value = sl,
                onValueChange = { sl = it },
                modifier = Modifier.weight(1f),
                numeric = true,
                placeholder = "SL"
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Nocional ${TradeFormat.usdt(nocional)} USDT · margen ${TradeFormat.usdt(montoValor ?: 0.0)} USDT",
            color = TextGray,
            fontSize = 10.sp
        )
        Text(
            text = if (native) {
                "Se modifica sin cancelar."
            } else {
                "Se cancela la orden y se envía una nueva."
            },
            color = AppGold,
            fontSize = 10.sp
        )
    }
}

// Numero a texto de campo, sin ceros de relleno ni comas de miles.
// (V) mexc.py: num_texto
internal fun texto(valor: Double): String {
    if (valor <= 0.0) return ""
    return TradeFormat.qty(valor)
}
