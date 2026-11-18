package com.defitracker.app.tradedesk.ui

import androidx.lifecycle.ViewModel
import com.defitracker.app.tradedesk.data.keys.TradeKeyStore
import com.defitracker.app.tradedesk.data.keys.TradeKeys
import com.defitracker.app.tradedesk.session.TradeBrokerGateway
import com.defitracker.app.tradedesk.session.TradeSession
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

// La pantalla no habla con la red: lee el estado de la sesion y le pide
// acciones. (V) plan §2.2
@HiltViewModel
class TradeViewModel @Inject constructor(
    private val session: TradeSession,
    private val gateway: TradeBrokerGateway,
    private val keyStore: TradeKeyStore
) : ViewModel() {

    val state = session.state

    fun start() = session.start()
    fun stop() = session.stop()

    fun addCard(symbol: String) = session.addCard(symbol)
    fun removeCard(cardId: String) = session.removeCard(cardId)
    fun moveCard(cardId: String, index: Int) = session.moveCard(cardId, index)
    fun setExchange(cardId: String, exchange: String) = session.setExchange(cardId, exchange)
    fun setHistoryVisible(visible: Boolean) = session.setHistoryVisible(visible)
    fun loadMoreHistory() = session.loadMoreHistory()
    fun connected(broker: String): Boolean = gateway.connected(broker)

    // Guarda las claves y las prueba contra la cuenta del broker: si no
    // responde, se borran y se avisa (como en el escritorio).
    suspend fun saveKeys(broker: String, key: String, secret: String): Result<Unit> {
        keyStore.save(broker, TradeKeys(key.trim(), secret.trim()))
        gateway.reloadKeys()
        return try {
            gateway.positions(broker)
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
