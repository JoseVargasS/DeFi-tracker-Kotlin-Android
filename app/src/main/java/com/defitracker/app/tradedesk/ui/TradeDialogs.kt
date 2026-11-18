package com.defitracker.app.tradedesk.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.TradeFormat
import com.defitracker.app.tradedesk.domain.TradePairs
import com.defitracker.app.tradedesk.domain.TradeSymbols
import com.defitracker.app.tradedesk.domain.model.MarketContract
import com.defitracker.app.ui.theme.AppGold
import com.defitracker.app.ui.theme.AppRed
import com.defitracker.app.ui.theme.InputBg
import com.defitracker.app.ui.theme.TextGray
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

// Los tres modales de la mesa: buscar par, panel de brokers y claves.
// (V) qt/search.py, qt/panel_brokers.py y qt/dialogs.py

// ------------------------------------------------------------- buscar par

@Composable
fun TradeSearchDialog(
    markets: Map<String, MarketContract>,
    availability: Map<String, Set<String>>,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val results = remember(markets, query) { TradePairs.filterMarkets(markets, query) }
    val focus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        runCatching { focus.requestFocus() }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Buscar par", color = Color.White, fontSize = 16.sp) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("BTC, ETH, SOL…", color = TextGray, fontSize = 13.sp) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focus)
                )
                Spacer(modifier = Modifier.padding(top = 6.dp))
                when {
                    markets.isEmpty() -> Text(
                        "cargando catálogo…",
                        color = TextGray,
                        fontSize = 12.sp
                    )
                    results.isEmpty() -> Text("sin resultados", color = TextGray, fontSize = 12.sp)
                    else -> LazyColumn(
                        modifier = Modifier.heightIn(max = 340.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        items(results, key = { it.symbol }) { contrato ->
                            SearchRow(
                                contrato = contrato,
                                estado = estadoPar(availability, contrato.symbol),
                                onPick = onPick
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}

@Composable
private fun SearchRow(contrato: MarketContract, estado: Boolean?, onPick: (String) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(InputBg, RoundedCornerShape(8.dp))
            .clickable { onPick(contrato.symbol) }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = TradeSymbols.display(contrato.symbol),
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
            if (contrato.displayName.isNotEmpty()) {
                Text(contrato.displayName, color = TextGray, fontSize = 10.sp)
            }
        }
        Text(
            text = sufijoDisponibilidad(estado),
            color = when (estado) {
                true -> AppGold
                false -> TextGray
                null -> TextGray
            },
            fontSize = 10.sp
        )
    }
}

// Un par esta disponible si algun broker lo admite; no disponible si todos
// lo rechazan; null mientras falte verificar alguno.
private fun estadoPar(availability: Map<String, Set<String>>, symbol: String): Boolean? {
    val estados = TradeBrokers.ALL.map { disponibilidad(availability, it, symbol) }
    return when {
        estados.any { it == true } -> true
        estados.all { it == false } -> false
        else -> null
    }
}

// ---------------------------------------------------------------- brokers

@Composable
fun BrokersDialog(
    balances: Map<String, Double>,
    connected: (String) -> Boolean,
    onKeys: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Brokers", color = Color.White, fontSize = 16.sp) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                TradeBrokers.ALL.forEach { broker ->
                    val ok = connected(broker)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BrokerDot(TradeBrokers.title(broker), connected = ok)
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                TradeBrokers.title(broker),
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                if (ok) "Conectado" else "Sin claves",
                                color = if (ok) AppGold else TextGray,
                                fontSize = 10.sp
                            )
                        }
                        if (ok) {
                            Text(
                                "${TradeFormat.usdt(balances[broker] ?: 0.0)} USDT",
                                color = Color.White,
                                fontSize = 12.sp
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        TextButton(onClick = { onKeys(broker) }) {
                            Text("Cambiar", color = AppGold, fontSize = 12.sp)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Cerrar") }
        }
    )
}

// ------------------------------------------------------------------ claves

@Composable
fun KeyDialog(
    broker: String,
    onSave: suspend (String, String) -> Result<Unit>,
    onDone: (Boolean) -> Unit
) {
    var key by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val title = TradeBrokers.title(broker)

    AlertDialog(
        onDismissRequest = { if (!busy) onDone(false) },
        title = { Text("Conectar $title", color = Color.White, fontSize = 16.sp) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    label = { Text("API key") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.padding(top = 4.dp))
                OutlinedTextField(
                    value = secret,
                    onValueChange = { secret = it },
                    label = { Text("Secret") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )
                if (error != null) {
                    Text(
                        text = error.orEmpty(),
                        color = AppRed,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                Text(
                    "La clave se guarda cifrada en el teléfono y se prueba al conectar.",
                    color = TextGray,
                    fontSize = 10.sp,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && key.isNotBlank() && secret.isNotBlank(),
                onClick = {
                    if (busy) return@TextButton
                    busy = true
                    error = null
                    scope.launch {
                        val result = try {
                            onSave(key, secret)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Result.failure(e)
                        }
                        busy = false
                        if (result.isSuccess) {
                            onDone(true)
                        } else {
                            error = result.exceptionOrNull()?.message ?: "no se pudo conectar"
                        }
                    }
                }
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.width(16.dp),
                        color = AppGold,
                        strokeWidth = 2.dp
                    )
                } else {
                    Text("Conectar $title", color = AppGold, fontSize = 12.sp)
                }
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = { onDone(false) }) { Text("Cancelar") }
        }
    )
}
