package com.defitracker.app.tradedesk.domain

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// Fechas de la mesa: `dd/mm hh:mm`, como el escritorio.
// (V) qt/formato.py: cuando
object TradeDates {

    private val formato: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM HH:mm")

    fun whenAt(ms: Long): String {
        if (ms <= 0L) return "—"
        return try {
            Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(formato)
        } catch (_: Exception) {
            "—"
        }
    }
}
