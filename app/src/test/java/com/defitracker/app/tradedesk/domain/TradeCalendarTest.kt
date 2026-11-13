package com.defitracker.app.tradedesk.domain

import com.defitracker.app.tradedesk.domain.model.OperationRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

// Calendario: agrupacion por dia local, metricas y CSV.
// (V) tests/test_calendario.py
class TradeCalendarTest {

    private val lima: ZoneId = ZoneOffset.ofHours(-5)

    private fun ms(
        day: Int,
        month: Int = 11,
        year: Int = 2026,
        hour: Int = 12,
        minute: Int = 0,
        zone: ZoneId? = null
    ): Long {
        val moment = LocalDateTime.of(year, month, day, hour, minute)
        return if (zone != null) {
            moment.atZone(zone).toInstant().toEpochMilli()
        } else {
            moment.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }
    }

    private fun row(
        day: Int,
        month: Int = 11,
        year: Int = 2026,
        pnl: Double = 10.0,
        fee: Double = 1.0,
        symbol: String = "BTC_USDT",
        exchange: String = TradeBrokers.MEXC,
        side: String = "LONG",
        state: String = "Cerrada",
        closeAt: Long? = null
    ): OperationRow {
        val close = closeAt ?: ms(day, month, year)
        return OperationRow(
            symbol = symbol,
            exchange = exchange,
            side = side,
            qty = 1.0,
            entry = 100.0,
            exit = 110.0,
            pnl = pnl,
            fee = fee,
            openedAt = ms(day, month, year, hour = 10),
            closedAt = close,
            openedQty = 1.0,
            closedQty = 1.0,
            state = state,
            key = "$exchange|$symbol|$day|$month|$year",
            orderRef = ms(day, month, year, hour = 10),
            orderIds = emptyList()
        )
    }

    @Test
    fun `archivo vacio no rompe nada`() {
        assertTrue(TradeCalendar.byDay(emptyList()).isEmpty())
        assertTrue(TradeCalendar.closed(emptyList()).isEmpty())
        assertTrue(TradeCalendar.filter(emptyList()).isEmpty())
        assertTrue(TradeCalendar.pairs(emptyList()).isEmpty())
        assertTrue(TradeCalendar.brokers(emptyList()).isEmpty())

        val metrics = TradeCalendar.metrics(emptyList())
        assertEquals(0.0, metrics.net, 0.0)
        assertEquals(0, metrics.operations)
        assertEquals(0.0, metrics.winRate, 0.0)
        assertNull(metrics.bestDay)
        assertNull(metrics.worstDay)
        assertNull(metrics.profitFactor)
        assertEquals(0.0, metrics.drawdown, 0.0)
        assertEquals(0, metrics.winningStreak)
        assertEquals(0, metrics.losingStreak)
        assertEquals(0.0, TradeCalendar.summary(emptyMap(), 2026, 11).net, 0.0)
        assertEquals(0.0, TradeCalendar.weeks(emptyMap(), 2026, 11)[0].net, 0.0)
    }

    @Test
    fun `los dias sin operaciones no aparecen`() {
        val days = TradeCalendar.byDay(listOf(row(3), row(5)), lima)

        assertEquals(listOf(LocalDate.of(2026, 11, 3), LocalDate.of(2026, 11, 5)), days.keys.sorted())
        assertEquals(1, days[LocalDate.of(2026, 11, 3)]!!.count)
    }

    @Test
    fun `cambio de mes no mezcla los meses`() {
        val days = TradeCalendar.byDay(listOf(row(30, month = 10), row(3)), lima)

        assertEquals(1, TradeCalendar.summary(days, 2026, 10).operations)
        assertEquals(1, TradeCalendar.summary(days, 2026, 11).operations)
        assertEquals(0, TradeCalendar.summary(days, 2026, 12).operations)
        assertEquals(9.0, TradeCalendar.summary(days, 2026, 10).net, 1e-9)
    }

    @Test
    fun `el neto es el pnl menos la comision`() {
        val days = TradeCalendar.byDay(listOf(row(3, pnl = 10.0, fee = 1.5)), lima)
        assertEquals(8.5, days[LocalDate.of(2026, 11, 3)]!!.net, 1e-9)
    }

    @Test
    fun `un rebate suma al neto`() {
        val days = TradeCalendar.byDay(listOf(row(3, pnl = 10.0, fee = -0.5)), lima)
        assertEquals(10.5, days[LocalDate.of(2026, 11, 3)]!!.net, 1e-9)
    }

    @Test
    fun `el dia es la fecha local del cierre`() {
        // 23:30 en Lima (UTC-5) es 04:30 del dia siguiente en UTC
        val close = ms(6, hour = 23, minute = 30, zone = lima)
        val operation = row(3, closeAt = close)

        assertEquals(
            LocalDate.of(2026, 11, 6),
            TradeCalendar.closeDate(operation, lima)
        )
        assertEquals(
            LocalDate.of(2026, 11, 7),
            TradeCalendar.closeDate(operation, ZoneOffset.UTC)
        )
    }

    @Test
    fun `una parcial cuenta en el dia de su ultimo cierre`() {
        val days = TradeCalendar.byDay(
            listOf(row(3, state = "Parcial", closeAt = ms(5))),
            lima
        )

        assertEquals(listOf(LocalDate.of(2026, 11, 5)), days.keys.toList())
        assertEquals(1, days[LocalDate.of(2026, 11, 5)]!!.count)
        assertEquals(9.0, days[LocalDate.of(2026, 11, 5)]!!.net, 1e-9)
    }

    @Test
    fun `las operaciones abiertas no cuentan`() {
        val rows = listOf(row(3, closeAt = 0L, state = "Abierta"))

        assertTrue(TradeCalendar.byDay(rows, lima).isEmpty())
        assertTrue(TradeCalendar.closed(rows, lima).isEmpty())
        assertEquals(0, TradeCalendar.metrics(rows, lima).operations)
    }

    @Test
    fun `metricas del periodo`() {
        val metrics = TradeCalendar.metrics(
            listOf(
                row(1, pnl = 10.0, fee = 1.0),
                row(2, pnl = -4.0, fee = 1.0),
                row(3, pnl = -3.0, fee = 1.0),
                row(4, pnl = 2.0, fee = 1.0)
            ),
            lima
        )

        assertEquals(1.0, metrics.net, 1e-9)
        assertEquals(4, metrics.operations)
        assertEquals(2, metrics.winners)
        assertEquals(0.5, metrics.winRate, 1e-9)
        assertEquals(LocalDate.of(2026, 11, 1) to 9.0, metrics.bestDay)
        assertEquals(LocalDate.of(2026, 11, 2) to -5.0, metrics.worstDay)
        assertEquals(10.0 / 9.0, metrics.profitFactor!!, 1e-9)
        assertEquals(1, metrics.winningStreak)
        assertEquals(2, metrics.losingStreak)
        // acumulado 9, 4, 0, 1: la mayor caida es de 9 a 0
        assertEquals(-9.0, metrics.drawdown, 1e-9)
        assertEquals(4.0, metrics.fee, 1e-9)
    }

    @Test
    fun `un dia sin operaciones interrumpe la racha`() {
        val metrics = TradeCalendar.metrics(
            listOf(row(1, pnl = 10.0, fee = 0.0), row(3, pnl = 10.0, fee = 0.0)),
            lima
        )
        assertEquals(1, metrics.winningStreak)
    }

    @Test
    fun `profit factor infinito sin perdidas`() {
        val metrics = TradeCalendar.metrics(listOf(row(1, pnl = 10.0, fee = 0.0)), lima)
        assertEquals(Double.POSITIVE_INFINITY, metrics.profitFactor!!, 0.0)
    }

    @Test
    fun `desglose por broker`() {
        val metrics = TradeCalendar.metrics(
            listOf(
                row(1, exchange = TradeBrokers.MEXC, pnl = 10.0, fee = 1.0),
                row(2, exchange = TradeBrokers.BITUNIX, pnl = -4.0, fee = 1.0),
                row(3, exchange = TradeBrokers.MEXC, pnl = 5.0, fee = 1.0)
            ),
            lima
        )

        val mexc = metrics.byBroker[TradeBrokers.MEXC]!!
        assertEquals(13.0, mexc.net, 1e-9)
        assertEquals(2, mexc.operations)
        assertEquals(2, mexc.winners)
        val bitunix = metrics.byBroker[TradeBrokers.BITUNIX]!!
        assertEquals(-5.0, bitunix.net, 1e-9)
        assertEquals(0, bitunix.winners)
    }

    @Test
    fun `filtro por broker y por par`() {
        val rows = listOf(
            row(1, exchange = TradeBrokers.MEXC, symbol = "BTC_USDT"),
            row(2, exchange = TradeBrokers.BINGX, symbol = "ETH_USDT"),
            row(3, exchange = TradeBrokers.MEXC, symbol = "ETH_USDT")
        )

        assertEquals(2, TradeCalendar.filter(rows, broker = TradeBrokers.MEXC).size)
        assertEquals(2, TradeCalendar.filter(rows, symbol = "ETH_USDT").size)
        assertEquals(1, TradeCalendar.filter(rows, TradeBrokers.MEXC, "ETH_USDT").size)
        assertEquals(3, TradeCalendar.filter(rows).size)
        assertEquals(listOf("BTC_USDT", "ETH_USDT"), TradeCalendar.pairs(rows))
        assertEquals(listOf(TradeBrokers.BINGX, TradeBrokers.MEXC), TradeCalendar.brokers(rows))
    }

    @Test
    fun `las celdas del mes empiezan en lunes`() {
        val cells = TradeCalendar.daysOfMonth(2026, 11)

        assertEquals(42, cells.size)
        assertEquals(LocalDate.of(2026, 10, 26), cells.first())
        assertEquals(LocalDate.of(2026, 12, 6), cells.last())
        assertEquals(35, TradeCalendar.daysOfMonth(2026, 2).size)
    }

    @Test
    fun `totales por semana`() {
        val days = TradeCalendar.byDay(listOf(row(3), row(9), row(30, month = 10)), lima)
        val weeks = TradeCalendar.weeks(days, 2026, 11)

        assertEquals(0.0, weeks[0].net, 0.0)
        assertEquals(9.0, weeks[1].net, 0.0)
        assertEquals(9.0, weeks[2].net, 0.0)
        assertEquals(0.0, weeks[3].net, 0.0)
        // el 30 de octubre no entra en ninguna semana de noviembre
        assertEquals(18.0, weeks.sumOf { it.net }, 1e-9)
    }

    @Test
    fun `la curva acumula los dias del mes`() {
        val points = TradeCalendar.curve(
            listOf(
                row(1, pnl = 10.0, fee = 0.0),
                row(3, pnl = -4.0, fee = 0.0),
                row(30, month = 10)
            ),
            2026,
            11,
            lima
        )

        assertEquals(
            listOf(LocalDate.of(2026, 11, 1) to 10.0, LocalDate.of(2026, 11, 3) to 6.0),
            points
        )
        assertTrue(TradeCalendar.curve(listOf(row(30, month = 10)), 2026, 11, lima).isEmpty())
    }

    @Test
    fun `csv con una fila por operacion y el total`() {
        val text = TradeCalendar.toCsv(
            listOf(
                row(3, pnl = 10.0, fee = 1.0),
                row(4, exchange = TradeBrokers.BINGX, symbol = "ETH_USDT", pnl = -4.0, fee = 2.0)
            ),
            lima
        )
        val lines = text.trim().split("\n")

        assertEquals(4, lines.size)
        assertTrue(lines[1].contains("2026-11-03"))
        assertTrue(lines[1].contains("MEXC"))
        assertTrue(lines[1].endsWith("10;1;9"))
        assertTrue(lines[2].contains("BingX"))
        assertTrue(lines.last().startsWith("TOTAL"))
        assertTrue(lines.last().endsWith("6;3;3"))
    }

    @Test
    fun `csv usa punto decimal`() {
        val text = TradeCalendar.toCsv(listOf(row(3, pnl = 1234.5, fee = 0.25)), lima)
        val fields = text.trim().split("\n")[1].split(";")

        assertEquals("1234.5", fields[8])
        assertEquals("0.25", fields[9])
        assertTrue(!text.contains(","))
    }

    @Test
    fun `csv sin operaciones solo tiene encabezado y total`() {
        val lines = TradeCalendar.toCsv(emptyList(), lima).trim().split("\n")

        assertTrue(lines[0].startsWith("Cierre;Hora;Par"))
        assertTrue(lines.last().startsWith("TOTAL"))
    }
}
