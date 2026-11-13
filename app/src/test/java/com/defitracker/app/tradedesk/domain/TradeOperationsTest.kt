package com.defitracker.app.tradedesk.domain

import com.defitracker.app.tradedesk.domain.model.HistoryOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Emparejado del historial: una fila por operacion, con PnL y fees juntos.
// (V) tests/test_operaciones.py
class TradeOperationsTest {

    private fun mexc(
        position: String,
        side: Int,
        vol: Double,
        price: Double,
        profit: Double,
        fee: Double,
        ms: Long
    ) = HistoryOrder(
        exchange = TradeBrokers.MEXC,
        symbol = "BTCUSDT",
        side = side,
        qty = vol,
        price = price,
        pnl = profit,
        fee = fee,
        timeMs = ms,
        positionId = position
    )

    // El lado crudo de Bitunix: 1 = BUY, 3 = SELL. El cliente lo normaliza a la
    // convencion de MEXC (1/3 abren, 2/4 cierran) y `reduceOnly` dice si cerraba.
    private fun bitunix(
        side: Int,
        qty: Double,
        price: Double,
        pnl: Double,
        fee: Double,
        ms: Long,
        reduce: Boolean? = null,
        symbol: String = "BTCUSDT"
    ): HistoryOrder {
        val isBuy = side == 1
        val normalized = when {
            reduce == null -> if (isBuy) 1 else 3
            reduce -> if (isBuy) 2 else 4
            else -> if (isBuy) 1 else 3
        }
        return HistoryOrder(
            exchange = TradeBrokers.BITUNIX,
            symbol = symbol,
            side = normalized,
            qty = qty,
            price = price,
            pnl = pnl,
            fee = fee,
            timeMs = ms,
            reduceOnly = reduce
        )
    }

    @Test
    fun `mexc une apertura y cierres parciales`() {
        val rows = TradeOperations.group(
            listOf(
                mexc("1", 2, 2.0, 76830.7, 0.01626, 0.0122, 1793674541000L),
                mexc("1", 2, 1.0, 76816.2, 0.00958, 0.0061, 1793674467000L),
                mexc("1", 3, 3.0, 76912.0, 0.0, 0.0184, 1793673885000L)
            )
        )

        assertEquals(1, rows.size)
        val row = rows.first()
        assertEquals("SHORT", row.side)
        assertEquals(3.0, row.qty, 0.0)
        assertEquals(76912.0, row.entry, 0.0)
        assertEquals((2 * 76830.7 + 76816.2) / 3, row.exit, 1e-9)
        assertEquals(0.02584, row.pnl, 1e-9)
        assertEquals(0.0184 + 0.0122 + 0.0061, row.fee, 1e-9)
        assertEquals("Cerrada", row.state)
        assertEquals(1793673885000L, row.openedAt)
        assertEquals(1793674541000L, row.closedAt)
    }

    @Test
    fun `bitunix empareja por lado sin position id`() {
        val rows = TradeOperations.group(
            listOf(
                bitunix(1, 0.0002, 76895.4, -0.00002, 0.0077, 1793672692760L, reduce = true),
                bitunix(3, 0.0002, 76891.5, 0.0, 0.0077, 1793672677614L)
            )
        )

        assertEquals(1, rows.size)
        val row = rows.first()
        assertEquals(TradeBrokers.BITUNIX, row.exchange)
        assertEquals("SHORT", row.side)
        assertEquals(76891.5, row.entry, 0.0)
        assertEquals(76895.4, row.exit, 1e-9)
        assertEquals(-0.00002, row.pnl, 1e-9)
        assertEquals("Cerrada", row.state)
    }

    @Test
    fun `bitunix un cierre puede consumir dos aperturas`() {
        val rows = TradeOperations.group(
            listOf(
                bitunix(1, 0.0001, 70000.0, 0.0, 0.003, 1000L),
                bitunix(1, 0.0002, 71000.0, 0.0, 0.006, 2000L),
                bitunix(3, 0.0003, 72000.0, 0.01, 0.009, 3000L, reduce = true)
            )
        )

        assertEquals(2, rows.size)
        assertEquals(setOf(0.0001, 0.0002), rows.map { Math.round(it.qty * 10000.0) / 10000.0 }.toSet())
        assertTrue(rows.all { it.state == "Cerrada" })
        assertTrue(rows.all { it.exit == 72000.0 })
    }

    @Test
    fun `cierre sin apertura no se pierde`() {
        val rows = TradeOperations.group(
            listOf(bitunix(3, 0.0002, 72000.0, 0.0016, 0.0077, 1000L, reduce = true))
        )

        assertEquals(1, rows.size)
        assertEquals("Cerrada", rows.first().state)
        assertEquals(0.0, rows.first().entry, 0.0)
        assertTrue(rows.first().orderIds.isEmpty())
        assertEquals(0.0016, rows.first().pnl, 1e-9)
    }

    @Test
    fun `posicion abierta y parcial`() {
        val rows = TradeOperations.group(
            listOf(
                bitunix(1, 0.0003, 76000.0, 0.0, 0.0115, 1000L),
                bitunix(3, 0.0001, 77000.0, 0.0004, 0.0038, 2000L, reduce = true)
            )
        )

        assertEquals(1, rows.size)
        assertEquals("Parcial", rows.first().state)
        assertEquals(0.0003, rows.first().qty, 1e-12)
        assertEquals(0.0001, rows.first().closedQty, 1e-12)
        assertEquals(0.0004, rows.first().pnl, 1e-9)

        val soloAbierta = TradeOperations.group(
            listOf(bitunix(1, 0.0003, 76000.0, 0.0, 0.0115, 1000L))
        )
        assertEquals("Abierta", soloAbierta.first().state)
        assertEquals(0L, soloAbierta.first().closedAt)
    }

    @Test
    fun `no mezcla simbolos ni brokers`() {
        val rows = TradeOperations.group(
            listOf(
                bitunix(1, 0.0002, 100.0, 0.0, 0.001, 1000L, symbol = "ETHUSDT"),
                bitunix(1, 0.0002, 200.0, 0.0, 0.001, 2000L, symbol = "BTCUSDT"),
                mexc("5", 1, 2.0, 300.0, 0.0, 0.01, 3000L)
            )
        )

        assertEquals(3, rows.size)
        assertEquals(setOf("ETHUSDT", "BTCUSDT", "BTCUSDT"), rows.map { it.symbol }.toSet())
    }

    @Test
    fun `ordena de la mas nueva a la mas vieja`() {
        val rows = TradeOperations.group(
            listOf(
                mexc("1", 1, 1.0, 100.0, 0.0, 0.01, 1000L),
                mexc("2", 1, 1.0, 200.0, 0.0, 0.01, 3000L),
                mexc("3", 1, 1.0, 300.0, 0.0, 0.01, 2000L)
            )
        )

        assertEquals(listOf(200.0, 300.0, 100.0), rows.map { it.entry })
    }

    @Test
    fun `la clave de una fila fifo es estable`() {
        val row = TradeOperations.group(
            listOf(bitunix(1, 0.0002, 100.0, 0.0, 0.001, 1000L))
        ).first()

        // fifo|bitunix|BTCUSDT|LONG|1000|0.0002
        assertEquals("fifo|bitunix|BTCUSDT|LONG|1000|0.0002", row.key)
    }
}
