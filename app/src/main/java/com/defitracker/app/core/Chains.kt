package com.defitracker.app.core

// Cadenas de CoinStats: un solo id, nombre y orden para Balances e Historial.
// El nombre es la llave de `ChainColors`, por eso no se escribe a mano en otra parte.
object Chains {
    data class Chain(val id: String, val name: String)

    const val BASE = "Base"
    const val ETHEREUM = "Ethereum"
    const val BSC = "BSC"
    const val POLYGON = "Polygon"
    const val ARBITRUM = "Arbitrum"
    const val OPTIMISM = "Optimism"
    const val SOLANA = "Solana"

    val ALL: List<Chain> = listOf(
        Chain("base-wallet", BASE),
        Chain("ethereum", ETHEREUM),
        Chain("binancesmartchain", BSC),
        Chain("polygon", POLYGON),
        Chain("arbitrum", ARBITRUM),
        Chain("optimism", OPTIMISM),
        Chain("solana", SOLANA)
    )

    // posicion de la card/grupo; las cadenas desconocidas van al final
    fun rank(name: String?): Int =
        ALL.indexOfFirst { it.name == name }.let { if (it < 0) ALL.size else it }
}
