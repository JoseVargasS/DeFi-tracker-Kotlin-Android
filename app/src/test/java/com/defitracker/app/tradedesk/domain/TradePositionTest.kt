package com.defitracker.app.tradedesk.domain

import com.defitracker.app.tradedesk.domain.model.TradePosition
import org.junit.Assert.assertEquals
import org.junit.Test

// El nocional de una fila de Posiciones sale en USDT: MEXC cuenta contratos y
// el resto monedas, asi que el contractSize tiene que entrar en la cuenta.
// (V) tabla_posiciones.py: notional = cantidad * contractSize * marca
class TradePositionTest {

    private fun posicion(
        exchange: String,
        qty: Double,
        contractSize: Double = 1.0
    ) = TradePosition(
        exchange = exchange,
        symbol = "BTC_USDT",
        side = "LONG",
        qty = qty,
        entryPrice = 60_000.0,
        markPrice = 60_100.0,
        pnl = 1.0,
        leverage = 1,
        liqPrice = 0.0,
        marginMode = "Aislado",
        tp = 0.0,
        sl = 0.0,
        positionId = "77",
        fee = 0.0,
        funding = 0.0,
        openedAt = 0L,
        contractSize = contractSize
    )

    // 476 contratos de 0,0001 BTC a 60.000 son 2.856 USDT, no 28.560.000
    @Test
    fun `mexc cuenta los contratos con el tamaño del contrato`() {
        assertEquals(2_856.0, posicion(TradeBrokers.MEXC, 476.0, 0.0001).notional, 1e-6)
    }

    @Test
    fun `bitunix y bingx cuentan monedas enteras`() {
        assertEquals(120.0, posicion(TradeBrokers.BITUNIX, 0.002).notional, 1e-6)
        assertEquals(120.0, posicion(TradeBrokers.BINGX, 0.002).notional, 1e-6)
    }
}
