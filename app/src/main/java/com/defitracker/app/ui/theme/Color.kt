package com.defitracker.app.ui.theme

import androidx.compose.ui.graphics.Color

import com.defitracker.app.core.Brokers
import com.defitracker.app.core.Chains

val Black = Color(0xFF000000)
val DarkGray = Color(0xFF0A0A0A)
val LightGray = Color(0xFF1A1A1A)
val BinanceGreen = Color(0xFF1ECB81)
val SurfaceColor = Color(0xFF121212)

// paleta compartida de la app: un solo lugar para acentos y superficies
val AppGreen = Color(0xFF1ECB81)
val AppRed = Color(0xFFF6465D)
val AppGold = Color(0xFFFFD60A)
val CardBg = Color(0xFF1A1D23)
val InputBg = Color(0xFF1E2026)
val SheetBg = Color(0xFF141518)
val LineDiv = Color(0xFF2A2E35)
// gris unico de texto secundario (antes 0xFFADB1B8 y 0xFF9AA0A8 sueltos)
val TextGray = Color(0xFF9AA0A8)

object ChartColors {
    val blue = Color(0xFF2196F3)
    val lightBlue = Color(0xFF64B5F6)
    val border = Color(0xFF3A3F47)
    val overlayBlack = Color(0x66000000)
    val darkOverlay = Color(0xB3000000)
    val activeSurface = Color(0xCC1A1D23)
    val activeGreen = Color(0xCC1ECB81)
    val activeRed = Color(0xCCF6465D)
    val sheetOverlay = Color(0xEE141518)

    const val BLUE_HEX = "#2196F3"
    const val GOLD_HEX = "#FFD60A"
    const val TEXT_SECONDARY_HEX = "#ADB1B8"
    const val CHART_GREEN_HEX = "#0ECB81"
    const val CHART_RED_HEX = "#EF5350"
    const val ORANGE_HEX = "#FF9800"
    const val CYAN_HEX = "#22D8EB"
    const val PINK_HEX = "#E91E63"
    const val PURPLE_HEX = "#B39DDB"
    const val CANDLE_SHADOW_HEX = "#F4F4F4"
    const val CARD_HEX = "#1A1D23"
    const val WHITE_HEX = "#FFFFFF"
    const val APP_GREEN_HEX = "#1ECB81"
    const val APP_RED_HEX = "#F6465D"
    // cajas SMC: el color es del lado, el alfa separa el OB (manda) del FVG
    const val SMC_BULL_HEX = "#26A69A"
    const val SMC_BEAR_HEX = "#EF5350"
    const val SMC_OB_FILL_ALPHA = 64
    const val SMC_FVG_FILL_ALPHA = 44
    const val SMC_OB_EDGE_ALPHA = 180
}

// colores de los chips de broker del buscador. No son colores oficiales: son tokens de UI,
// el orden y los strings viven en core/Brokers.kt
object BrokerColors {
    val Bitunix = Color(0xFF06B6D4)
    val BingX = Color(0xFF6366F1)
    val Binance = Color(0xFFF0B90B)
    val Mexc = Color(0xFF2EBD85)

    fun of(source: String?): Color = when (source) {
        Brokers.BITUNIX -> Bitunix
        Brokers.BINGX -> BingX
        Brokers.MEXC -> Mexc
        else -> Binance
    }
}

// colores de cadena: uno solo para Balances e Historial. Las llaves vienen de core/Chains.kt
object ChainColors {
    val Base = Color(0xFF0052FF)
    val Ethereum = Color(0xFF627EEA)
    val Bsc = Color(0xFFF3BA2F)
    val Polygon = Color(0xFF8247E5)
    val Arbitrum = Color(0xFF28A0F0)
    val Optimism = Color(0xFFFF4F4F)
    val Solana = Color(0xFF14F195)

    fun of(name: String?): Color = when (name) {
        Chains.BASE -> Base
        Chains.ETHEREUM -> Ethereum
        Chains.BSC -> Bsc
        Chains.POLYGON -> Polygon
        Chains.ARBITRUM -> Arbitrum
        Chains.OPTIMISM -> Optimism
        Chains.SOLANA -> Solana
        else -> Color.Gray
    }
}

// Monograma del par cuando no hay logo en ninguna fuente (commodities, indices de TradingView).
// El badge lo dibuja presentation/crypto_list/components/PairIcon.kt
object MonogramColors {
    val surface = Color(0xFF181A20)
    val text = Color(0xFFF2F4F8)
    val gold = Color(0xFFD8A64A)
    val violet = Color(0xFF8B7BE8)
    val cyan = Color(0xFF3FA7C4)
    val rose = Color(0xFFC65A7A)
    val slate = Color(0xFF74839A)
    val accents = listOf(cyan, violet, rose, slate, gold)
}
