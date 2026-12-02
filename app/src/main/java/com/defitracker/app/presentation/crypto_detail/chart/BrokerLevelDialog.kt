package com.defitracker.app.presentation.crypto_detail.chart

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.TradeFormat
import com.defitracker.app.tradedesk.domain.TradeSymbols
import com.defitracker.app.tradedesk.domain.TradeTpsl
import com.defitracker.app.tradedesk.domain.model.TradePosition
import com.defitracker.app.tradedesk.ui.TradeDialog
import com.defitracker.app.tradedesk.ui.TradeViewModel
import com.defitracker.app.ui.theme.AppGold
import com.defitracker.app.ui.theme.AppRed
import com.defitracker.app.ui.theme.TextGray

// Lo que el chart pide confirmar. Un renglon por broker: el usuario ve exactamente a quien
// le llega el cambio antes de mandarlo.
internal data class BrokerLevelIntent(
    val kind: String,          // TP | SL | BE | TP_DEL | SL_DEL
    val price: Double,
    val symbol: String,
    val positions: List<TradePosition>,
    val lines: List<String>,
    val confirmable: Boolean   // BE sin ningun broker viable = false
)

// Arma el modal a partir del grupo tocado en el chart. null = el grupo ya no existe
// (la posicion se cerro entre el dibujo y el toque).
internal fun brokerLevelIntentFor(
    groupKey: String,
    kind: String,
    price: Double,
    positions: List<TradePosition>
): BrokerLevelIntent? {
    val partes = groupKey.split('|')
    if (partes.size != 2) return null
    val grupo = positions.filter {
        TradeSymbols.canonical(it.symbol) == partes[0] && it.side.uppercase() == partes[1]
    }
    if (grupo.isEmpty()) return null

    val lines: List<String>
    var confirmable = true
    when (kind) {
        "BE" -> {
            lines = grupo.map { position ->
                val be = TradeTpsl.beAvailable(position)
                val texto = be?.let { "BE ${TradeFormat.priceExact(it.price, position.priceScale)}" }
                    ?: "sin BE (el precio no lo pasó)"
                "${TradeBrokers.title(position.exchange)} · $texto"
            }
            confirmable = grupo.any { TradeTpsl.beAvailable(it) != null }
        }
        "TP_DEL" -> lines = grupo.map { "${TradeBrokers.title(it.exchange)} · borrar el TP" }
        "SL_DEL" -> lines = grupo.map { "${TradeBrokers.title(it.exchange)} · borrar el SL" }
        else -> lines = grupo.map {
            "${TradeBrokers.title(it.exchange)} · $kind ${TradeFormat.priceExact(price, it.priceScale)}"
        }
    }
    return BrokerLevelIntent(
        kind = kind,
        price = price,
        symbol = grupo.first().symbol,
        positions = grupo,
        lines = lines,
        confirmable = confirmable
    )
}

// Unica salida de escritura del overlay. TP/SL/BE pasan aunque DRY-RUN este prendido:
// son gestion de riesgo, no exposicion nueva.
internal fun applyBrokerLevel(
    intent: BrokerLevelIntent,
    viewModel: TradeViewModel,
    stage: (TradePosition, String, Double) -> Unit
) {
    when (intent.kind) {
        // breakEvenAll y no un forEach de breakEven: cada uno toma su propia clave de
        // TradeBusy y el segundo se descartaria sin avisar.
        "BE" -> {
            viewModel.breakEvenAll(intent.positions.filter { TradeTpsl.beAvailable(it) != null })
            intent.positions.forEach { position ->
                TradeTpsl.beAvailable(position)?.let { stage(position, "SL", it.price) }
            }
        }
        "TP_DEL" -> intent.positions.forEach {
            viewModel.applyTpsl(it, null, it.sl.takeIf { sl -> sl > 0.0 })
            stage(it, "TP", 0.0)
        }
        "SL_DEL" -> intent.positions.forEach {
            viewModel.applyTpsl(it, it.tp.takeIf { tp -> tp > 0.0 }, null)
            stage(it, "SL", 0.0)
        }
        "TP" -> intent.positions.forEach {
            viewModel.applyTpsl(it, intent.price, it.sl.takeIf { sl -> sl > 0.0 })
            stage(it, "TP", intent.price)
        }
        "SL" -> intent.positions.forEach {
            viewModel.applyTpsl(it, it.tp.takeIf { tp -> tp > 0.0 }, intent.price)
            stage(it, "SL", intent.price)
        }
    }
}

@Composable
internal fun BrokerLevelDialog(
    intent: BrokerLevelIntent,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val titulo = when (intent.kind) {
        "BE" -> "BE"
        "TP_DEL" -> "Borrar TP"
        "SL_DEL" -> "Borrar SL"
        else -> intent.kind
    } + " · " + TradeSymbols.display(intent.symbol)

    TradeDialog(
        title = titulo,
        onDismiss = onDismiss,
        buttons = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar", color = TextGray, fontSize = 12.sp)
            }
            Button(
                onClick = onConfirm,
                enabled = intent.confirmable,
                colors = ButtonDefaults.buttonColors(containerColor = AppRed),
                contentPadding = PaddingValues(horizontal = 14.dp)
            ) {
                Text("Confirmar", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    ) {
        intent.lines.forEach { linea ->
            Text(linea, color = AppGold, fontSize = 11.sp, maxLines = 1)
        }
        Spacer(Modifier.height(6.dp))
        Text("Se envía al broker incluso con DRY-RUN", color = TextGray, fontSize = 9.sp)
    }
}
