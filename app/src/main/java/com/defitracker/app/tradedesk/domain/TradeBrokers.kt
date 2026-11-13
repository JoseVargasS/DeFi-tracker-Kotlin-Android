package com.defitracker.app.tradedesk.domain

import com.defitracker.app.core.Brokers

// Ids de la mesa: los nombres que usan las APIs privadas de cada broker.
// Los titulos visibles salen del catalogo unico de la app (core/Brokers.kt).
// (V) brokers.py: NOMBRES y TITULOS
object TradeBrokers {
    const val MEXC = "mexc"
    const val BITUNIX = "bitunix"
    const val BINGX = "bingx"

    val ALL: List<String> = listOf(MEXC, BITUNIX, BINGX)

    fun title(id: String?): String = when (id) {
        MEXC -> Brokers.MEXC
        BITUNIX -> Brokers.BITUNIX
        BINGX -> Brokers.BINGX
        else -> id.orEmpty()
    }
}
