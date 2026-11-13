package com.defitracker.app.tradedesk.domain

import com.defitracker.app.tradedesk.domain.model.MarketContract

// Filtro puro del buscador de pares: sin red, solo el catalogo ya pedido
// y el texto del usuario. (V) pairs.py
object TradePairs {

    val FAVORITOS: List<String> = listOf("BTC_USDT", "ETH_USDT", "SOL_USDT", "XRP_USDT")

    // USDT primero, luego prefijo exacto, luego "contiene"
    fun filterMarkets(
        markets: Map<String, MarketContract>,
        text: String,
        limit: Int = 60
    ): List<MarketContract> {
        val query = text.trim().uppercase().replace("-", "_").replace("/", "_")
        val items = markets.values.toList()

        if (query.isEmpty()) {
            val top = FAVORITOS.mapNotNull { markets[it] }
            val seen = top.map { it.symbol }.toSet()
            val rest = items.filter { it.symbol !in seen && it.isUsdt }
            return top + rest.take(limit)
        }

        val starts = mutableListOf<MarketContract>()
        val contains = mutableListOf<MarketContract>()
        for (c in items) {
            val base = c.baseCoin.uppercase()
            if (c.symbol.startsWith(query) || base == query) {
                starts.add(c)
            } else if (query in c.symbol || query in c.displayName.uppercase()) {
                // se busca tambien por el nombre del broker: "gold" encuentra GOLD(XAU)USDT
                contains.add(c)
            }
        }

        // orden estable: los pares USDT primero dentro de cada grupo
        starts.sortBy { if (it.isUsdt) 0 else 1 }
        contains.sortBy { if (it.isUsdt) 0 else 1 }
        return (starts + contains).take(limit)
    }
}
