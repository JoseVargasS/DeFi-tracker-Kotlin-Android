package com.defitracker.app.tradedesk.domain

import com.defitracker.app.tradedesk.domain.model.OperationRow
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

// Agregacion del historial por dia para la pestana Calendario.
//
// Modulo puro: sin red y sin disco. Toma las filas que ya trajo el historial y
// las agrupa por dia de cierre.
//
// Reglas (documentadas en AGENTS.md):
// - solo cuenta la operacion con cierre (`cierre` > 0): las abiertas no cuentan;
// - el dia es la fecha **local** del ultimo cierre (la del sistema);
// - el neto es PnL menos fee, igual que la columna Neto del Historial;
// - una operacion cerrada en partes cuenta **entera** el dia de su ultimo cierre;
// - el calendario solo conoce lo que la app ya cargo: no pide nada.
// (V) calendario.py
object TradeCalendar {

    val DIAS = listOf("Lun", "Mar", "Mie", "Jue", "Vie", "Sab", "Dom")
    val MESES = listOf(
        "enero", "febrero", "marzo", "abril", "mayo", "junio",
        "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre"
    )

    // Totales de un dia
    data class DayInfo(
        val date: LocalDate,
        var net: Double = 0.0,
        var pnl: Double = 0.0,
        var fee: Double = 0.0,
        var count: Int = 0,
        val rows: MutableList<OperationRow> = mutableListOf()
    )

    data class MonthTotal(
        var net: Double = 0.0,
        var pnl: Double = 0.0,
        var fee: Double = 0.0,
        var operations: Int = 0,
        var days: Int = 0
    )

    data class WeekTotal(val label: String, var net: Double = 0.0, var operations: Int = 0)

    data class BrokerTotal(
        var net: Double = 0.0,
        var fee: Double = 0.0,
        var operations: Int = 0,
        var winners: Int = 0
    )

    data class Metrics(
        val net: Double,
        val pnl: Double,
        val fee: Double,
        val operations: Int,
        val winners: Int,
        val winRate: Double,
        val bestDay: Pair<LocalDate, Double>?,
        val worstDay: Pair<LocalDate, Double>?,
        val profitFactor: Double?,
        val winningStreak: Int,
        val losingStreak: Int,
        val drawdown: Double,
        val byBroker: Map<String, BrokerTotal>
    )

    // Fecha local del ultimo cierre de la operacion; null si sigue abierta.
    fun closeDate(row: OperationRow, zone: ZoneId = ZoneId.systemDefault()): LocalDate? {
        if (row.closedAt <= 0L) return null
        return try {
            Instant.ofEpochMilli(row.closedAt).atZone(zone).toLocalDate()
        } catch (_: Exception) {
            null
        }
    }

    // Las operaciones con cierre: [(fecha local, fila)].
    fun closed(rows: List<OperationRow>, zone: ZoneId = ZoneId.systemDefault()): List<Pair<LocalDate, OperationRow>> =
        rows.mapNotNull { row ->
            val day = closeDate(row, zone)
            if (day == null) null else day to row
        }

    // Filtra por broker y por par (los dos filtros son opcionales).
    fun filter(rows: List<OperationRow>, broker: String? = null, symbol: String? = null): List<OperationRow> =
        rows.filter { row ->
            (broker.isNullOrEmpty() || row.exchange == broker) &&
                (symbol.isNullOrEmpty() || row.symbol == symbol)
        }

    // Las operaciones cerradas dentro del mes.
    fun inMonth(rows: List<OperationRow>, year: Int, month: Int, zone: ZoneId = ZoneId.systemDefault()): List<OperationRow> =
        closed(rows, zone)
            .filter { (day, _) -> day.year == year && day.monthValue == month }
            .map { it.second }

    // Simbolos presentes en lo cargado, ordenados.
    fun pairs(rows: List<OperationRow>): List<String> =
        rows.map { it.symbol }.filter { it.isNotEmpty() }.distinct().sorted()

    // Brokers presentes en lo cargado, ordenados.
    fun brokers(rows: List<OperationRow>): List<String> =
        rows.map { it.exchange }.filter { it.isNotEmpty() }.distinct().sorted()

    // Agrupa las operaciones cerradas por dia.
    fun byDay(rows: List<OperationRow>, zone: ZoneId = ZoneId.systemDefault()): Map<LocalDate, DayInfo> {
        val days = LinkedHashMap<LocalDate, DayInfo>()
        for ((day, row) in closed(rows, zone)) {
            val info = days.getOrPut(day) { DayInfo(day) }
            info.net += TradePnl.netOperation(row.pnl, row.fee)
            info.pnl += row.pnl
            info.fee += row.fee
            info.count += 1
            info.rows.add(row)
        }
        return days
    }

    // Las celdas del mes, empezando en lunes: 35 o 42 dias.
    fun daysOfMonth(year: Int, month: Int): List<LocalDate> {
        val first = LocalDate.of(year, month, 1)
        val last = YearMonth.of(year, month).atEndOfMonth()
        val start = first.minusDays(first.dayOfWeek.value.toLong() - 1L)
        val end = last.plusDays(7L - last.dayOfWeek.value.toLong())
        val out = mutableListOf<LocalDate>()
        var day = start
        while (!day.isAfter(end)) {
            out.add(day)
            day = day.plusDays(1)
        }
        return out
    }

    // [(etiqueta, fechas)] de las semanas (lunes a domingo) que tocan el mes.
    fun weeksOfMonth(year: Int, month: Int): List<Pair<String, List<LocalDate>>> {
        val dates = daysOfMonth(year, month)
        val out = mutableListOf<Pair<String, List<LocalDate>>>()
        var index = 0
        while (index < dates.size) {
            val week = dates.subList(index, minOf(index + 7, dates.size))
            out.add("S${index / 7 + 1}" to week)
            index += 7
        }
        return out
    }

    // Total del mes visible.
    fun summary(days: Map<LocalDate, DayInfo>, year: Int, month: Int): MonthTotal {
        var total = MonthTotal()
        for ((day, info) in days) {
            if (day.year != year || day.monthValue != month) continue
            total.net += info.net
            total.pnl += info.pnl
            total.fee += info.fee
            total.operations += info.count
            total.days += 1
        }
        return total
    }

    // Totales por semana: solo cuentan los dias del mes visible.
    fun weeks(days: Map<LocalDate, DayInfo>, year: Int, month: Int): List<WeekTotal> =
        weeksOfMonth(year, month).map { (label, dates) ->
            val total = WeekTotal(label)
            for (day in dates) {
                val info = days[day] ?: continue
                if (day.year != year || day.monthValue != month) continue
                total.net += info.net
                total.operations += info.count
            }
            total
        }

    // Curva acumulada del mes: [(fecha, acumulado)], solo los dias con operaciones.
    fun curve(rows: List<OperationRow>, year: Int, month: Int, zone: ZoneId = ZoneId.systemDefault()): List<Pair<LocalDate, Double>> {
        val days = byDay(rows, zone)
        var accumulated = 0.0
        val out = mutableListOf<Pair<LocalDate, Double>>()
        for (day in days.keys.sorted()) {
            if (day.year != year || day.monthValue != month) continue
            accumulated += days[day]!!.net
            out.add(day to accumulated)
        }
        return out
    }

    // Racha mas larga de dias seguidos con el mismo signo.
    // Un dia sin operaciones interrumpe la racha (los dias van seguidos en el calendario).
    private fun streak(days: Map<LocalDate, DayInfo>, order: List<LocalDate>, sign: Int): Int {
        var best = 0
        var current = 0
        var previous: LocalDate? = null
        for (day in order) {
            val info = days[day] ?: continue
            if (sign * info.net > 0) {
                current = if (previous == day.minusDays(1)) current + 1 else 1
            } else {
                current = 0
            }
            best = maxOf(best, current)
            previous = day
        }
        return best
    }

    // Las metricas del periodo (las que muestra el panel de la derecha).
    fun metrics(rows: List<OperationRow>, zone: ZoneId = ZoneId.systemDefault()): Metrics {
        val days = byDay(rows, zone)
        val order = days.keys.sorted()
        val closedRows = closed(rows, zone)
        val nets = closedRows.map { TradePnl.netOperation(it.second.pnl, it.second.fee) }
        val winners = nets.count { it > 0.0 }
        val wins = nets.filter { it > 0.0 }.sum()
        val losses = nets.filter { it < 0.0 }.sum()
        var accumulated = 0.0
        var peak = 0.0
        var drop = 0.0
        for (day in order) {
            accumulated += days[day]!!.net
            peak = maxOf(peak, accumulated)
            drop = maxOf(drop, peak - accumulated)
        }
        var best: Pair<LocalDate, Double>? = null
        var worst: Pair<LocalDate, Double>? = null
        if (order.isNotEmpty()) {
            val bestDay = order.maxBy { days[it]!!.net }
            val worstDay = order.minBy { days[it]!!.net }
            best = bestDay to days[bestDay]!!.net
            worst = worstDay to days[worstDay]!!.net
        }
        val byBroker = LinkedHashMap<String, BrokerTotal>()
        for ((_, row) in closedRows) {
            val net = TradePnl.netOperation(row.pnl, row.fee)
            val info = byBroker.getOrPut(row.exchange) { BrokerTotal() }
            info.net += net
            info.fee += row.fee
            info.operations += 1
            if (net > 0.0) info.winners += 1
        }
        val profitFactor = if (losses != 0.0) wins / abs(losses) else if (wins != 0.0) Double.POSITIVE_INFINITY else null
        return Metrics(
            net = nets.sum(),
            pnl = closedRows.sumOf { it.second.pnl },
            fee = closedRows.sumOf { it.second.fee },
            operations = nets.size,
            winners = winners,
            winRate = if (nets.isNotEmpty()) winners.toDouble() / nets.size else 0.0,
            bestDay = best,
            worstDay = worst,
            profitFactor = profitFactor,
            winningStreak = streak(days, order, 1),
            losingStreak = streak(days, order, -1),
            drawdown = -drop,
            byBroker = byBroker
        )
    }

    // El periodo en CSV: una fila por operacion y una fila TOTAL.
    // Separador `;` y punto decimal (así lo abre Excel en espanol sin romper los numeros).
    fun toCsv(rows: List<OperationRow>, zone: ZoneId = ZoneId.systemDefault()): String {
        val out = StringBuilder()
        out.append(
            listOf(
                "Cierre", "Hora", "Par", "Broker", "Lado", "Tamano (USDT)",
                "Entrada", "Salida", "PnL", "Fee", "Neto"
            ).joinToString(";") { quote(it) }
        ).append("\n")
        var totalPnl = 0.0
        var totalFee = 0.0
        var totalNet = 0.0
        for ((day, row) in closed(rows, zone).sortedBy { it.first }) {
            val moment = Instant.ofEpochMilli(row.closedAt).atZone(zone)
            val net = TradePnl.netOperation(row.pnl, row.fee)
            totalPnl += row.pnl
            totalFee += row.fee
            totalNet += net
            val fields = listOf(
                day.toString(),
                moment.format(DateTimeFormatter.ofPattern("HH:mm", Locale.US)),
                row.symbol,
                TradeBrokers.title(row.exchange),
                row.side,
                number(row.qty * row.entry),
                number(row.entry),
                number(row.exit),
                number(row.pnl),
                number(row.fee),
                number(net)
            )
            out.append(fields.joinToString(";") { quote(it) }).append("\n")
        }
        out.append(
            listOf(
                "TOTAL", "", "", "", "", "", "", "",
                number(totalPnl), number(totalFee), number(totalNet)
            ).joinToString(";") { quote(it) }
        ).append("\n")
        return out.toString()
    }

    // Numero para el CSV: sin separador de miles y con punto decimal.
    private fun number(value: Double): String {
        if (value == 0.0) return "0"
        val text = String.format(Locale.US, "%.10g", value)
        // Python quita los ceros de cola; Java no
        return if (text.contains('.')) text.trimEnd('0').trimEnd('.') else text
    }

    private fun quote(field: String): String {
        if (field.none { it == ';' || it == '"' || it == '\n' || it == '\r' }) return field
        return "\"" + field.replace("\"", "\"\"") + "\""
    }
}
