package com.defitracker.app.presentation.crypto_detail.chart

import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.model.TradePosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Un tag por (simbolo, lado) con el neto sumado: con dos brokers en el mismo par el
// usuario ve una sola cifra, no dos tags encimados.
class BrokerGroupsTest {

    private fun posicion(
        exchange: String = TradeBrokers.BITUNIX,
        side: String = "SHORT",
        qty: Double = 0.0336,
        entry: Double = 59_351.8,
        pnl: Double = -14.3606,
        fee: Double = 0.0,
        funding: Double = 0.0,
        leverage: Int = 8,
        id: String = "1"
    ) = TradePosition(
        exchange = exchange,
        symbol = "BTCUSDT",
        side = side,
        qty = qty,
        entryPrice = entry,
        // precio de marca = entrada: `live` devuelve el pnl del broker tal cual
        markPrice = entry,
        pnl = pnl,
        leverage = leverage,
        liqPrice = 0.0,
        marginMode = "Aislado",
        tp = 0.0,
        sl = 0.0,
        positionId = id,
        fee = fee,
        funding = funding,
        openedAt = 0L
    )

    @Test
    fun `una posicion es un grupo`() {
        val grupos = brokerGroups(listOf(posicion()), 59_351.8)
        assertEquals(1, grupos.size)
        assertEquals("BTCUSDT|SHORT", grupos.first().key)
        assertEquals(59_351.8, grupos.first().entry, 1e-9)
    }

    @Test
    fun `dos brokers del mismo lado suman el neto en un grupo`() {
        val grupos = brokerGroups(
            listOf(
                posicion(id = "1", pnl = -14.3606, fee = 1.0),
                posicion(exchange = TradeBrokers.BINGX, id = "2", qty = 0.02, entry = 59_400.0, pnl = -8.0, fee = 0.5)
            ),
            59_351.8
        )
        assertEquals(1, grupos.size)
        val grupo = grupos.first()
        // promedio ponderado por monedas: (0,0336*59.351,8 + 0,02*59.400) / 0,0536
        assertEquals(59_369.78, grupo.entry, 0.01)
        // neto = pnl de cada una menos su fee. La de BingX tiene otra entrada: al precio
        // visible (59.351,8) su PnL en vivo ya no es -8,00 sino -7,036.
        assertEquals(-22.8966, grupo.net, 1e-4)
        assertEquals(1.5, grupo.fee, 1e-9)
    }

    @Test
    fun `el porcentaje se calcula sobre el margen inicial`() {
        val grupo = brokerGroups(listOf(posicion(pnl = -14.3606)), 59_351.8).first()
        // nocional 1.994,22 / 8x = 249,28 y -14,36 / 249,28 = -5,76 % (la captura de Bitunix)
        assertEquals(249.2775, grupo.initialMargin, 0.001)
        assertEquals(-5.7609, grupo.pct!!, 0.001)
    }

    @Test
    fun `largo y corto del mismo par son dos grupos`() {
        val grupos = brokerGroups(
            listOf(posicion(side = "LONG", id = "1"), posicion(side = "SHORT", id = "2")),
            59_351.8
        )
        assertEquals(2, grupos.size)
        assertEquals(listOf("BTCUSDT|LONG", "BTCUSDT|SHORT"), grupos.map { it.key })
    }

    @Test
    fun `sin apalancamiento no hay porcentaje`() {
        val grupo = brokerGroups(listOf(posicion(leverage = 0)), 59_351.8).first()
        assertEquals(0.0, grupo.initialMargin, 1e-12)
        assertNull(grupo.pct)
    }

    @Test
    fun `el tp del grupo es el primero que este puesto`() {
        val conTp = posicion(id = "1").copy(tp = 0.0)
        val sinTp = posicion(id = "2").copy(tp = 58_000.0)
        val grupo = brokerGroups(listOf(conTp, sinTp), 59_351.8).first()
        assertEquals(58_000.0, grupo.tp, 1e-9)
        assertTrue(grupo.sl == 0.0)
    }

    @Test
    fun `la key del nivel tocado une grupo y tipo`() {
        // gesto y dibujo comparten esta funcion: si difieren, la × deja de salir
        assertEquals("BTCUSDT|SHORT|TP", brokerLevelKey("BTCUSDT|SHORT", "TP"))
        assertEquals("BTCUSDT|SHORT|SL", brokerLevelKey("BTCUSDT|SHORT", "SL"))
    }
}
