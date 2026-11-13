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

// Cliente de MEXC Futures.
// (V) mexc.py: firma, envelopes, endpoints y decoradores
class MexcTradeClient(
    private val apiKey: String,
    private val secret: String,
    override val httpClient: OkHttpClient = TradeHttp.mexcClient(),
    override val baseUrl: String = "https://contract.mexc.com",
    private val clock: () -> Long = { System.currentTimeMillis() }
) : TradeBrokerClient(TradeBrokers.MEXC) {

    // ------------------------------------------------------------------ firma
    private fun timestamp(): String = clock().toString()

    private fun headers(ts: String, payload: String): Map<String, String> = mapOf(
        "ApiKey" to apiKey,
        "Request-Time" to ts,
        "Signature" to TradeMexcSigner.sign(secret, apiKey, ts, payload)
    )

    // Desenvuelve `{success, code, message, data}`. El WAF de MEXC puede
    // responder 403/418/429 sin JSON: eso es un bloqueo, no un error de negocio.
    private fun data(response: TradeResponse): JsonElement? {
        val root = parseJsonObject(response.body)
        if (root == null) {
            if (response.code == 403 || response.code == 418 || response.code == 429) {
                throw TradeBrokerError(
                    "HTTP ${response.code}: peticion bloqueada (WAF o limite). Reintenta en unos segundos.",
                    code = response.code,
                    broker = exchange
                )
            }
            throw TradeBrokerError(
                "HTTP ${response.code}: respuesta no JSON",
                code = response.code,
                broker = exchange
            )
        }
        if (root.boolOrNull("success") != true) throw businessError(root)
        return root.get("data")
    }

    private fun unwrap(response: TradeResponse): JsonObject? =
        data(response)?.takeIf { it.isJsonObject }?.asJsonObject

    // Consulta privada: va firmada con ApiKey, Request-Time y Signature.
    private suspend fun getData(path: String, params: Map<String, Any?> = emptyMap()): JsonElement? {
        val ts = timestamp()
        val qs = TradeMexcSigner.queryString(params)
        val response = get(path, qs.toQueryMap(), headers(ts, qs))
        return data(response)
    }

    // Endpoints publicos de MEXC: sin ApiKey ni firma (el escritorio tampoco los firma).
    // Asi un key vencida no impide ver precios ni el catalogo.
    private suspend fun getPublic(path: String, params: Map<String, Any?> = emptyMap()): JsonElement? {
        val qs = TradeMexcSigner.queryString(params)
        val response = get(path, qs.toQueryMap())
        return data(response)
    }

    // KEEP: lo usan las fases de escritura (M2+); la firma del body se prueba desde ya
    suspend fun postJson(path: String, payload: JsonObject): JsonObject? {
        val ts = timestamp()
        val body = payload.toString()
        val response = post(path, body, headers(ts, body))
        return unwrap(response)
    }

    // ---------------------------------------------------------------- publico
    suspend fun ticker(symbol: String): TradeTicker {
        val data = getPublic("/api/v1/contract/ticker", mapOf("symbol" to TradeSymbols.mexc(symbol)))
            ?.takeIf { it.isJsonObject }?.asJsonObject
            ?: throw TradeBrokerError("MEXC no devolvio el ticker.", broker = exchange)
        return TradeTicker(
            symbol = TradeSymbols.display(symbol),
            price = data.num("lastPrice"),
            changePct = data.num("riseFallRate") * 100.0
        )
    }

    // Catalogo de contratos operables por API (state 0 y apiAllowed).
    // El catalogo no alimenta el cache del contrato individual: las tasas y
    // precisiones pueden diferir y el endpoint individual es el que manda.
    suspend fun contracts(): Map<String, MarketContract> {
        val response = get("/api/v1/contract/detail")
        val rows = data(response)?.rows().orEmpty()
        val out = LinkedHashMap<String, MarketContract>()
        for (row in rows) {
            val state = row.num("state", default = -1.0)
            val allowed = row.boolOrNull("apiAllowed") ?: false
            if (state != 0.0 || !allowed) continue
            val symbol = row.str("symbol")
            if (symbol.isEmpty()) continue
            out[symbol] = MarketContract(
                symbol = symbol,
                baseCoin = row.str("baseCoin"),
                quoteCoin = row.str("quoteCoin"),
                baseCoinName = row.str("baseCoinName"),
                quoteCoinName = row.str("quoteCoinName"),
                displayNameEn = row.str("displayNameEn"),
                contractSize = row.num("contractSize", default = 1.0),
                maxLeverage = row.num("maxLeverage").toInt(),
                priceScale = row.num("priceScale").toInt(),
                minVol = row.num("minVol", default = 1.0),
                volUnit = row.num("volUnit", default = 1.0)
            )
        }
        return out
    }

    // Contrato individual: es el que manda para tasas y precisiones.
    suspend fun contract(symbol: String): MarketContract {
        val data = getPublic("/api/v1/contract/detail", mapOf("symbol" to TradeSymbols.mexc(symbol)))
            ?.takeIf { it.isJsonObject }?.asJsonObject
            ?: throw TradeBrokerError("MEXC no devolvio el contrato de $symbol.", broker = exchange)
        return MarketContract(
            symbol = data.str("symbol").ifEmpty { TradeSymbols.mexc(symbol) },
            baseCoin = data.str("baseCoin"),
            quoteCoin = data.str("quoteCoin"),
            baseCoinName = data.str("baseCoinName"),
            quoteCoinName = data.str("quoteCoinName"),
            displayNameEn = data.str("displayNameEn"),
            contractSize = data.num("contractSize", default = 1.0),
            maxLeverage = data.num("maxLeverage").toInt(),
            priceScale = data.num("priceScale").toInt(),
            minVol = data.num("minVol", default = 1.0),
            volUnit = data.num("volUnit", default = 1.0)
        )
    }

    // ---------------------------------------------------------------- privado
    suspend fun positions(): List<TradePosition> {
        val rows = getData("/api/v1/private/position/open_positions")?.rows().orEmpty()
        return rows.map { row ->
            val positionType = row.num("positionType", default = 1.0).toInt()
            TradePosition(
                exchange = exchange,
                symbol = TradeSymbols.display(row.str("symbol")),
                side = if (positionType == 1) "LONG" else "SHORT",
                qty = row.num("holdVol"),
                entryPrice = row.num("holdAvgPrice"),
                markPrice = row.num("markPrice"),
                pnl = row.num("unRealizedPnl"),
                leverage = row.num("leverage", default = 1.0).toInt(),
                liqPrice = row.num("liquidatePrice"),
                marginMode = if (row.num("openType", default = 1.0).toInt() == 1) "Aislado" else "Cruzado",
                tp = 0.0,
                sl = 0.0,
                positionId = row.str("positionId"),
                fee = row.num("totalFee"),
                funding = row.num("holdFee"),
                openedAt = row.num("createTime").toLong()
            )
        }
    }

    suspend fun openOrders(): List<TradeOpenOrder> {
        val rows = getData(
            "/api/v1/private/order/list/open_orders",
            mapOf("page_num" to 1, "page_size" to 20)
        )?.rows().orEmpty()
        return rows.map { row ->
            val side = row.num("side", default = 1.0).toInt()
            TradeOpenOrder(
                exchange = exchange,
                symbol = TradeSymbols.display(row.str("symbol")),
                side = if (side == 1 || side == 4) "LONG" else "SHORT",
                type = if (row.num("type", default = 5.0).toInt() == 1) "Limite" else "Mercado",
                qty = row.num("vol"),
                price = row.num("price"),
                status = row.str("state"),
                timeMs = row.num("createTime").toLong(),
                tp = row.num("takeProfitPrice"),
                sl = row.num("stopLossPrice"),
                orderId = row.str("orderId")
            )
        }
    }

    suspend fun history(page: Int = 1, size: Int = 50): List<HistoryOrder> {
        val rows = getData(
            "/api/v1/private/order/list/history_orders",
            mapOf("page_num" to page, "page_size" to size)
        )?.rows().orEmpty()
        return rows.map { row ->
            HistoryOrder(
                exchange = exchange,
                symbol = TradeSymbols.display(row.str("symbol")),
                side = row.num("side", default = 1.0).toInt(),
                qty = row.num("dealVol", "vol"),
                price = row.num("dealAvgPrice", "price"),
                pnl = row.num("profit"),
                fee = row.num("totalFee"),
                timeMs = row.num("createTime").toLong(),
                positionId = row.str("positionId").ifEmpty { null },
                orderId = row.str("orderId").ifEmpty { null }
            )
        }
    }

    suspend fun assets(): List<TradeBalance> {
        val rows = getData("/api/v1/private/account/assets")?.rows().orEmpty()
        return rows.map { row ->
            TradeBalance(
                exchange = exchange,
                asset = row.str("currency"),
                equity = row.num("equity", "cashBalance"),
                available = row.num("availableBalance"),
                unrealizedPnl = row.num("unrealizedProfit")
            )
        }
    }

    // MEXC manda el funding en fraccion (0,0001 = 0,01 %)
    suspend fun funding(symbol: String): TradeFunding {
        val row = getData("/api/v1/contract/funding_rate", mapOf("symbol" to TradeSymbols.mexc(symbol)))
            ?.rows()?.firstOrNull()
            ?: return TradeFunding(0.0, 0.0, 8)
        return TradeFunding(
            rate = row.num("fundingRate"),
            nextAtSeconds = row.num("nextSettleTime") / 1000.0,
            cycleHours = row.num("collectCycle", default = 8.0).toInt()
        )
    }

    // Error de negocio de MEXC, con el codigo y el texto de la tabla.
    private fun businessError(root: JsonObject): TradeBrokerError {
        val code = root.get("code")
        val codeInt = if (code != null && code.isJsonPrimitive && code.asJsonPrimitive.isNumber) {
            code.asInt
        } else {
            null
        }
        val message = TradeErrors.MEXC[codeInt]
            ?: root.str("message").takeIf { it.isNotEmpty() }
            ?: "code=${code?.asString ?: "?"}"
        return TradeBrokerError(message, code = codeInt, broker = exchange)
    }
}

// "k=v&k2=v2" -> mapa de params para la URL (los valores van sin codificar:
// la firma se calcula sobre el texto crudo, igual que en el escritorio)
internal fun String.toQueryMap(): Map<String, String> {
    if (isEmpty()) return emptyMap()
    val out = LinkedHashMap<String, String>()
    for (pair in split("&")) {
        val index = pair.indexOf('=')
        if (index <= 0) continue
        out[pair.substring(0, index)] = pair.substring(index + 1)
    }
    return out
}
