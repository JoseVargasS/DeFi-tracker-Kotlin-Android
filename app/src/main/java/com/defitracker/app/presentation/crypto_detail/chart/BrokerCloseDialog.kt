package com.defitracker.app.presentation.crypto_detail.chart

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.TradeFormat
import com.defitracker.app.tradedesk.domain.TradeSymbols
import com.defitracker.app.tradedesk.domain.model.TradePosition
import com.defitracker.app.tradedesk.ui.DryRunToggle
import com.defitracker.app.tradedesk.ui.TradeDialog
import com.defitracker.app.ui.theme.AppGold
import com.defitracker.app.ui.theme.AppRed
import com.defitracker.app.ui.theme.TextGray

// Confirmacion del cierre pedido desde el chart. Todas las posiciones entran
// marcadas: el usuario desmarca la que no quiere cerrar y recien confirma.
// El interruptor de DRY-RUN vive aca: apagarlo aqui es lo unico que habilita el
// confirmar, y salir a buscarlo a la mesa para cerrar dos posiciones no tiene
// sentido (el modal ya es la confirmacion de la escritura real).
@Composable
internal fun BrokerCloseDialog(
    symbol: String,
    positions: List<TradePosition>,
    dryRun: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (List<TradePosition>) -> Unit,
    onDryRunChange: (Boolean) -> Unit
) {
    var marcadas by remember { mutableStateOf(positions.map { it.positionId }.toSet()) }
    val elegidas = positions.filter { it.positionId in marcadas }

    TradeDialog(
        title = "Cerrar · " + TradeSymbols.display(symbol),
        onDismiss = onDismiss,
        buttons = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar", color = TextGray, fontSize = 12.sp)
            }
            Button(
                onClick = { onConfirm(elegidas) },
                enabled = elegidas.isNotEmpty() && !dryRun,
                colors = ButtonDefaults.buttonColors(containerColor = AppRed),
                contentPadding = PaddingValues(horizontal = 14.dp)
            ) {
                Text("Confirmar", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 1.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Start
        ) {
            DryRunToggle(dryRun = dryRun, onToggle = onDryRunChange)
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (dryRun) "Desactívalo para poder cerrar" else "REAL: Confirmar envía al broker",
                color = if (dryRun) AppGold else AppRed,
                fontSize = 9.sp
            )
        }
        Spacer(Modifier.height(6.dp))
        positions.forEach { position ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 1.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Start
            ) {
                Checkbox(
                    checked = position.positionId in marcadas,
                    onCheckedChange = { on ->
                        marcadas = if (on) {
                            marcadas + position.positionId
                        } else {
                            marcadas - position.positionId
                        }
                    },
                    colors = CheckboxDefaults.colors(checkedColor = AppRed)
                )
                Text(
                    text = "${TradeBrokers.title(position.exchange)} · ${position.side} " +
                        TradeFormat.qty(position.qty),
                    color = TextGray,
                    fontSize = 11.sp
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Confirmar cierra a mercado por el volumen total",
            color = TextGray,
            fontSize = 9.sp
        )
    }
}