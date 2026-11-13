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
import kotlin.math.abs

// Cliente de BingX (futuros USDT-M, solo v2).
// (V) bingx.py + bingx_comun.py: la firma viaja como parametro `signature`
class BingxTradeClient(
    private val apiKey: String,
    private val secret: String,
    override val httpClient: OkHttpClient = TradeHttp.client(),
    override val baseUrl: String = "https://open-api.bingx.com",
    private val clock: () -> Long = { System.currentTimeMillis() }
) : TradeBrokerClient(TradeBrokers.BINGX) {

    // ------------------------------------------------------------------ firma
    private fun signedParams(params: Map<String, Any?>): Map<String, String> =
        TradeBingxSigner.signedParams(secret, params, clock().toString())

    private fun headers(): Map<String, String> = mapOf("X-BX-APIKEY" to apiKey)

    // BingX responde HTTP 200 con el error en el cuerpo (`code` != "0").
    private fun data(response: TradeResponse): JsonElement? {
        val root = parseJsonObject(response.body)
            ?: throw TradeBrokerError("respuesta ilegible (${response.code})", broker = exchange)
        val code = root.get("code")
        val codeText = code?.takeIf { it.isJsonPrimitive }?.asString ?: ""
        if (codeText != "0") {
            if (codeText == "100419") {
                throw TradeBrokerError(
                    TradeErrors.ipNotAuthorized(exchange),
                    code = 100419,
                    broker = exchange
                )
            }
            val message = root.str("msg").takeIf { it.isNotEmpty() } ?: ""
            throw TradeBrokerError(
                "$codeText $message".trim(),
                code = codeText.toIntOrNull(),
                broker = exchange
            )
        }
        return root.get("data")
    }

    private fun unwrap(response: TradeResponse): JsonObject? =
        data(response)?.takeIf { it.isJsonObject }?.asJsonObject

    private suspend fun getData(
        path: String,
        params: Map<String, Any?> = emptyMap(),
        signed: Boolean = true
    ): JsonObject? {
        val query = if (signed) signedParams(params) else params.mapValues { it.value.toString() }
        val response = get(path, query, if (signed) headers() else emptyMap())
        return unwrap(response)
    }

    // ---------------------------------------------------------------- publico
    suspend fun ticker(symbol: String): TradeTicker {
        val data = getData(
            "/openApi/swap/v2/quote/ticker",
            mapOf("symbol" to TradeSymbols.bingx(symbol)),
            signed = false
        )
        val row = data?.get("ticker")?.rows()?.firstOrNull()
            ?: data?.rows()?.firstOrNull()
            ?: return TradeTicker(TradeSymbols.display(symbol), 0.0, 0.0)
        val last = row.num("lastPrice", "price")
        val previous = row.num("openPrice").takeIf { it > 0.0 } ?: last
        val change = if (previous > 0.0) (last - previous) / previous * 100.0 else 0.0
        return TradeTicker(TradeSymbols.display(symbol), last, change)
    }

    // Catalogo de contratos operables por API: status 1 y apiStateOpen, solo USDT.
    // (V) session.py: status == "1" and apiStateOpen
    suspend fun contracts(): Map<String, MarketContract> {
        val response = get("/openApi/swap/v2/quote/contracts")
        val out = LinkedHashMap<String, MarketContract>()
        for (row in data(response)?.rows().orEmpty()) {
            if (row.str("status") != "1") continue
            if (row.boolOrNull("apiStateOpen") != true) continue
            val symbol = TradeSymbols.bingx(row.str("symbol"))
            if (symbol.isEmpty()) continue
            if (!symbol.endsWith("-USDT")) continue
            out[TradeSymbols.display(symbol)] = MarketContract(
                symbol = TradeSymbols.display(symbol),
                baseCoin = symbol.substringBefore('-'),
                quoteCoin = symbol.substringAfter('-', "USDT"),
                contractSize = 1.0,
                maxLeverage = row.num("maxLeverage").toInt(),
                priceScale = row.num("pricePrecision", default = 2.0).toInt(),
                minQty = row.num("tradeMinQuantity", "tradeMinLimit", default = 0.0001),
                minNotional = row.num("tradeMinUSDT", default = 2.0)
            )
        }
        return out
    }

    // ---------------------------------------------------------------- privado
    suspend fun positions(): List<TradePosition> {
        val response = get("/openApi/swap/v2/user/positions", signedParams(emptyMap()), headers())
        return data(response)?.rows().orEmpty().mapNotNull { row ->
            val amount = row.num("positionAmt", "positionAmount")
            if (amount == 0.0) return@mapNotNull null
            val side = row.str("positionSide").uppercase().ifEmpty {
                if (amount >= 0.0) "LONG" else "SHORT"
            }
            TradePosition(
                exchange = exchange,
                symbol = TradeSymbols.display(row.str("symbol")),
                side = if (side == "SHORT") "SHORT" else "LONG",
                qty = abs(amount),
                entryPrice = row.num("avgPrice", "openPrice"),
                markPrice = row.num("markPrice"),
                pnl = row.num("unrealizedProfit", "unrealizedPnl"),
                leverage = leverageOf(row.str("leverage")),
                liqPrice = row.num("liquidationPrice", "liqPrice"),
                marginMode = if (row.str("marginMode").uppercase() == "CROSSED") "Cruzado" else "Aislado",
                tp = row.get("takeProfit")?.takeIf { it.isJsonObject }?.asJsonObject?.num("price", "stopPrice") ?: 0.0,
                sl = row.get("stopLoss")?.takeIf { it.isJsonObject }?.asJsonObject?.num("price", "stopPrice") ?: 0.0,
                positionId = row.str("positionId"),
                fee = 0.0,
                funding = 0.0,
                openedAt = row.num("updateTime", "createTime").toLong()
            )
        }
    }

    suspend fun openOrders(): List<TradeOpenOrder> {
        val response = get("/openApi/swap/v2/trade/openOrders", signedParams(emptyMap()), headers())
        return data(response)?.rows().orEmpty().map { row ->
            val isLong = row.str("positionSide").uppercase() != "SHORT"
            TradeOpenOrder(
                exchange = exchange,
                symbol = TradeSymbols.display(row.str("symbol")),
                side = if (isLong) "LONG" else "SHORT",
                type = if (row.str("type").uppercase() == "LIMIT") "Limite" else "Mercado",
                qty = row.num("quantity", "origQty"),
                price = row.num("price"),
                status = row.str("status"),
                timeMs = row.num("time", "createTime", "updateTime").toLong(),
                tp = row.num("takeProfitPrice", "tpPrice"),
                sl = row.num("stopLossPrice", "slPrice"),
                orderId = row.str("orderId")
            )
        }
    }

    suspend fun history(limit: Int = 50, skip: Int = 0): List<HistoryOrder> {
        val params = mapOf("limit" to (limit + skip))
        val response = get("/openApi/swap/v2/trade/allOrders", signedParams(params), headers())
        val rows = data(response)?.rows().orEmpty().drop(skip)
        return rows.map { row ->
            val isLong = row.str("positionSide").uppercase() != "SHORT"
            val reduceOnly = row.boolOrNull("reduceOnly")
            val side = when {
                reduceOnly == null -> if (isLong) 1 else 3
                reduceOnly -> if (isLong) 4 else 2
                else -> if (isLong) 1 else 3
            }
            HistoryOrder(
                exchange = exchange,
                symbol = TradeSymbols.display(row.str("symbol")),
                side = side,
                qty = row.num("quantity", "origQty"),
                price = row.num("avgPrice", "price"),
                pnl = row.num("profit", "realizedPNL"),
                fee = abs(row.num("commission", "fee")),
                timeMs = row.num("time", "createTime", "updateTime").toLong(),
                reduceOnly = reduceOnly,
                orderId = row.str("orderId").ifEmpty { null }
            )
        }
    }

    suspend fun assets(): List<TradeBalance> {
        val response = get("/openApi/swap/v2/user/balance", signedParams(emptyMap()), headers())
        val data = data(response)
        val balance = data?.takeIf { it.isJsonObject }?.asJsonObject?.get("balance")
            ?.takeIf { it.isJsonObject }?.asJsonObject
        val rows = balance?.let { listOf(it) } ?: data?.rows().orEmpty()
        return rows.map { row ->
            TradeBalance(
                exchange = exchange,
                asset = row.str("asset", "currency"),
                equity = row.num("equity", "balance"),
                available = row.num("availableMargin", "balance", "equity"),
                unrealizedPnl = row.num("unrealizedProfit")
            )
        }
    }

    // BingX no expone la tasa de funding en un endpoint publico simple.
    suspend fun funding(symbol: String): TradeFunding = TradeFunding(0.0, 0.0, 8)

    // BingX manda el apalancamiento como "10X"
    private fun leverageOf(value: String): Int {
        val text = value.trim().uppercase().removeSuffix("X")
        return text.toDoubleOrNull()?.toInt() ?: 1
    }
}
