package com.defitracker.app.tradedesk.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.TradeFormat
import com.defitracker.app.tradedesk.domain.TradeForms
import com.defitracker.app.tradedesk.domain.TradeSizing
import com.defitracker.app.tradedesk.domain.model.CardForm
import com.defitracker.app.tradedesk.session.TradeCardState
import com.defitracker.app.ui.theme.AppGold
import com.defitracker.app.ui.theme.AppGreen
import com.defitracker.app.ui.theme.AppRed
import com.defitracker.app.ui.theme.InputBg
import com.defitracker.app.ui.theme.TextGray

// La tarjeta de un par, en el menor alto posible y sin huecos a la derecha.
//
// Tres bloques:
//   1. apalancamiento  (campo libre + atajos, un solo control segmentado)
//   2. ajustes         (margen | modo | tipo, tres grupos que se reparten el ancho)
//   3. importes        (tamaño, precio, TP y SL en una fila)
// y abajo la cuenta (contratos · nocional ... margen) y los dos botones.
//
// Ritmo: 3 dp dentro de un bloque, 8 dp entre bloques. Los campos miden 30 dp y
// los segmentos 26/30: `OutlinedTextField` (56 dp) no entra en una tarjeta que
// vive dentro de un pager.
// (V) qt/tarjeta.py
@Composable
fun TradeCardForm(
    card: TradeCardState,
    available: Boolean,
    brokerConnected: Boolean,
    onPersist: (leverage: String, marginMode: String, sizeMode: String) -> Unit,
    onSubmit: (side: String, form: CardForm) -> Unit,
    onError: (String) -> Unit,
    // lo que la tarjeta enviaria y el lado elegido para el lote: la pantalla los
    // junta para ENVIAR TODAS
    onLote: (side: String, form: CardForm?) -> Unit = { _, _ -> },
    // una escritura esta viajando: los botones de envio quedan apagados
    busy: Boolean = false
) {
    // lo escrito se salva al girar la pantalla; las claves, nunca
    var apalancamiento by rememberSaveable(card.card.id) { mutableStateOf(card.card.leverage) }
    var margen by rememberSaveable(card.card.id) { mutableStateOf(card.card.marginMode) }
    var modo by rememberSaveable(card.card.id) { mutableStateOf(card.card.sizeMode) }
    var tamano by rememberSaveable(card.card.id) { mutableStateOf("") }
    var limite by rememberSaveable(card.card.id) { mutableStateOf(false) }
    var precio by rememberSaveable(card.card.id) { mutableStateOf("") }
    var tp by rememberSaveable(card.card.id) { mutableStateOf("") }
    var sl by rememberSaveable(card.card.id) { mutableStateOf("") }
    // — / LONG / SHORT del lote (arranca en —)
    var lote by rememberSaveable(card.card.id) { mutableStateOf("—") }

    val listo = card.card.exchange.isNotEmpty() && brokerConnected && available
    val cuenta = cuenta(card, apalancamiento, tamano, modo, limite, precio)

    // el lote de esta tarjeta se publica para que "ENVIAR TODAS" sepa que mandar
    LaunchedEffect(lote, apalancamiento, tamano, tp, sl, margen, modo, limite, precio) {
        onLote(lote, formActual(card, apalancamiento, tamano, tp, sl, margen, modo, limite, precio))
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        // ---------------------------------------------------- 1. apalancamiento
        Row(verticalAlignment = Alignment.CenterVertically) {
            Etiqueta("Apal.")
            TradeInput(
                value = apalancamiento,
                onValueChange = {
                    apalancamiento = it
                    onPersist(it, margen, modo)
                },
                modifier = Modifier.width(44.dp),
                numeric = true,
                placeholder = "1",
                align = TextAlign.Center
            )
            Spacer(modifier = Modifier.width(4.dp))
            TradeSegment(
                options = listOf("1", "5", "10", "15", "20", "50"),
                selected = apalancamiento,
                modifier = Modifier.weight(1f),
                height = 30.dp,
                fontSize = 11.sp,
                onSelect = { valor ->
                    apalancamiento = valor
                    onPersist(valor, margen, modo)
                }
            )
        }

        Spacer(modifier = Modifier.height(3.dp))

        // ---------------------------------------------------------- 2. ajustes
        // margen | modo | tipo: tres grupos, cada uno la misma parte del ancho
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TradeSegment(
                options = listOf("Aislado", "Cruzado"),
                selected = margen,
                modifier = Modifier.weight(1f),
                onSelect = {
                    margen = it
                    onPersist(apalancamiento, margen, modo)
                }
            )
            TradeSegment(
                options = listOf("Margen", "Nocional"),
                selected = modo,
                modifier = Modifier.weight(1f),
                onSelect = {
                    modo = it
                    onPersist(apalancamiento, margen, modo)
                }
            )
            TradeSegment(
                options = listOf("Mercado", "Límite"),
                selected = if (limite) "Límite" else "Mercado",
                modifier = Modifier.weight(1f),
                onSelect = { limite = it == "Límite" }
            )
        }

        Spacer(modifier = Modifier.height(3.dp))

        // ---------------------------------------------------------- 3. importes
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            TradeInput(
                value = tamano,
                onValueChange = { tamano = it },
                modifier = Modifier.weight(1f),
                numeric = true,
                // con el precio a la vista el campo se achica: alcanza "USDT"
                placeholder = if (limite) "USDT" else "Tamaño USDT"
            )
            if (limite) {
                TradeInput(
                    value = precio,
                    onValueChange = { precio = it },
                    modifier = Modifier.weight(1f),
                    numeric = true,
                    placeholder = "Precio"
                )
            }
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

        // ------------------------------------------------------------- la cuenta
        // izquierda: el lado del lote · derecha: lo que se envia
        Row(verticalAlignment = Alignment.CenterVertically) {
            TradeSegment(
                options = listOf("—", "LONG", "SHORT"),
                selected = lote,
                modifier = Modifier.width(118.dp),
                height = 24.dp,
                onSelect = { lote = it }
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = cuenta,
                color = if (cuenta.startsWith("Revisa") || cuenta.startsWith("Esperando")) {
                    TextGray
                } else {
                    Color.White
                },
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            BotonLado(
                texto = "Compra LONG",
                color = AppGreen,
                contenido = Color.Black,
                enabled = listo && !busy,
                modifier = Modifier.weight(1f),
                onClick = {
                    enviar(card, "LONG", apalancamiento, tamano, tp, sl, margen, modo, limite, precio, onSubmit, onError)
                }
            )
            BotonLado(
                texto = "Venta SHORT",
                color = AppRed,
                contenido = Color.White,
                enabled = listo && !busy,
                modifier = Modifier.weight(1f),
                onClick = {
                    enviar(card, "SHORT", apalancamiento, tamano, tp, sl, margen, modo, limite, precio, onSubmit, onError)
                }
            )
        }
    }
}

// Valida y entrega el formulario. (V) docs/TRADE_DESK.md §4
private fun enviar(
    card: TradeCardState,
    side: String,
    apalancamiento: String,
    tamano: String,
    tp: String,
    sl: String,
    margen: String,
    modo: String,
    limite: Boolean,
    precio: String,
    onSubmit: (String, CardForm) -> Unit,
    onError: (String) -> Unit
) {
    val form = formActual(card, apalancamiento, tamano, tp, sl, margen, modo, limite, precio)
    if (form == null) {
        onError(DATOS_INVALIDOS)
        return
    }
    onSubmit(side, form)
}

// El formulario ya parseado, o null si falta algo (lo usan el envio y el lote).
private fun formActual(
    card: TradeCardState,
    apalancamiento: String,
    tamano: String,
    tp: String,
    sl: String,
    margen: String,
    modo: String,
    limite: Boolean,
    precio: String
): CardForm? {
    val precioLimite = if (limite) TradeForms.parseNumber(precio) else null
    if (limite && (precioLimite == null || precioLimite <= 0.0)) return null
    return TradeForms.cardForm(
        symbol = card.card.symbol,
        leverage = apalancamiento,
        size = tamano,
        tp = tp,
        sl = sl,
        marginMode = margen,
        sizeMode = modo,
        limit = precioLimite
    )
}

// El aviso de datos invalidos: el titulo y el detalle, como en el escritorio.
// (V) docs/TRADE_DESK.md §4
private const val DATOS_INVALIDOS =
    "Datos invalidos\nRevisa el apalancamiento y el tamaño: deben ser numeros positivos, " +
        "y TP/SL vacios o numericos."

// Lo que se envia: cantidad en la unidad del broker y nocional. Si falta algo,
// el motivo en una linea.
private fun cuenta(
    card: TradeCardState,
    apalancamiento: String,
    tamano: String,
    modo: String,
    limite: Boolean,
    precio: String
): String {
    val broker = card.card.exchange
    if (broker.isEmpty()) return "Elige un broker para operar"
    val contrato = card.contract ?: return "Verificando contrato de futuros."
    val lev = TradeForms.parseNumber(apalancamiento) ?: return "Revisa el apalancamiento y el tamaño."
    val size = TradeForms.parseNumber(tamano) ?: return "Revisa el apalancamiento y el tamaño."
    if (lev < 1 || size <= 0.0) return "Revisa el apalancamiento y el tamaño."
    val notional = if (modo == "Margen") size * lev else size
    val px = if (limite) {
        TradeForms.parseNumber(precio) ?: return "Escribe el precio limite."
    } else {
        card.price
    }
    if (px <= 0.0) return "Esperando precio del broker."
    val cantidad = try {
        if (broker == TradeBrokers.MEXC) {
            TradeSizing.mexcVol(contrato, notional, px)
        } else {
            TradeSizing.qty(
                if (broker == TradeBrokers.BITUNIX) contrato.qtyStep else contrato.minQty,
                8,
                notional,
                px
            )
        }
    } catch (e: TradeSizing.TooSmall) {
        return e.message.orEmpty()
    }
    val unidad = if (broker == TradeBrokers.MEXC) "contratos" else contrato.baseCoin
    return "${TradeFormat.qty(cantidad)} $unidad · ${TradeFormat.usdt(notional)} USDT"
}

// Una etiqueta chica, en la misma linea del campo: ahorra la fila del label.
@Composable
private fun Etiqueta(text: String) {
    Text(
        text = text,
        color = TextGray,
        fontSize = 10.sp,
        maxLines = 1,
        modifier = Modifier.padding(end = 6.dp)
    )
}

// Un control segmentado: un solo contenedor, celdas iguales, la elegida en
// dorado tenue. Es el mismo lenguaje para apalancamiento, margen, modo y tipo,
// y siempre ocupa todo el ancho que le den.
@Composable
private fun TradeSegment(
    options: List<String>,
    selected: String?,
    modifier: Modifier = Modifier,
    height: Dp = 26.dp,
    fontSize: androidx.compose.ui.unit.TextUnit = 10.sp,
    onSelect: (String) -> Unit
) {
    Row(
        modifier = modifier
            .height(height)
            .clip(RoundedCornerShape(8.dp))
            .background(InputBg)
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        options.forEach { label ->
            val activo = label == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (activo) AppGold.copy(alpha = 0.20f) else Color.Transparent)
                    .clickable(role = androidx.compose.ui.semantics.Role.Button) { onSelect(label) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    color = if (activo) AppGold else TextGray,
                    fontSize = fontSize,
                    fontWeight = if (activo) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

// El boton de lado: 40 dp (el minimo de Material para un boton) y texto de 12.
@Composable
private fun BotonLado(
    texto: String,
    color: Color,
    contenido: Color,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = contenido),
        shape = RoundedCornerShape(8.dp),
        contentPadding = PaddingValues(horizontal = 4.dp),
        modifier = modifier.height(40.dp)
    ) {
        Text(texto, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}
