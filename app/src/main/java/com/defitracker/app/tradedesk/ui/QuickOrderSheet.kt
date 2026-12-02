package com.defitracker.app.tradedesk.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.defitracker.app.presentation.components.PillGrid
import com.defitracker.app.presentation.components.PillOption
import com.defitracker.app.core.formatPriceForChart
import com.defitracker.app.tradedesk.controller.TradeBatchController
import com.defitracker.app.tradedesk.domain.QuickOrderForms
import com.defitracker.app.tradedesk.domain.QuickOrderItem
import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.TradeFormat
import com.defitracker.app.tradedesk.domain.TradeForms
import com.defitracker.app.tradedesk.domain.TradeSizing
import com.defitracker.app.tradedesk.domain.TradeSymbols
import com.defitracker.app.tradedesk.domain.model.MarketContract
import com.defitracker.app.tradedesk.session.TradeBusyKeys
import com.defitracker.app.ui.theme.AppGold
import com.defitracker.app.ui.theme.AppGreen
import com.defitracker.app.ui.theme.AppRed
import com.defitracker.app.ui.theme.InputBg
import com.defitracker.app.ui.theme.SheetBg
import com.defitracker.app.ui.theme.TextGray
import kotlinx.coroutines.launch
import java.util.Locale

// La pantalla de detalle no necesita saber cómo se navega a la mesa.
val LocalOpenTradeDesk = compositionLocalOf<() -> Unit> { {} }

// Vista previa de un broker: cuanto se manda y si se puede.
private data class QuickPreview(
    val quantity: String,
    val unit: String,
    val ok: Boolean,
    val nota: String
)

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
    val brokers = TradeBrokers.ALL
    // solo entran los brokers con key y con el par disponible
    val disponibles = brokers.filter { viewModel.connected(it) && viewModel.isAvailable(it, symbol) }
    var selected by remember {
        val guardados = prefs.getString("brokers", "")!!.split(",").filter { it.isNotBlank() }
        val inicial = guardados.filter { it in disponibles }
        mutableStateOf(if (inicial.isEmpty()) disponibles.take(1).toSet() else inicial.toSet())
    }
    var leverage by rememberSaveable { mutableStateOf(savedNumber(prefs, "leverage", "10")) }
    var margin by rememberSaveable { mutableStateOf(savedNumber(prefs, "margin", "10")) }
    var marginMode by rememberSaveable {
        mutableStateOf(
            prefs.getString("margin_mode", "Aislado")
                ?.takeIf { it == "Aislado" || it == "Cruzado" } ?: "Aislado"
        )
    }
    var tipo by rememberSaveable { mutableStateOf("Mercado") }
    var limitText by rememberSaveable { mutableStateOf("") }
    var confirm by remember { mutableStateOf<Pair<String, List<QuickOrderItem>>?>(null) }
    var realConfirm by remember { mutableStateOf(false) }
    val busy by viewModel.busyClaves.collectAsStateWithLifecycle()
    val dryRun by viewModel.state.dryRun.collectAsStateWithLifecycle()
    val focus = LocalFocusManager.current
    val onOpenTradeDesk = LocalOpenTradeDesk.current
    val scope = rememberCoroutineScope()
    // modo vigente por broker: solo para la confirmacion (lectura)
    var modosVigentes by remember { mutableStateOf<Map<String, String?>>(emptyMap()) }
    var consultandoModo by remember { mutableStateOf(false) }
    // modo propio por broker: pisa al compartido solo para ese broker
    var modosPorBroker by remember { mutableStateOf<Map<String, String>>(emptyMap()) }

    val selectedOrder = brokers.filter { it in selected }
    val marginValue = TradeForms.parseNumber(margin) ?: 0.0
    val levValue = TradeForms.parseNumber(leverage)?.toInt() ?: 0
    val notional = marginValue * levValue
    val limitValue = TradeForms.parseNumber(limitText) ?: 0.0
    // en limite manda el precio del campo; en mercado, el de referencia
    val orderPrice = if (tipo == "Límite") limitValue else price
    // el modo elegido se aplica en los tres: MEXC lo lleva en la orden y
    // Bitunix/BingX lo cambian en la cuenta antes de abrir (si difiere)
    val marginModeEditable = selectedOrder.isNotEmpty()

    // una linea por broker: cuanto sale y si se puede mandar
    val previews = selectedOrder.associateWith { broker ->
        val contract = viewModel.market(broker, symbol)
        val levOk = contract?.maxLeverage?.let { it <= 0 || levValue <= it } ?: false
        val qty = quantityPreview(broker, contract, notional, orderPrice)
        val nota = when {
            !viewModel.connected(broker) -> "Falta la key"
            !viewModel.isAvailable(broker, symbol) -> "No disponible"
            contract == null -> "Sin contrato"
            !levOk -> "Máximo ${contract.maxLeverage}x"
            qty.isBlank() || qty == "—" -> "Cantidad bajo el mínimo"
            else -> ""
        }
        QuickPreview(
            quantity = qty,
            unit = quantityUnit(broker, contract),
            ok = nota.isEmpty(),
            nota = nota
        )
    }
    val puedeEnviar = selectedOrder.isNotEmpty() &&
        previews.values.all { it.ok } &&
        orderPrice > 0.0 && marginValue > 0.0 && levValue >= 1
    val isBusy = TradeBusyKeys.LOTE in busy

    fun buildItems(side: String): List<QuickOrderItem> = QuickOrderForms.items(
        brokers = selectedOrder,
        symbol = symbol,
        side = side,
        leverage = leverage,
        margin = margin,
        marginMode = marginMode,
        limitPrice = if (tipo == "Límite") limitValue else null,
        marginModeByBroker = modosPorBroker
    )

    // modo efectivo de un broker: su override, o el compartido
    fun modoEfectivo(broker: String): String = modosPorBroker[broker] ?: marginMode

    // Abre la confirmacion y, si es REAL, lee el modo vigente de cada broker
    // para decir si el lote va a cambiarlo. En DRY-RUN no se toca la cuenta.
    fun confirmar(side: String) {
        buildItems(side).takeIf { it.isNotEmpty() }?.let { items ->
            confirm = side to items
            modosVigentes = emptyMap()
            consultandoModo = !dryRun
            if (!dryRun) {
                scope.launch {
                    modosVigentes = leerModosVigentes(viewModel, items)
                    consultandoModo = false
                }
            }
        }
    }

    fun modoDe(broker: String): String {
        val modo = modoEfectivo(broker)
        if (broker == TradeBrokers.MEXC) return "$modo (en la orden)"
        if (dryRun) return "$modo (simulado, no toca la cuenta)"
        if (consultandoModo) return "$modo (consultando modo vigente…)"
        return when (val actual = modosVigentes[broker]) {
            null -> "$modo (no se pudo leer el vigente)"
            modo -> "$modo (sin cambio)"
            else -> "$modo (cambia desde $actual)"
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = SheetBg,
        contentColor = Color.White,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // cabecera: titulo y DRY-RUN (dorado) / REAL (rojo)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Orden rápida · ${TradeSymbols.display(symbol)}", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                DryRunToggle(dryRun) { on ->
                    if (on) viewModel.setDryRun(true) else realConfirm = true
                }
            }
            // enlace a la mesa y precio de referencia
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Órdenes y posiciones →",
                    color = TextGray,
                    fontSize = 11.sp,
                    modifier = Modifier.clickable {
                        focus.clearFocus()
                        onDismiss()
                        onOpenTradeDesk()
                    }
                )
                Text("Ref. ${formatPriceForChart(price)}", color = TextGray, fontSize = 11.sp)
            }
            // brokers: multi-seleccion, el mismo margen y apalancamiento para todos
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                brokers.forEach { option ->
                    val enabled = option in disponibles
                    val activo = option in selected
                    Column(
                        Modifier.weight(1f)
                            .background(if (activo) AppGold.copy(alpha = .16f) else InputBg, RoundedCornerShape(8.dp))
                            .clickable {
                                val nuevo = if (activo) selected - option else if (enabled) selected + option else selected
                                selected = nuevo
                                prefs.edit().putString("brokers", nuevo.joinToString(",")).apply()
                            }
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(TradeBrokers.title(option), color = if (enabled) Color.White else TextGray, fontSize = 11.sp, maxLines = 1)
                        if (!enabled) {
                            Text(
                                if (!viewModel.connected(option)) "Falta la key" else "No disponible",
                                color = TextGray, fontSize = 8.sp, maxLines = 1
                            )
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                QuickNumberField("Apalancamiento", leverage, { leverage = it; prefs.edit().putString("leverage", it).apply() }, Modifier.weight(1f), "x")
                QuickNumberField("Margen USDT", margin, { margin = it; prefs.edit().putString("margin", it).apply() }, Modifier.weight(1.3f), "USDT")
            }
            // modo de margen y tipo de orden
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Margen", color = TextGray, fontSize = 9.sp)
                    PillGrid(
                        listOf(
                            PillOption("Aislado", marginMode == "Aislado", {
                                marginMode = "Aislado"; prefs.edit().putString("margin_mode", "Aislado").apply()
                            }, marginModeEditable),
                            PillOption("Cruzado", marginMode == "Cruzado", {
                                marginMode = "Cruzado"; prefs.edit().putString("margin_mode", "Cruzado").apply()
                            }, marginModeEditable)
                        ),
                        columns = 2,
                        activeBg = AppGold.copy(alpha = 0.18f)
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text("Tipo", color = TextGray, fontSize = 9.sp)
                    PillGrid(
                        listOf(
                            PillOption("Mercado", tipo == "Mercado", { tipo = "Mercado" }),
                            PillOption("Límite", tipo == "Límite", {
                                tipo = "Límite"
                                if (limitText.isBlank()) limitText = plainPrice(price)
                            })
                        ),
                        columns = 2,
                        activeBg = AppGold.copy(alpha = 0.18f)
                    )
                }
            }
            if (tipo == "Límite") {
                QuickNumberField("Precio límite", limitText, { limitText = it }, Modifier.fillMaxWidth(), "")
            }
            // una linea por broker: cuanto sale y su modo propio. Cada cuenta de broker
            // puede estar en otro modo: el chip pisa al compartido solo para ese
            // broker y el lote lo deja vigente antes de abrir.
            selectedOrder.forEach { broker ->
                val p = previews[broker]
                val cantidad = p?.quantity ?: "—"
                val unidad = p?.unit ?: ""
                val nota = p?.nota.orEmpty()
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        "${TradeBrokers.title(broker)} · $cantidad $unidad · ${TradeFormat.usdt(notional)} USDT" +
                            if (nota.isEmpty()) "" else " · $nota",
                        color = if (p?.ok == true) TextGray else AppRed,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    QuickModeChip(
                        modo = modoEfectivo(broker),
                        enabled = marginModeEditable,
                        onToggle = {
                            modosPorBroker = modosPorBroker + (
                                broker to if (modoEfectivo(broker) == "Aislado") "Cruzado" else "Aislado"
                                )
                        }
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { confirmar("LONG") },
                    enabled = puedeEnviar && !isBusy,
                    modifier = Modifier.weight(1f).height(40.dp), colors = ButtonDefaults.buttonColors(containerColor = AppGreen),
                    shape = RoundedCornerShape(8.dp), contentPadding = PaddingValues(0.dp)
                ) { Text("LONG", fontWeight = FontWeight.Bold) }
                Button(
                    onClick = { confirmar("SHORT") },
                    enabled = puedeEnviar && !isBusy,
                    modifier = Modifier.weight(1f).height(40.dp), colors = ButtonDefaults.buttonColors(containerColor = AppRed),
                    shape = RoundedCornerShape(8.dp), contentPadding = PaddingValues(0.dp)
                ) { Text("SHORT", fontWeight = FontWeight.Bold) }
            }
            if (isBusy) Text("Enviando…", color = AppGold, fontSize = 10.sp)
            Spacer(Modifier.height(4.dp))
        }
    }
    confirm?.let { (side, items) ->
        TradeConfirmDialog(
            title = "Confirmar ${side.lowercase(Locale.US)}",
            rows = buildList {
                add("Par" to TradeSymbols.display(symbol))
                add("Lado" to side)
                add("Margen" to "${TradeFormat.usdt(marginValue)} USDT · ${levValue}x")
                add("Tipo" to if (tipo == "Límite") "Límite · ${plainPrice(orderPrice)}" else "Mercado")
                // liquidacion estimada: el cruzado depende del saldo de la cuenta
                val liq = TradeSizing.liquidation(
                    entry = orderPrice,
                    long = side == "LONG",
                    leverage = levValue,
                    crossed = marginMode == "Cruzado"
                )
                add(
                    "Liquidación" to if (liq != null) "${TradeFormat.price(liq)} (estimado, aislado)"
                    else "— (cruzado: depende de tu saldo)"
                )
                items.forEach { item ->
                    val p = previews[item.exchange]
                    val cantidad = p?.quantity ?: "—"
                    val unidad = p?.unit ?: ""
                    add(
                        TradeBrokers.title(item.exchange) to
                            "${item.symbol} · $cantidad $unidad · ${modoDe(item.exchange)}" +
                            // liquidacion de ESE broker: cada uno puede publicar su
                            // propia tasa de mantenimiento en el catalogo
                            (TradeSizing.liquidation(
                                entry = orderPrice,
                                long = side == "LONG",
                                leverage = levValue,
                                crossed = modoEfectivo(item.exchange) == "Cruzado",
                                mmr = TradeSizing.mmrFor(viewModel.market(item.exchange, item.symbol))
                            )?.let { " · Liq. ${TradeFormat.price(it)}" } ?: " · Liq. —")
                    )
                }
            },
            warning = if (dryRun) "DRY-RUN: se simula, no se envía al broker." else "ESTO ES REAL: la orden se enviará al broker.",
            okLabel = "Confirmar orden",
            danger = !dryRun,
            onConfirm = {
                confirm = null
                focus.clearFocus()
                onDismiss()
                // el lote ya serializa las escrituras por broker y respeta el DRY-RUN
                viewModel.sendBatch(items.map {
                    TradeBatchController.Item(it.index, it.exchange, it.symbol, it.side, it.form)
                })
            },
            onDismiss = { confirm = null }
        )
    }
    // salir de DRY-RUN: ahi las ordenes se envian de verdad
    if (realConfirm) {
        TradeConfirmDialog(
            title = "REAL",
            rows = listOf("Modo" to "Las órdenes se envían al broker"),
            warning = "REAL — las órdenes se envían",
            okLabel = "REAL",
            danger = true,
            onConfirm = {
                viewModel.setDryRun(false)
                realConfirm = false
            },
            onDismiss = { realConfirm = false }
        )
    }
}

@Composable
private fun QuickNumberField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier, suffix: String) {
    Column(modifier) {
        Text(label, color = TextGray, fontSize = 9.sp)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // TradeInput: BasicTextField de 30 dp con texto blanco y cursor dorado.
            // OutlinedTextField media 56 dp y aca el numero salia invisible sobre InputBg
            TradeInput(
                value = value,
                onValueChange = onChange,
                modifier = Modifier.weight(1f),
                numeric = true,
                height = 30.dp
            )
            if (suffix.isNotEmpty()) {
                // el signo de multiplicacion de verdad: una "x" gris no se lee
                // como apalancamiento
                Text(
                    if (suffix == "x") "×" else suffix,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

// Chip de modo de margen de UN broker: un solo boton que dice el modo vigente
// y alterna Aislado/Cruzado al tocarlo. Ocupa una linea y no duplica el estado.
@Composable
private fun QuickModeChip(modo: String, enabled: Boolean, onToggle: () -> Unit) {
    val cruzado = modo == "Cruzado"
    Box(
        modifier = Modifier
            .height(24.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(
                if (cruzado) AppRed.copy(alpha = 0.16f) else AppGold.copy(alpha = 0.18f)
            )
            .clickable(enabled = enabled) { onToggle() }
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = modo,
            color = Color.White,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

// DRY-RUN/REAL compacto: el Switch de Material no baja de 48 dp y tapaba el titulo.
// Compartido: tambien lo usa el modal de cierre del chart.
@Composable
internal fun DryRunToggle(dryRun: Boolean, onToggle: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            if (dryRun) "DRY-RUN" else "REAL",
            color = if (dryRun) AppGold else AppRed,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
        Box(
            modifier = Modifier
                .size(width = 40.dp, height = 22.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(if (dryRun) AppGold.copy(alpha = 0.25f) else AppRed.copy(alpha = 0.25f))
                .toggleable(
                    value = dryRun,
                    onValueChange = { onToggle(it) }
                )
                .semantics { contentDescription = if (dryRun) "DRY-RUN activo" else "REAL" },
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .padding(2.dp)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(if (dryRun) AppGold else AppRed)
                    .align(if (dryRun) Alignment.CenterEnd else Alignment.CenterStart)
            )
        }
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

// Modo vigente de cada broker para la confirmacion. MEXC no tiene modo de
// cuenta (lo lleva la orden) y se omite.
private suspend fun leerModosVigentes(
    viewModel: TradeViewModel,
    items: List<QuickOrderItem>
): Map<String, String?> {
    val out = mutableMapOf<String, String?>()
    for (item in items.distinctBy { it.exchange }) {
        if (item.exchange == TradeBrokers.MEXC) continue
        out[item.exchange] = viewModel.marginMode(item.exchange, item.symbol)
    }
    return out
}

// valor guardado que sirve; si quedó vacío o ilegible, cae al default
private fun savedNumber(prefs: android.content.SharedPreferences, key: String, default: String): String =
    prefs.getString(key, default)?.takeIf { TradeForms.parseNumber(it) != null } ?: default

// precio sin separadores de miles: el campo lo tiene que poder parsear
private fun plainPrice(value: Double): String =
    String.format(Locale.US, "%.8f", value).trimEnd('0').trimEnd('.')
