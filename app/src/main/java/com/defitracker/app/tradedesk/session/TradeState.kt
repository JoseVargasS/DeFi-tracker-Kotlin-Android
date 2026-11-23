package com.defitracker.app.tradedesk.session

import com.defitracker.app.tradedesk.domain.model.MarketContract
import com.defitracker.app.tradedesk.domain.model.OperationRow
import com.defitracker.app.tradedesk.domain.model.TradeBalance
import com.defitracker.app.tradedesk.domain.model.TradeCard
import com.defitracker.app.tradedesk.domain.model.TradeFunding
import com.defitracker.app.tradedesk.domain.model.TradeIp
import com.defitracker.app.tradedesk.domain.model.TradeOpenOrder
import com.defitracker.app.tradedesk.domain.model.TradePosition
import com.defitracker.app.tradedesk.domain.model.TradeTicker
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow

// Una tarjeta del deck con lo que la sesion sabe de ella.
data class TradeCardState(
    val card: TradeCard,
    val price: Double = 0.0,
    val changePct: Double = 0.0,
    val contract: MarketContract? = null,
    // el broker admite el par: el buscador y la tarjeta avisan si no
    val available: Boolean = false
)

// Eventos de un solo uso: errores y avisos que la UI muestra una vez.
// (V) session.py: la cola `q` de la UI
sealed class TradeEvent {
    // Error del poller (ticker, posiciones, catalogo): transitorio, va a la
    // barra de estado y se apaga solo. (V) ventana.py: _mostrar_estado(..., 8000)
    data class Error(val message: String) : TradeEvent()
    // Error de una orden: va en dialogo, no se pierde en la barra.
    // (V) controller.py: _aviso_orden -> notice -> _notificar
    data class Alert(val message: String) : TradeEvent()
    data class Notice(val title: String, val message: String, val detail: String? = null) : TradeEvent()
}

// Estado que la UI observa. Un flujo por dato: la pantalla solo se redibuja
// con lo que cambio.
// (V) session.py: los mensajes de la cola
class TradeState {
    val cards = MutableStateFlow<List<TradeCardState>>(emptyList())
    val positions = MutableStateFlow<List<TradePosition>>(emptyList())
    val orders = MutableStateFlow<List<TradeOpenOrder>>(emptyList())
    val history = MutableStateFlow<List<OperationRow>>(emptyList())
    val balances = MutableStateFlow<Map<String, Double>>(emptyMap())
    val fundings = MutableStateFlow<Map<String, TradeFunding>>(emptyMap())
    val tickers = MutableStateFlow<Map<String, TradeTicker>>(emptyMap())
    val ip = MutableStateFlow(TradeIp())

    // Catalogo merged del buscador: el de MEXC mas los pares extra de los otros.
    // (V) session.py: self.mercados
    val markets = MutableStateFlow<Map<String, MarketContract>>(emptyMap())

    // Que pares admite cada broker (simbolo canonico). Si el broker no esta en
    // el mapa, su catalogo todavia no se verifico.
    val availability = MutableStateFlow<Map<String, Set<String>>>(emptyMap())
    val status = MutableStateFlow<String?>(null)
    val historyLoading = MutableStateFlow(false)
    val historyMore = MutableStateFlow(false)

    // DRY-RUN: arranca siempre encendido en cada arranque en frio y no se
    // persiste. En REAL las ordenes si se envian.
    val dryRun = MutableStateFlow(true)

    // Canal de eventos: lo que se avisa una vez (error, aviso del archivo).
    val events = Channel<TradeEvent>(Channel.BUFFERED)
}
