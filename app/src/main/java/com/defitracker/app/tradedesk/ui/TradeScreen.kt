package com.defitracker.app.tradedesk.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.defitracker.app.tradedesk.controller.TradeBatchController
import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.TradeFormat
import com.defitracker.app.tradedesk.domain.TradeForms
import com.defitracker.app.tradedesk.domain.TradeSymbols
import com.defitracker.app.tradedesk.domain.model.CardForm
import com.defitracker.app.tradedesk.domain.model.TradeOpenOrder
import com.defitracker.app.tradedesk.domain.model.TradePosition
import com.defitracker.app.tradedesk.service.TradeWatchService
import com.defitracker.app.tradedesk.session.TradeCardState
import com.defitracker.app.tradedesk.session.TradeEvent
import kotlinx.coroutines.delay

// La zona de trading: cabecera fija, deck de tarjetas y las cuatro pestanas.
//
// La sesion solo corre en primer plano: arranca con ON_RESUME y se detiene con
// ON_PAUSE. Mientras la pantalla esta visible, la actividad lleva FLAG_SECURE
// (no se pueden hacer capturas de la mesa).
// (V) docs/TRADE_DESK.md §2
@Composable
fun TradeScreen(viewModel: TradeViewModel = hiltViewModel()) {    val state = viewModel.state
    val cards by state.cards.collectAsStateWithLifecycle()
    val positions by state.positions.collectAsStateWithLifecycle()
    val orders by state.orders.collectAsStateWithLifecycle()
    val history by state.history.collectAsStateWithLifecycle()
    val balances by state.balances.collectAsStateWithLifecycle()
    val ip by state.ip.collectAsStateWithLifecycle()
    val status by state.status.collectAsStateWithLifecycle()
    val markets by state.markets.collectAsStateWithLifecycle()
    val availability by state.availability.collectAsStateWithLifecycle()
    val historyLoading by state.historyLoading.collectAsStateWithLifecycle()
    val historyMore by state.historyMore.collectAsStateWithLifecycle()
    val dryRun by state.dryRun.collectAsStateWithLifecycle()
    // escrituras en curso (BE, TP/SL, cierre, lote...): mientras haya una, los
    // botones de escritura quedan apagados y un segundo toque no manda nada
    val busyClaves by viewModel.busyClaves.collectAsStateWithLifecycle()
    val escribiendo = busyClaves.isNotEmpty()

    var tab by rememberSaveable { mutableStateOf(0) }
    var showSearch by remember { mutableStateOf(false) }
    var showBrokers by remember { mutableStateOf(false) }
    var keyBroker by remember { mutableStateOf<String?>(null) }
    var removeCard by remember { mutableStateOf<TradeCardState?>(null) }
    var message by remember { mutableStateOf<TradeMessage?>(null) }
    // Error del poller vigente en la barra (texto y hasta cuando vale).
    var barra by remember { mutableStateOf<TradeBarError?>(null) }
    // Error de una orden: dialogo aparte, no se apaga solo.
    var alert by remember { mutableStateOf<String?>(null) }
    // Posiciones marcadas para cerrar en bloque.
    var selected by remember { mutableStateOf(emptySet<String>()) }
    // La confirmacion que espera el usuario.
    var pending by remember { mutableStateOf<TradePending?>(null) }
    // Salir de DRY-RUN pide confirmacion: ahi se envian ordenes de verdad.
    var realConfirm by remember { mutableStateOf(false) }
    // Dialogos de gestion de una posicion (TP/SL y margen).
    var tpslFor by remember { mutableStateOf<TradePosition?>(null) }
    var marginFor by remember { mutableStateOf<TradePosition?>(null) }
    // Orden que se esta editando.
    var editFor by remember { mutableStateOf<TradeOpenOrder?>(null) }
    // Lo que cada tarjeta enviaria y su lado de lote (— / LONG / SHORT).
    val loteState = remember { mutableStateMapOf<String, Pair<String, CardForm?>>() }
    // Vigilancia en segundo plano (M6).
    var vigilando by remember { mutableStateOf(TradeWatchService.running) }
    val loteItems = cards.mapIndexedNotNull { index, tarjeta ->
        val (side, form) = loteState[tarjeta.card.id] ?: return@mapIndexedNotNull null
        if (side == "—" || form == null) return@mapIndexedNotNull null
        TradeBatchController.Item(
            index = index,
            exchange = tarjeta.card.exchange,
            symbol = tarjeta.card.symbol,
            side = side,
            form = form
        )
    }

    // Traer config.json u operaciones.json del PC: se lee el archivo elegido y
    // la sesion decide cual es y lo valida.
    val contextoImport = LocalContext.current
    val importador = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val texto = runCatching {
            contextoImport.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull()
        if (texto == null) {
            message = TradeMessage("No se pudo leer el archivo.", true)
        } else {
            val resultado = runCatching { viewModel.importar(texto) }
                .getOrElse { "No se pudo importar: ${it.message ?: "error"}" }
            message = TradeMessage(resultado)
        }
    }

    // Avisos y errores de la sesion: de a uno, en cola.
    LaunchedEffect(Unit) {
        for (event in state.events) {
            when (event) {
                // Error del poller: 8 s en la barra. El mismo texto repetido no
                // reinicia el reloj, y mientras este vigente un estado normal
                // no lo pisa (ventana.py: _mostrar_estado / _ultimo_error).
                is TradeEvent.Error -> {
                    val nuevo = siguienteErrorDeBarra(
                        barra,
                        event.message,
                        System.currentTimeMillis()
                    )
                    if (nuevo != null) {
                        barra = nuevo
                        message = TradeMessage(event.message, true)
                    }
                }
                is TradeEvent.Notice -> message = TradeMessage(event.message, false)
                // Error de una orden: dialogo, como el escritorio.
                is TradeEvent.Alert -> alert = event.message
            }
        }
    }

    // El error del poller se apaga solo: si no, la barra queda clavada.
    LaunchedEffect(barra) {
        val actual = barra ?: return@LaunchedEffect
        delay(maxOf(0L, actual.hasta - System.currentTimeMillis()))
        if (message?.isError == true) message = null
    }

    // Cuando la sesion publica un estado nuevo, el aviso anterior ya no
    // estorba: el estado manda (el error se queda hasta que expire).
    LaunchedEffect(status) {
        if (status != null && message?.isError != true) message = null
    }

    // El historial solo se pide con su pestana visible.
    LaunchedEffect(tab) {
        viewModel.setHistoryVisible(tab == 2 || tab == 3)
    }

    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    DisposableEffect(activity) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            viewModel.stop()
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewModel.start()
                Lifecycle.Event.ON_PAUSE -> viewModel.stop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.stop()
        }
    }

    val clipboard = LocalClipboardManager.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        TradeHeader(
            balances = balances,
            ip = ip,
            connected = viewModel::connected,
            dryRun = dryRun,
            onDryRun = { nuevo ->
                if (nuevo) {
                    viewModel.setDryRun(true)
                } else {
                    realConfirm = true
                }
            },
            onBrokers = { showBrokers = true },
            onImport = { importador.launch(arrayOf("application/json", "text/plain", "*/*")) },
            vigilando = vigilando,
            onToggleWatch = {
                if (vigilando) {
                    TradeWatchService.stop(context)
                    message = TradeMessage("Vigilancia detenida.")
                } else {
                    TradeWatchService.start(context)
                    message = TradeMessage("Vigilando posiciones en segundo plano.")
                }
                vigilando = TradeWatchService.running
            },
            onCopyIp = {
                val texto = ip.v4.ifEmpty { ip.v6 }
                if (texto.isNotEmpty()) {
                    clipboard.setText(AnnotatedString(texto))
                    message = TradeMessage("IP $texto copiada.")
                }
            }
        )

        TradeStatusBar(
            // el estado de la sesion manda; los avisos de la pantalla solo
            // cuando no hay estado, y los errores siempre
            text = message?.takeIf { it.isError }?.text
                ?: status
                ?: message?.text
                ?: if (dryRun) {
                    "DRY-RUN activo · no abre ni cierra posiciones"
                } else {
                    "REAL · las órdenes se envían"
                },
            isError = message?.isError == true
        )

        TradeDeck(
            cards = cards,
            availability = availability,
            // mientras una escritura viaja, los botones de envio quedan apagados
            busy = escribiendo,
            connected = viewModel::connected,
            onAdd = { showSearch = true },
            onRemove = { removeCard = it },
            onMove = { card, index -> viewModel.moveCard(card.card.id, index) },
            onExchange = { card, broker -> viewModel.setExchange(card.card.id, broker) },
            onPersist = { card, lev, margen, modo ->
                viewModel.updateCard(card.card.id, lev, margen, modo)
            },
            onSubmit = { card, side, form ->
                pending = TradePending.Open(
                    exchange = card.card.exchange,
                    symbol = card.card.symbol,
                    side = side,
                    form = form,
                    price = card.price,
                    priceScale = card.contract?.priceScale ?: 2
                )
            },
            onError = { texto -> message = TradeMessage(texto, true) },
            onLote = { tarjeta, side, form -> loteState[tarjeta.card.id] = side to form },
            onSendAll = { if (loteItems.isNotEmpty()) pending = TradePending.Batch(loteItems) },
            loteCount = loteItems.size
        )

        TradeTabs(
            positions = positions,
            orders = orders,
            history = history,
            historyLoading = historyLoading,
            historyMore = historyMore,
            selected = selected,
            tab = tab,
            busy = escribiendo,
            onTab = { tab = it },
            onLoadMore = viewModel::loadMoreHistory,
            onRefresh = viewModel::refreshNow,
            onToggle = { posicion ->
                val clave = clavePosicion(posicion)
                selected = if (clave in selected) selected - clave else selected + clave
            },
            onClose = { posicion, pct, precio ->
                if (dryRun) {
                    viewModel.closePosition(posicion, pct, precio)
                } else {
                    // el paso queda en la barra aunque el dialogo se cancele:
                    // asi un parcial que "no hace nada" se puede seguir
                    // (V) controller.py: cerrar
                    val vol = TradeForms.closeVolume(posicion.qty, pct, posicion.qtyStep)
                    val unidad = if (posicion.exchange == TradeBrokers.MEXC) {
                        "contratos"
                    } else {
                        "monedas"
                    }
                    viewModel.setStatus(
                        "Cerrar ${pct.toInt()}% · ${TradeFormat.qty(vol)} $unidad de ${posicion.symbol}"
                    )
                    pending = TradePending.Close(posicion, pct, vol, precio)
                }
            },
            onCloseSelected = {
                val marcadas = positions.filter { clavePosicion(it) in selected }
                if (marcadas.isEmpty()) {
                    message = TradeMessage("Marca al menos una posicion con el checkbox.")
                } else if (dryRun) {
                    viewModel.closeSelected(marcadas)
                } else {
                    pending = TradePending.CloseSelected(marcadas)
                }
            },
            onCloseAll = {
                if (dryRun) {
                    viewModel.closeAll()
                } else {
                    pending = TradePending.CloseAll
                }
            },
            onTpsl = { tpslFor = it },
            onBreakEven = { viewModel.breakEven(it) },
            onBreakEvenAll = {
                val marcadas = positions.filter { clavePosicion(it) in selected }
                if (marcadas.isEmpty()) {
                    message = TradeMessage("Marca al menos una posicion con el checkbox.")
                } else {
                    viewModel.breakEvenAll(marcadas)
                }
            },
            onMargin = { marginFor = it },
            onReverse = { pending = TradePending.Reverse(it) },
            onCancelOrder = { pending = TradePending.CancelOrder(it) },
            onCancelAllOrders = { pending = TradePending.CancelAllOrders(orders) },
            onEditOrder = { editFor = it },
            onMessage = { message = it },
            modifier = Modifier.weight(1f)
        )
    }

    if (showSearch) {
        TradeSearchDialog(
            markets = markets,
            availability = availability,
            onPick = { symbol ->
                showSearch = false
                viewModel.addCard(symbol)
                message = TradeMessage("$symbol añadido · elige el broker en la tarjeta.")
            },
            onDismiss = { showSearch = false }
        )
    }

    if (showBrokers) {
        BrokersDialog(
            balances = balances,
            connected = viewModel::connected,
            onKeys = { broker ->
                showBrokers = false
                keyBroker = broker
            },
            onDismiss = { showBrokers = false }
        )
    }

    keyBroker?.let { broker ->
        KeyDialog(
            broker = broker,
            onSave = { key, secret -> viewModel.saveKeys(broker, key, secret) },
            onDone = { guardado ->
                keyBroker = null
                if (guardado) {
                    message = TradeMessage("Claves de ${TradeBrokers.title(broker)} guardadas.")
                }
            }
        )
    }

    removeCard?.let { card ->
        AlertDialog(
            onDismissRequest = { removeCard = null },
            title = { Text("Quitar ${TradeSymbols.display(card.card.symbol)}?") },
            text = { Text("La tarjeta sale del deck. No toca las posiciones abiertas.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.removeCard(card.card.id)
                    removeCard = null
                }) { Text("Quitar") }
            },
            dismissButton = {
                TextButton(onClick = { removeCard = null }) { Text("Cancelar") }
            }
        )
    }

    // La confirmacion de cada escritura: filas, aviso y boton.
    // (V) docs/TRADE_DESK.md §4
    pending?.let { p ->
        when (p) {
            is TradePending.Open -> {
                val form = p.form
                val limite = form.price != null
                val px = form.price ?: p.price
                val exacto = TradeFormat.priceExact(px, p.priceScale)
                var aviso = if (dryRun) "DRY-RUN: no se enviara nada." else "ESTO ES REAL"
                if (limite) aviso += "\nOrden límite: puede quedar sin llenar."
                TradeConfirmDialog(
                    title = "Confirmar ${p.side}",
                    rows = listOf(
                        "Par" to p.symbol,
                        "Tipo" to if (limite) "Límite $exacto" else "Mercado",
                        "Precio" to if (limite) exacto else TradeFormat.price(px),
                        "Tamaño" to "${TradeFormat.usdt(form.size)} USDT (${form.sizeMode})",
                        "Nocional" to "${TradeFormat.usdt(form.notional)} USDT",
                        "Apalancamiento" to "${form.lev}x (${form.marginMode})",
                        "TP / SL" to "${form.tp ?: "—"} / ${form.sl ?: "—"}"
                    ),
                    warning = aviso,
                    okLabel = p.side,
                    danger = !dryRun,
                    onConfirm = {
                        viewModel.openMarket(p.exchange, p.symbol, form, p.side)
                        pending = null
                    },
                    onDismiss = { pending = null }
                )
            }

            is TradePending.Close -> TradeConfirmDialog(
                title = "Cerrar posicion",
                rows = buildList {
                    add("Par" to p.position.symbol)
                    add("Lado" to p.position.side)
                    add(
                        "Tipo" to if (p.price != null) {
                            "Límite ${TradeFormat.priceExact(p.price, p.position.priceScale)}"
                        } else {
                            "Mercado"
                        }
                    )
                    add("Cerrar" to "${p.pct.toInt()}% · ${TradeFormat.qty(p.qty)} contratos")
                    add("PnL" to TradeFormat.pnl(p.position.pnl))
                    if (p.pct < 100.0) add("Queda" to "${(100.0 - p.pct).toInt()}% abierto")
                },
                warning = if (p.price != null) {
                    "Orden límite: puede quedar sin llenar."
                } else {
                    "Se cierra a mercado."
                },
                okLabel = "Cerrar",
                danger = true,
                onConfirm = {
                    viewModel.closePosition(p.position, p.pct, p.price)
                    pending = null
                },
                onDismiss = {
                    // (V) controller.py: "Cierre cancelado"
                    viewModel.setStatus("Cierre cancelado")
                    pending = null
                }
            )

            is TradePending.CloseSelected -> TradeConfirmDialog(
                title = "Cerrar ${p.positions.size} posicion(es)",
                rows = p.positions.map { it.symbol to TradeFormat.qty(it.qty) },
                warning = "Se cierran a mercado.",
                okLabel = "Cerrar",
                danger = true,
                onConfirm = {
                    viewModel.closeSelected(p.positions)
                    pending = null
                },
                onDismiss = { pending = null }
            )

            is TradePending.CloseAll -> TradeConfirmDialog(
                title = "Cerrar TODO",
                rows = listOf("Posiciones" to positions.size.toString()),
                warning = "Se cierran TODAS las posiciones a mercado.\nNo se puede deshacer.",
                okLabel = "Cerrar todo",
                danger = true,
                onConfirm = {
                    viewModel.closeAll()
                    pending = null
                },
                onDismiss = { pending = null }
            )

            // Cancelar: deja de estar en el libro y no se puede deshacer.
            is TradePending.CancelOrder -> TradeConfirmDialog(
                title = "Cancelar orden",
                rows = listOf(
                    "Par" to p.order.symbol,
                    "Lado" to p.order.side,
                    "Tipo" to p.order.type,
                    "Precio" to TradeFormat.price(p.order.price),
                    "Cantidad" to TradeFormat.qty(p.order.qty)
                ),
                warning = "Deja de estar en el libro. Si se llenó mientras confirmabas, " +
                    "ya no se puede cancelar: aparece como posición.",
                okLabel = "Cancelar",
                danger = true,
                onConfirm = {
                    viewModel.cancelOrder(p.order)
                    pending = null
                },
                onDismiss = { pending = null }
            )

            is TradePending.CancelAllOrders -> TradeConfirmDialog(
                title = "Cancelar TODO",
                rows = listOf("Ordenes" to p.orders.size.toString()),
                warning = "Se cancelan TODAS las órdenes pendientes.\nNo se puede deshacer.",
                okLabel = "Cancelar todo",
                danger = true,
                onConfirm = {
                    viewModel.cancelAllOrders(p.orders)
                    pending = null
                },
                onDismiss = { pending = null }
            )

            // Reverse: cerrar y abrir la contraria, a mercado.
            is TradePending.Reverse -> TradeConfirmDialog(
                title = "Reverse",
                rows = listOf(
                    "Par" to p.position.symbol,
                    "Lado actual" to p.position.side,
                    "Qty" to TradeFormat.qty(p.position.qty)
                ),
                warning = "Cierra la posicion y abre la contraria, al mercado.",
                okLabel = "Reverse",
                danger = true,
                onConfirm = {
                    viewModel.reverse(p.position)
                    pending = null
                },
                onDismiss = { pending = null }
            )

            // ENVIAR TODAS: una sola confirmacion, una fila por tarjeta.
            is TradePending.Batch -> TradeConfirmDialog(
                title = "Confirmar lote",
                rows = TradeBatchController.filas(p.items),
                warning = if (dryRun) {
                    "DRY-RUN: no se enviara nada."
                } else {
                    "ESTO ES REAL: ${p.items.size} ordenes"
                },
                okLabel = "Enviar",
                danger = !dryRun,
                onConfirm = {
                    viewModel.sendBatch(p.items)
                    pending = null
                },
                onDismiss = { pending = null }
            )
        }
    }

    // Salir de DRY-RUN: ahi las ordenes se envian de verdad.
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

    // TP/SL y margen de una posicion: gestion de riesgo, pasa con DRY-RUN.
    tpslFor?.let { posicion ->
        TpslDialog(
            position = posicion,
            onSave = { tp, sl ->
                viewModel.applyTpsl(posicion, tp, sl)
                tpslFor = null
            },
            onDismiss = { tpslFor = null }
        )
    }

    marginFor?.let { posicion ->
        MarginDialog(
            position = posicion,
            onSave = { amount, add ->
                viewModel.changeMargin(posicion, amount, add)
                marginFor = null
            },
            onDismiss = { marginFor = null }
        )
    }

    // Editor de una orden viva.
    editFor?.let { orden ->
        OrderEditorDialog(
            order = orden,
            native = viewModel.nativeModify(orden.exchange),
            onSave = { monto, precio, tp, sl ->
                viewModel.modifyOrder(orden, monto, precio, tp, sl)
                editFor = null
            },
            onDismiss = { editFor = null }
        )
    }

    // Error de una orden (rechazada, resultado desconocido): modal, como el
    // escritorio; en la barra desapareceria a los 8 s.
    alert?.let { texto ->
        AlertDialog(
            onDismissRequest = { alert = null },
            title = { Text("Aviso") },
            text = { Text(texto) },
            confirmButton = {
                TextButton(onClick = { alert = null }) { Text("Aceptar") }
            }
        )
    }
}

// La Activity detras del Context de Compose.
private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
