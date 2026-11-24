package com.defitracker.app.tradedesk.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.TradeForms
import com.defitracker.app.tradedesk.domain.TradeSizing
import com.defitracker.app.tradedesk.domain.TradeSymbols
import com.defitracker.app.tradedesk.domain.model.CardForm
import com.defitracker.app.tradedesk.domain.model.MarketContract
import com.defitracker.app.presentation.crypto_detail.formatPriceForChart
import com.defitracker.app.tradedesk.ui.TradeConfirmDialog
import com.defitracker.app.ui.theme.AppGold
import com.defitracker.app.ui.theme.AppGreen
import com.defitracker.app.ui.theme.AppRed
import com.defitracker.app.ui.theme.InputBg
import com.defitracker.app.ui.theme.SheetBg
import com.defitracker.app.ui.theme.TextGray
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickOrderSheet(
    symbol: String,
    price: Double,
    viewModel: TradeViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("quick_order", 0) }
    val brokers = listOf(TradeBrokers.MEXC, TradeBrokers.BITUNIX, TradeBrokers.BINGX)
    var broker by rememberSaveable { mutableStateOf(prefs.getString("broker", TradeBrokers.MEXC) ?: TradeBrokers.MEXC) }
    var leverage by rememberSaveable { mutableStateOf(prefs.getString("leverage", "10") ?: "10") }
    var margin by rememberSaveable { mutableStateOf(prefs.getString("margin", "10") ?: "10") }
    var confirm by remember { mutableStateOf<Pair<String, CardForm>?>(null) }
    val busy by viewModel.busyClaves.collectAsState()
    val dryRun by viewModel.state.dryRun.collectAsState()
    val focus = LocalFocusManager.current
    val connected = viewModel.connected(broker)
    val available = viewModel.isAvailable(broker, symbol)
    val contract = viewModel.market(broker, symbol)
    val brokerSymbol = when (broker) {
        TradeBrokers.MEXC -> TradeSymbols.mexc(symbol)
        TradeBrokers.BITUNIX -> TradeSymbols.bitunix(symbol)
        else -> TradeSymbols.bingx(symbol)
    }
    val marginValue = TradeForms.parseNumber(margin) ?: 0.0
    val levValue = TradeForms.parseNumber(leverage)?.toInt() ?: 0
    val leverageAllowed = contract?.maxLeverage?.let { it <= 0 || levValue <= it } ?: false
    val notional = marginValue * levValue
    val quantity = remember(broker, contract, notional, price) {
        quantityPreview(broker, contract, notional, price)
    }
    val busyKey = "apertura|$broker|$brokerSymbol"
    val isBusy = busyKey in busy
    val form = remember(broker, brokerSymbol, leverage, margin, contract, price) {
        TradeForms.cardForm(
            symbol = brokerSymbol,
            leverage = leverage,
            size = margin,
            tp = "",
            sl = "",
            marginMode = "Aislado",
            sizeMode = "Margen",
            limit = null
        )
    }
    fun makeOrderForm(): CardForm? = form?.takeIf {
        quantity.isNotBlank() && quantity != "—" && price > 0.0 && contract != null && leverageAllowed
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = SheetBg,
        contentColor = androidx.compose.ui.graphics.Color.White,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Orden rápida · ${TradeSymbols.display(symbol)}", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(if (dryRun) "DRY-RUN" else "REAL",
                    color = if (dryRun) AppGold else AppRed,
                    fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                brokers.forEach { option ->
                    val keyOk = viewModel.connected(option)
                    val pairOk = viewModel.isAvailable(option, symbol)
                    val enabled = keyOk && pairOk
                    Column(
                        Modifier.weight(1f).background(if (broker == option) AppGold.copy(alpha = .16f) else InputBg, RoundedCornerShape(8.dp))
                            .clickable(enabled = enabled) { broker = option; prefs.edit().putString("broker", option).apply() }
                            .padding(horizontal = 6.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(TradeBrokers.title(option), color = if (enabled) androidx.compose.ui.graphics.Color.White else TextGray, fontSize = 11.sp, maxLines = 1)
                        if (!enabled) Text(if (!keyOk) "Falta la key" else "No disponible", color = TextGray, fontSize = 8.sp, maxLines = 1)
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                QuickNumberField("Apalancamiento", leverage, { leverage = it; prefs.edit().putString("leverage", it).apply() }, Modifier.weight(1f), "x")
                QuickNumberField("Margen USDT", margin, { margin = it; prefs.edit().putString("margin", it).apply() }, Modifier.weight(1.3f), "USDT")
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("5", "10", "20").forEach { value ->
                    FilterChip(selected = leverage == value, onClick = { leverage = value; prefs.edit().putString("leverage", value).apply() }, label = { Text("${value}x", fontSize = 10.sp) })
                }
                Spacer(Modifier.weight(1f))
                Text("${quantity.ifBlank { "—" }} ${quantityUnit(broker, contract)} · ${formatUsdt(notional)} USDT", color = TextGray, fontSize = 10.sp, modifier = Modifier.align(Alignment.CenterVertically))
            }
            Text("Precio de referencia: ${formatPriceForChart(price)} · aislado", color = TextGray, fontSize = 10.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { makeOrderForm()?.let { confirm = "LONG" to it } },
                    enabled = !isBusy && connected && available && makeOrderForm() != null,
                    modifier = Modifier.weight(1f).height(42.dp), colors = ButtonDefaults.buttonColors(containerColor = AppGreen),
                    shape = RoundedCornerShape(8.dp), contentPadding = PaddingValues(0.dp)
                ) { Text("LONG", fontWeight = FontWeight.Bold) }
                Button(
                    onClick = { makeOrderForm()?.let { confirm = "SHORT" to it } },
                    enabled = !isBusy && connected && available && makeOrderForm() != null,
                    modifier = Modifier.weight(1f).height(42.dp), colors = ButtonDefaults.buttonColors(containerColor = AppRed),
                    shape = RoundedCornerShape(8.dp), contentPadding = PaddingValues(0.dp)
                ) { Text("SHORT", fontWeight = FontWeight.Bold) }
            }
            if (isBusy) Text("Enviando…", color = AppGold, fontSize = 10.sp)
            Spacer(Modifier.height(4.dp))
        }
    }
    confirm?.let { (side, orderForm) ->
        val qtyLabel = quantity
        TradeConfirmDialog(
            title = "Confirmar ${side.lowercase(Locale.US)}",
            rows = listOf(
                "Broker" to TradeBrokers.title(broker), "Par" to brokerSymbol, "Lado" to side,
                "Apalancamiento" to "${orderForm.lev}x", "Margen" to "${formatUsdt(orderForm.size)} USDT",
                "Nocional" to "${formatUsdt(orderForm.notional)} USDT", "Cantidad" to "$qtyLabel ${quantityUnit(broker, contract)}"
            ),
            warning = if (dryRun) "DRY-RUN: se simula, no se envía al broker." else "ESTO ES REAL: la orden se enviará al broker.",
            okLabel = "Confirmar orden",
            danger = !dryRun,
            onConfirm = {
                confirm = null
                focus.clearFocus()
                onDismiss()
                viewModel.openMarket(broker, brokerSymbol, orderForm, side)
            },
            onDismiss = { confirm = null }
        )
    }
}

@Composable
private fun QuickNumberField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier, suffix: String) {
    Column(modifier) {
        Text(label, color = TextGray, fontSize = 9.sp)
        OutlinedTextField(
            value = value, onValueChange = onChange, singleLine = true,
            suffix = { Text(suffix, color = TextGray, fontSize = 10.sp) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {}),
            modifier = Modifier.fillMaxWidth().height(52.dp),
            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 14.sp),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = AppGold, unfocusedBorderColor = TextGray, focusedContainerColor = InputBg, unfocusedContainerColor = InputBg)
        )
    }
}

private fun quantityPreview(broker: String, contract: MarketContract?, notional: Double, price: Double): String {
    if (contract == null || notional <= 0.0 || price <= 0.0) return "—"
    return try {
        val qty = if (broker == TradeBrokers.MEXC) TradeSizing.mexcVol(contract, notional, price)
        else {
            val step = if (broker == TradeBrokers.BITUNIX) contract.qtyStep else contract.minQty
            val decimals = if (broker == TradeBrokers.BITUNIX) contract.qtyPrecision else 8
            TradeSizing.qty(step, decimals, notional, price)
        }
        if (qty <= 0.0 || !TradeForms.orderMeetsMinimum(qty, price, broker, contract)) return "—"
        TradeSizing.decimalText(qty, if (broker == TradeBrokers.MEXC) contract.volScale else 8)
    } catch (_: Exception) { "—" }
}

private fun quantityUnit(broker: String, contract: MarketContract?): String = when (broker) {
    TradeBrokers.MEXC -> "contratos"
    else -> contract?.baseCoin?.ifBlank { "monedas" } ?: "monedas"
}

private fun formatUsdt(value: Double): String = String.format(Locale.US, "%,.2f", value)
