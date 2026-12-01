package com.defitracker.app.tradedesk.ui

import androidx.lifecycle.ViewModel
import com.defitracker.app.tradedesk.controller.TradeBatchController
import com.defitracker.app.tradedesk.data.keys.TradeKeyStore
import com.defitracker.app.tradedesk.data.keys.TradeKeys
import com.defitracker.app.tradedesk.domain.model.CardForm
import com.defitracker.app.tradedesk.domain.model.MarketContract
import com.defitracker.app.tradedesk.domain.model.TradeOpenOrder
import com.defitracker.app.tradedesk.domain.model.TradePosition
import com.defitracker.app.tradedesk.session.TradeBrokerGateway
import com.defitracker.app.tradedesk.session.TradeSession
import com.defitracker.app.tradedesk.session.TradeSessionMode
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

// La pantalla no habla con la red: lee el estado de la sesion y le pide
// acciones. (V) docs/TRADE_DESK.md §2
@HiltViewModel
class TradeViewModel @Inject constructor(
    private val session: TradeSession,
    private val gateway: TradeBrokerGateway,
    private val keyStore: TradeKeyStore
) : ViewModel() {

    val state = session.state

    // escrituras en curso: la pantalla apaga los botones mientras viajan
    val busyClaves = session.busy.claves

    fun start() = session.start()
    fun stop() = session.stop()
    fun acquire(owner: Any, mode: TradeSessionMode) = session.acquire(owner, mode)
    fun release(owner: Any) = session.release(owner)

    fun addCard(symbol: String) = session.addCard(symbol)
    fun removeCard(cardId: String) = session.removeCard(cardId)
    fun moveCard(cardId: String, index: Int) = session.moveCard(cardId, index)
    fun setExchange(cardId: String, exchange: String) = session.setExchange(cardId, exchange)
    fun setHistoryVisible(visible: Boolean) = session.setHistoryVisible(visible)
    fun loadMoreHistory() = session.loadMoreHistory()
    fun refreshNow() = session.refreshNow()
    fun keysChanged() = session.keysChanged()
    fun connected(broker: String): Boolean = gateway.connected(broker)
    fun market(broker: String, symbol: String): MarketContract? = session.market(broker, symbol)
    fun isAvailable(broker: String, symbol: String): Boolean = session.isAvailable(broker, symbol)

    // Escrituras: la UI confirma y el controller decide que se envia.
    fun setDryRun(dry: Boolean) = session.setDryRun(dry)
    fun setStatus(texto: String) = session.setStatus(texto)
    fun openMarket(exchange: String, symbol: String, form: CardForm, side: String) =
        session.openMarket(exchange, symbol, form, side)

    fun closePosition(position: TradePosition, pct: Double, price: Double? = null) =
        session.closePosition(position, pct, price)

    fun closeSelected(positions: List<TradePosition>) = session.closeSelected(positions)
    fun closeAll() = session.closeAll()

    // Gestion de riesgo: pasa con DRY-RUN.
    fun applyTpsl(position: TradePosition, tp: Double?, sl: Double?) =
        session.applyTpsl(position, tp, sl)

    fun breakEven(position: TradePosition) = session.breakEven(position)
    fun breakEvenAll(positions: List<TradePosition>) = session.breakEvenAll(positions)
    fun changeMargin(position: TradePosition, amount: Double, add: Boolean) =
        session.changeMargin(position, amount, add)

    // Ordenes vivas: cancelar y modificar.
    fun cancelOrder(order: TradeOpenOrder) = session.cancelOrder(order)
    fun cancelAllOrders(orders: List<TradeOpenOrder>) = session.cancelAllOrders(orders)
    fun nativeModify(exchange: String): Boolean = gateway.nativeModify(exchange)
    fun modifyOrder(
        order: TradeOpenOrder,
        monto: Double,
        price: Double?,
        tp: Double?,
        sl: Double?
    ) = session.modifyOrder(order, monto, price, tp, sl)

    // M4: reverse y lote.
    fun reverse(position: TradePosition) = session.reverse(position)
    fun sendBatch(items: List<TradeBatchController.Item>) = session.sendBatch(items)

    // Modo de margen vigente del broker para el par (solo lectura). La hoja de
    // orden rapida lo muestra en la confirmacion; null = lo aplica por orden
    // (MEXC) o no se pudo leer.
    suspend fun marginMode(broker: String, symbol: String): String? =
        try {
            gateway.marginMode(broker, symbol)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

    // M5: import del PC.
    fun importar(texto: String): String = session.importar(texto)
    fun updateCard(cardId: String, leverage: String, marginMode: String, sizeMode: String) =
        session.updateCard(cardId, leverage, marginMode, sizeMode)

    // Guarda las claves y las prueba contra la cuenta del broker: si no
    // responde, se borran y se avisa (como en el escritorio).
    suspend fun saveKeys(broker: String, key: String, secret: String): Result<Unit> {
        keyStore.save(broker, TradeKeys(key.trim(), secret.trim()))
        gateway.reloadKeys()
        return try {
            gateway.positions(broker)
            session.keysChanged()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            keyStore.clear(broker)
            gateway.reloadKeys()
            Result.failure(e)
        }
    }
}
