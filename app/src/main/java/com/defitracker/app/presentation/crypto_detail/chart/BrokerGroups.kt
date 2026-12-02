package com.defitracker.app.presentation.crypto_detail.chart

import com.defitracker.app.tradedesk.domain.TradePnl
import com.defitracker.app.tradedesk.domain.TradeSymbols
import com.defitracker.app.tradedesk.domain.model.TradePosition

// Un tag por (simbolo, lado). Con dos brokers en el mismo par el neto se suma y el tag
// se ancla al precio de entrada promedio: antes habia un tag por posicion y uno tapaba
// al otro (se veian como "B SHORT 8x" y "U SHORT 8x" encimados).
internal data class BrokerGroup(
    val key: String,                 // "BTCUSDT|SHORT"
    val symbol: String,
    val side: String,
    val positions: List<TradePosition>,
    val entry: Double,               // promedio ponderado por monedas
    val leverage: Int,               // la del primer broker, informativa
    val net: Double,                 // PnL menos fee y funding
    val initialMargin: Double,       // 0.0 si alguna posicion no tiene base
    val fee: Double,
    val funding: Double,
    val pct: Double?,                // net / margen inicial; null = "(—)"
    val tp: Double,                  // primer nivel puesto del grupo
    val sl: Double
)

internal fun brokerGroups(positions: List<TradePosition>, price: Double): List<BrokerGroup> =
    positions
        .groupBy { TradeSymbols.canonical(it.symbol) to it.side.uppercase() }
        .map { (clave, lista) ->
            val monedas = lista.map { it.qty * it.contractSize }
            val total = monedas.sum()
            val entrada = if (total > 0.0) {
                lista.mapIndexed { index, position -> position.entryPrice * monedas[index] }.sum() / total
            } else {
                lista.map { it.entryPrice }.average()
            }
            val margenes = lista.map { TradePnl.initialMargin(it) }
            val margen = if (margenes.all { it > 0.0 }) margenes.sum() else 0.0
            val neto = lista.sumOf { TradePnl.net(it, price) }
            BrokerGroup(
                key = "${clave.first}|${clave.second}",
                symbol = clave.first,
                side = clave.second,
                positions = lista,
                entry = entrada,
                leverage = lista.first().leverage,
                net = neto,
                initialMargin = margen,
                fee = lista.sumOf { it.fee },
                funding = lista.sumOf { it.funding },
                pct = if (margen > 0.0 && neto.isFinite()) neto / margen * 100.0 else null,
                tp = lista.map { it.tp }.firstOrNull { it > 0.0 } ?: 0.0,
                sl = lista.map { it.sl }.firstOrNull { it > 0.0 } ?: 0.0
            )
        }
        // orden estable: dos frames seguidos no cambian los tags de sitio
        .sortedBy { it.key }

// key del nivel "tocado" (el que muestra su ×). Gesto y dibujo comparten esta funcion:
// si uno de los dos la escribe distinto, la × deja de aparecer sin error de compilacion.
internal fun brokerLevelKey(groupKey: String, kind: String): String = "${groupKey}|$kind"
