package com.defitracker.app.tradedesk.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import com.defitracker.app.tradedesk.domain.TradeSymbols
import com.defitracker.app.tradedesk.domain.model.TradePosition
import com.defitracker.app.ui.theme.AppGold
import com.defitracker.app.ui.theme.AppGreen
import com.defitracker.app.ui.theme.AppRed
import com.defitracker.app.ui.theme.BrokerColors
import com.defitracker.app.ui.theme.InputBg
import com.defitracker.app.ui.theme.LineDiv
import com.defitracker.app.ui.theme.TextGray

// Piezas sueltas que usan varias pantallas de la mesa.

// Un mensaje de la franja de estado: texto y si es error.
data class TradeMessage(val text: String, val isError: Boolean = false)

// El punto de color del broker (verde = conectado, gris = sin claves).
@Composable
fun BrokerDot(title: String, connected: Boolean = true, size: Int = 8) {
    Box(
        modifier = Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(if (connected) BrokerColors.of(title) else LineDiv)
    )
}

// Etiqueta arriba, valor abajo: una celda de la ficha.
@Composable
fun TradeField(label: String, value: String, valueColor: Color = Color.White) {
    Row(
        modifier = Modifier.padding(vertical = 2.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(label, color = TextGray, fontSize = 11.sp, modifier = Modifier.width(112.dp))
        Text(
            value,
            color = valueColor,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// Desplegable de filtro: "Todos", MEXC, ... o los pares que hay.
@Composable
fun TradeFilter(
    label: String,
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(InputBg)
                .clickable { open = true }
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (selected.isEmpty()) "$label: Todos" else "$label: $selected",
                color = Color.White,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("Todos", fontSize = 13.sp) },
                onClick = {
                    open = false
                    onSelect("")
                }
            )
            options.forEach { opcion ->
                DropdownMenuItem(
                    text = { Text(opcion, fontSize = 13.sp) },
                    onClick = {
                        open = false
                        onSelect(opcion)
                    }
                )
            }
        }
    }
}

// Estado de un par en un broker: true disponible, false no disponible,
// null todavia verificando. (V) qt/ventana.py: estado_mercado
fun disponibilidad(
    availability: Map<String, Set<String>>,
    broker: String,
    symbol: String
): Boolean? {
    val pares = availability[broker] ?: return null
    return pares.contains(TradeSymbols.canonical(symbol))
}

// El texto que sigue al nombre del broker en los menus.
fun sufijoDisponibilidad(estado: Boolean?): String = when (estado) {
    true -> "(Disponible)"
    false -> "(No disponible)"
    null -> "(Verificando)"
}

// Titulo visible del broker.
fun brokerTitle(broker: String): String = TradeBrokers.title(broker)

// El color del PnL: verde si no es negativo, rojo si lo es.
fun pnlColor(value: Double): Color = if (value >= 0.0) AppGreen else AppRed

// La clave de una posicion: la misma posicion no se marca dos veces.
fun clavePosicion(posicion: TradePosition): String =
    "${posicion.exchange}|${posicion.symbol}|${posicion.positionId}"

// Un campo de una linea de 30 dp. El `OutlinedTextField` de Material mide 56 dp
// y trae label flotante: no entra ni en la tarjeta ni en los dialogos de la mesa.
@Composable
internal fun TradeInput(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    numeric: Boolean = false,
    placeholder: String = "",
    align: TextAlign = TextAlign.Start,
    height: Dp = 30.dp
) {
    Box(
        modifier = modifier
            .height(height)
            .clip(RoundedCornerShape(8.dp))
            .background(InputBg)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                textAlign = align
            ),
            keyboardOptions = KeyboardOptions(
                keyboardType = if (numeric) KeyboardType.Decimal else KeyboardType.Text
            ),
            cursorBrush = SolidColor(AppGold),
            modifier = Modifier.fillMaxWidth(),
            decorationBox = { inner ->
                if (value.isEmpty() && placeholder.isNotEmpty()) {
                    Text(
                        text = placeholder,
                        color = TextGray,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = align,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                inner()
            }
        )
    }
}
