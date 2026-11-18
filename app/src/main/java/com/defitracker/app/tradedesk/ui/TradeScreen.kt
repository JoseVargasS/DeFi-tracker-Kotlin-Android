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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.TradeSymbols
import com.defitracker.app.tradedesk.session.TradeCardState
import com.defitracker.app.tradedesk.session.TradeEvent

// La zona de trading: cabecera fija, deck de tarjetas y las cuatro pestanas.
//
// La sesion solo corre en primer plano: arranca con ON_RESUME y se detiene con
// ON_PAUSE. Mientras la pantalla esta visible, la actividad lleva FLAG_SECURE
// (no se pueden hacer capturas de la mesa).
// (V) plan §8
@Composable
fun TradeScreen(viewModel: TradeViewModel = hiltViewModel()) {
    val state = viewModel.state
    val cards by state.cards.collectAsState()
    val positions by state.positions.collectAsState()
    val orders by state.orders.collectAsState()
    val history by state.history.collectAsState()
    val balances by state.balances.collectAsState()
    val ip by state.ip.collectAsState()
    val status by state.status.collectAsState()
    val markets by state.markets.collectAsState()
    val availability by state.availability.collectAsState()
    val historyLoading by state.historyLoading.collectAsState()
    val historyMore by state.historyMore.collectAsState()

    var tab by rememberSaveable { mutableStateOf(0) }
    var showSearch by remember { mutableStateOf(false) }
    var showBrokers by remember { mutableStateOf(false) }
    var keyBroker by remember { mutableStateOf<String?>(null) }
    var removeCard by remember { mutableStateOf<TradeCardState?>(null) }
    var message by remember { mutableStateOf<TradeMessage?>(null) }

    // Avisos y errores de la sesion: de a uno, en cola.
    LaunchedEffect(Unit) {
        for (event in state.events) {
            message = when (event) {
                is TradeEvent.Error -> TradeMessage(event.message, true)
                is TradeEvent.Notice -> TradeMessage(event.message, false)
            }
        }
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
            onBrokers = { showBrokers = true },
            onCopyIp = {
                val texto = ip.v4.ifEmpty { ip.v6 }
                if (texto.isNotEmpty()) {
                    clipboard.setText(AnnotatedString(texto))
                    message = TradeMessage("IP $texto copiada.")
                }
            }
        )

        TradeStatusBar(
            text = message?.text ?: status ?: "DRY-RUN activo · no abre ni cierra posiciones",
            isError = message?.isError == true
        )

        TradeDeck(
            cards = cards,
            availability = availability,
            connected = viewModel::connected,
            onAdd = { showSearch = true },
            onRemove = { removeCard = it },
            onMove = { card, index -> viewModel.moveCard(card.card.id, index) },
            onExchange = { card, broker -> viewModel.setExchange(card.card.id, broker) }
        )

        TradeTabs(
            positions = positions,
            orders = orders,
            history = history,
            historyLoading = historyLoading,
            historyMore = historyMore,
            tab = tab,
            onTab = { tab = it },
            onLoadMore = viewModel::loadMoreHistory,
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
}

// La Activity detras del Context de Compose.
private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
