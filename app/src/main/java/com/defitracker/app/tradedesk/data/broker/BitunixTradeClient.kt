package com.defitracker.app.tradedesk.data.broker

import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.TradeSymbols
import com.defitracker.app.tradedesk.domain.model.HistoryOrder
import com.defitracker.app.tradedesk.domain.model.MarketContract
import com.defitracker.app.tradedesk.domain.model.TradeBalance
import com.defitracker.app.tradedesk.domain.model.TradeFunding
import com.defitracker.app.tradedesk.domain.model.TradeOpenOrder
import com.defitracker.app.tradedesk.domain.model.TradePosition
import com.defitracker.app.tradedesk.domain.model.TradeTicker
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import okhttp3.OkHttpClient
import java.util.UUID
import kotlin.math.abs

// Cliente de Bitunix Futures.
// (V) bitunix.py: firma doble SHA-256, envelope `code`, filas y decoradores
class BitunixTradeClient(
    private val apiKey: String,
    private val secret: String,
    override val httpClient: OkHttpClient = TradeHttp.client(),
    override val baseUrl: String = "https://fapi.bitunix.com",
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val nonce: () -> String = { UUID.randomUUID().toString().replace("-", "") }
) : TradeBrokerClient(TradeBrokers.BITUNIX) {

    // ------------------------------------------------------------------ firma
    private fun headers(params: Map<String, Any?>, body: String): Map<String, String> {
        val n = nonce()
        val ts = clock().toString()
        // Bitunix firma los params SIN separadores: "id1uid200".
        val firma = TradeBitunixSigner.concatParams(params)
        return mapOf(
            "api-key" to apiKey,
            "nonce" to n,
            "timestamp" to ts,
            "sign" to TradeBitunixSigner.sign(secret, apiKey, n, ts, firma, body)
        )
    }

    // Bitunix responde HTTP 200 tambien en los errores: el codigo va en el cuerpo.
    private fun data(response: TradeResponse): JsonElement? {
        val root = parseJsonObject(response.body)
            ?: throw TradeBrokerError("HTTP ${response.code}", broker = exchange)
        if (response.code !in 200..299) {
            throw TradeBrokerError("HTTP ${response.code}", code = response.code, broker = exchange)
        }
        if (!isOk(root)) throw businessError(root)
        return root.get("data")
    }

    private fun unwrap(response: TradeResponse): JsonObject? =
        data(response)?.takeIf { it.isJsonObject }?.asJsonObject

    // Toda peticion va firmada, las publicas incluidas: sin las cabeceras
    // Bitunix responde `code 1` / "A system error occurred." en vez de los datos.
    // (V) bitunix.py: _get firma siempre que haya key
    private suspend fun signedGet(path: String, params: Map<String, Any?> = emptyMap()): TradeResponse {
        val limpio = params.filterValues { it != null }
        val cabeceras = if (apiKey.isEmpty()) emptyMap() else headers(limpio, "")
        return get(path, limpio.mapValues { it.value.toString() }, cabeceras)
    }

    private suspend fun getData(path: String, params: Map<String, Any?> = emptyMap()): JsonObject? =
        unwrap(signedGet(path, params))

    // ---------------------------------------------------------------- publico
    suspend fun ticker(symbol: String): TradeTicker {
        val data = getData(
            "/api/v1/futures/market/tickers",
            mapOf("symbols" to TradeSymbols.bitunix(symbol))
        )
        val row = data?.get("tickers")?.rows()?.firstOrNull()
            ?: data?.rows()?.firstOrNull()
            ?: return TradeTicker(TradeSymbols.display(symbol), 0.0, 0.0)
        val last = row.num("lastPrice")
        val open = row.num("open")
        val change = if (open > 0.0) (last - open) / open * 100.0 else 0.0
        return TradeTicker(TradeSymbols.display(symbol), last, change)
    }

    // Catalogo de pares operables por API: los que estan OPEN y aceptan API.
    // (V) session.py: symbolStatus == "OPEN" and isApiSupported
    suspend fun contracts(): Map<String, MarketContract> {
        val response = signedGet("/api/v1/futures/market/trading_pairs")
        val out = LinkedHashMap<String, MarketContract>()
        for (row in data(response)?.rows().orEmpty()) {
            if (row.str("symbolStatus").uppercase() != "OPEN") continue
            if (row.boolOrNull("isApiSupported") != true) continue
            val symbol = TradeSymbols.bitunix(row.str("symbol"))
            if (symbol.isEmpty()) continue
            out[symbol] = MarketContract(
                symbol = symbol,
                baseCoin = row.str("base"),
                quoteCoin = row.str("quote"),
                contractSize = 1.0,
                maxLeverage = row.num("maxLeverage", default = 1.0).toInt(),
                priceScale = row.num("quotePrecision", default = 4.0).toInt(),
                qtyStep = row.num("minTradeVolume", default = 0.0001)
            )
        }
        return out
    }

    // ---------------------------------------------------------------- privado
    suspend fun positions(): List<TradePosition> {
        val response = signedGet("/api/v1/futures/position/get_pending_positions")
        return data(response)?.rows().orEmpty().map { row ->
            val isLong = row.str("side").uppercase() == "BUY"
            TradePosition(
                exchange = exchange,
                symbol = TradeSymbols.display(row.str("symbol")),
                side = if (isLong) "LONG" else "SHORT",
                qty = row.num("qty", "vol", "positionAmt"),
                entryPrice = row.num("avgOpenPrice", "entryPrice", "avgPrice"),
                markPrice = row.num("markPrice", "lastPrice"),
                pnl = row.num("unrealizedPNL", "unrealizedPnl", "unrealisedPnl"),
                leverage = row.num("leverage", default = 1.0).toInt(),
                liqPrice = row.num("liqPrice", "liquidatePrice"),
                marginMode = "Aislado",
                tp = 0.0,
                sl = 0.0,
                positionId = row.str("positionId").ifEmpty { row.str("id") },
                fee = abs(row.num("fee", "totalFee")),
                funding = abs(row.num("funding")),
                openedAt = row.num("ctime", "createTime").toLong()
            )
        }
    }

    suspend fun openOrders(): List<TradeOpenOrder> {
        val response = signedGet("/api/v1/futures/trade/get_pending_orders")
        return data(response)?.rows().orEmpty().map { row ->
            val isLong = row.str("side").uppercase() == "BUY"
            TradeOpenOrder(
                exchange = exchange,
                symbol = TradeSymbols.display(row.str("symbol")),
                side = if (isLong) "LONG" else "SHORT",
                type = if (row.str("orderType").uppercase() == "LIMIT") "Limite" else "Mercado",
                qty = row.num("qty", "quantity"),
                price = row.num("price"),
                status = row.str("status"),
                timeMs = row.num("ctime", "createTime").toLong(),
                tp = row.num("tpPrice", "takeProfitPrice"),
                sl = row.num("slPrice", "stopLossPrice"),
                orderId = row.str("orderId")
            )
        }
    }

    suspend fun history(limit: Int = 50, skip: Int = 0): List<HistoryOrder> {
        val response = signedGet(
            "/api/v1/futures/trade/get_history_orders",
            mapOf("limit" to limit, "skip" to skip)
        )
        return data(response)?.rows().orEmpty().map { row ->
            val isBuy = row.str("side").uppercase() == "BUY"
            // reduceOnly ausente: se usa el PnL realizado para saber si cerraba.
            val reduceOnly = row.boolOrNull("reduceOnly")
            val side = if (reduceOnly == null) {
                if (isBuy) 1 else 3
            } else if (reduceOnly) {
                if (isBuy) 2 else 4
            } else {
                if (isBuy) 1 else 3
            }
            HistoryOrder(
                exchange = exchange,
                symbol = TradeSymbols.display(row.str("symbol")),
                side = side,
                qty = row.num("qty", "vol"),
                price = row.num("avgPrice", "price", "dealAvgPrice"),
                pnl = row.num("profit", "realizedPNL", "realisedPNL"),
                fee = row.num("totalFee", "fee"),
                timeMs = row.num("ctime", "createTime").toLong(),
                reduceOnly = reduceOnly,
                orderId = row.str("orderId").ifEmpty { null }
            )
        }
    }

    suspend fun assets(): List<TradeBalance> {
        val response = signedGet("/api/v1/futures/account")
        return data(response)?.rows().orEmpty().map { row ->
            val available = row.num("available")
            TradeBalance(
                exchange = exchange,
                asset = row.str("marginCoin"),
                equity = available + row.num("margin") + row.num("frozen"),
                available = available,
                unrealizedPnl = row.num("unrealizedPNL", "unrealizedPnl")
            )
        }
    }

    // Bitunix manda el funding en PORCENTAJE ("0.01" = 0,01 %): se divide entre 100.
    suspend fun funding(symbol: String): TradeFunding {
        val response = signedGet(
            "/api/v1/futures/market/funding_rate",
            mapOf("symbol" to TradeSymbols.bitunix(symbol))
        )
        val row = data(response)?.takeIf { it.isJsonObject }?.asJsonObject
        val next = row?.num("nextFundingTime") ?: 0.0
        return TradeFunding(
            rate = (row?.num("fundingRate") ?: 0.0) / 100.0,
            nextAtSeconds = if (next > 0.0) next / 1000.0 else 0.0,
            cycleHours = (row?.num("fundingInterval") ?: 8.0).toInt()
        )
    }

    private fun isOk(root: JsonObject): Boolean {
        val code = root.get("code") ?: return false
        if (!code.isJsonPrimitive) return false
        return code.asString == "0"
    }

    private fun businessError(root: JsonObject): TradeBrokerError {
        val code = root.get("code")
        val codeText = code?.takeIf { it.isJsonPrimitive }?.asString ?: ""
        val text = root.str("msg", "message").takeIf { it.isNotEmpty() } ?: ""
        return TradeBrokerError(
            "$codeText: $text".trim(),
            code = code?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asInt,
            broker = exchange
        )
    }
}
