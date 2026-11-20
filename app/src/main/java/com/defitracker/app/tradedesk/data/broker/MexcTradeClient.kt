package com.defitracker.app.tradedesk.data.broker

import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.TradeSizing
import com.defitracker.app.tradedesk.domain.TradeSymbols
import com.defitracker.app.tradedesk.domain.model.HistoryOrder
import com.defitracker.app.tradedesk.domain.model.MarketContract
import com.defitracker.app.tradedesk.domain.model.TradeBalance
import com.defitracker.app.tradedesk.domain.model.TradeCloseIntent
import com.defitracker.app.tradedesk.domain.model.TradeFunding
import com.defitracker.app.tradedesk.domain.model.TradeMarginIntent
import com.defitracker.app.tradedesk.domain.model.TradeOpenIntent
import com.defitracker.app.tradedesk.domain.model.TradeOpenOrder
import com.defitracker.app.tradedesk.domain.model.TradeOrderResult
import com.defitracker.app.tradedesk.domain.model.TradePosition
import com.defitracker.app.tradedesk.domain.model.TradeStop
import com.defitracker.app.tradedesk.domain.model.TradeTicker
import com.defitracker.app.tradedesk.domain.model.TradeTpslIntent
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import okhttp3.OkHttpClient
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

// Cliente de MEXC Futures.
// (V) mexc.py: firma, envelopes, endpoints y decoradores
class MexcTradeClient(
    private val apiKey: String,
    private val secret: String,
    override val httpClient: OkHttpClient = TradeHttp.mexcClient(),
    override val baseUrl: String = "https://contract.mexc.com",
    private val clock: () -> Long = { System.currentTimeMillis() }
) : TradeBrokerClient(TradeBrokers.MEXC) {

    // El contrato individual se cachea por par: lo pide cada apertura.
    private val contractCache = ConcurrentHashMap<String, MarketContract>()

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
                volUnit = row.num("volUnit", default = 1.0),
                volScale = row.num("volScale", default = 0.0).toInt(),
                maxVol = row.num("maxVol", default = 0.0)
            )
        }
        return out
    }

    // Contrato individual: es el que manda para tasas y precisiones.
    // Se cachea: cada apertura vuelve a preguntar el contrato del par.
    suspend fun contract(symbol: String): MarketContract {
        val clave = TradeSymbols.mexc(symbol)
        contractCache[clave]?.let { return it }
        val data = getPublic("/api/v1/contract/detail", mapOf("symbol" to clave))
            ?.takeIf { it.isJsonObject }?.asJsonObject
            ?: throw TradeBrokerError("MEXC no devolvio el contrato de $symbol.", broker = exchange)
        val contract = MarketContract(
            symbol = data.str("symbol").ifEmpty { clave },
            baseCoin = data.str("baseCoin"),
            quoteCoin = data.str("quoteCoin"),
            baseCoinName = data.str("baseCoinName"),
            quoteCoinName = data.str("quoteCoinName"),
            displayNameEn = data.str("displayNameEn"),
            contractSize = data.num("contractSize", default = 1.0),
            maxLeverage = data.num("maxLeverage").toInt(),
            priceScale = data.num("priceScale").toInt(),
            minVol = data.num("minVol", default = 1.0),
            volUnit = data.num("volUnit", default = 1.0),
            volScale = data.num("volScale", default = 0.0).toInt(),
            maxVol = data.num("maxVol", default = 0.0)
        )
        contractCache[clave] = contract
        return contract
    }

    // ---------------------------------------------------------------- privado
    suspend fun positions(): List<TradePosition> {
        val rows = getData("/api/v1/private/position/open_positions")?.rows().orEmpty()
        return rows.map { row ->
            val positionType = row.num("positionType", default = 1.0).toInt()
            val holdVol = row.num("holdVol")
            val entry = row.num("holdAvgPrice")
            // `open_positions` no manda el precio de marca: se deriva del PnL
            val mark = row.num("markPrice").takeIf { it > 0.0 } ?: run {
                val contrato = runCatching { contract(row.str("symbol")) }.getOrNull()
                val coins = holdVol * (contrato?.contractSize ?: 1.0)
                val signo = if (positionType == 1) 1.0 else -1.0
                if (coins > 0.0) entry + (row.num("unRealizedPnl") / coins) * signo else 0.0
            }
            TradePosition(
                exchange = exchange,
                symbol = TradeSymbols.display(row.str("symbol")),
                side = if (positionType == 1) "LONG" else "SHORT",
                qty = holdVol,
                entryPrice = entry,
                markPrice = mark,
                pnl = row.num("unRealizedPnl"),
                leverage = row.num("leverage", default = 1.0).toInt(),
                liqPrice = row.num("liquidatePrice"),
                marginMode = if (row.num("openType", default = 1.0).toInt() == 1) "Aislado" else "Cruzado",
                tp = 0.0,
                sl = 0.0,
                positionId = row.str("positionId"),
                fee = row.num("totalFee"),
                funding = row.num("holdFee"),
                margin = row.num("im"),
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
            val contrato = runCatching { contract(row.str("symbol")) }.getOrNull()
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
                orderId = row.str("orderId"),
                leverage = row.num("leverage", default = 1.0).toInt(),
                contractSize = contrato?.contractSize ?: 1.0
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

    // ------------------------------------------------------------------ escritura
    // Cantidad que se enviaria con ese nocional (DRY-RUN y resumen).
    suspend fun sizeFor(symbol: String, notional: Double, price: Double): Double =
        TradeSizing.mexcVol(contract(symbol), notional, price)

    // Abrir a mercado o limite. (V) mexc.py: open_market
    suspend fun openOrder(intent: TradeOpenIntent): TradeOrderResult {
        val contract = contract(intent.symbol)
        val escala = maxOf(0, contract.priceScale)
        val precioLimite = intent.price ?: 0.0
        val limite = precioLimite > 0.0
        val px = if (limite) {
            BigDecimal.valueOf(precioLimite).setScale(escala, RoundingMode.HALF_EVEN).toDouble()
        } else {
            intent.refPrice.takeIf { it > 0.0 } ?: ticker(intent.symbol).price
        }
        val vol = TradeSizing.mexcVol(contract, intent.notional, px)
        val payload = JsonObject()
        payload.addProperty("symbol", TradeSymbols.mexc(intent.symbol))
        payload.addProperty("price", BigDecimal.valueOf(px).setScale(escala, RoundingMode.HALF_EVEN))
        payload.addProperty("vol", BigDecimal.valueOf(vol).setScale(maxOf(0, contract.volScale), RoundingMode.HALF_EVEN))
        payload.addProperty("side", if (intent.side == "LONG") 1 else 3)
        payload.addProperty("type", if (limite) 1 else 5)
        payload.addProperty("openType", intent.openType)
        payload.addProperty("leverage", intent.leverage)
        payload.addProperty("externalOid", UUID.randomUUID().toString().replace("-", "").take(24))
        if (intent.tp != null || intent.sl != null) {
            payload.addProperty("priceProtect", 0)
            payload.addProperty("profitTrend", 1)
            payload.addProperty("lossTrend", 1)
            intent.tp?.let { payload.addProperty("takeProfitPrice", it) }
            intent.sl?.let { payload.addProperty("stopLossPrice", it) }
        }
        val data = postJson("/api/v1/private/order/create", payload)
        return TradeOrderResult(data?.str("orderId") ?: "?", vol, px)
    }

    // Cerrar una posicion (total o parcial). (V) mexc.py: close_position
    suspend fun closeOrder(intent: TradeCloseIntent): TradeOrderResult {
        val contract = contract(intent.symbol)
        val escala = maxOf(0, contract.priceScale)
        val precioLimite = intent.price ?: 0.0
        val limite = precioLimite > 0.0
        val hold = if (intent.holdQty > 0.0) intent.holdQty else intent.qty
        val vol = if (intent.qty > 0.0) intent.qty else hold
        if (vol <= 0.0 || vol > hold) {
            throw TradeBrokerError(
                "Cantidad a cerrar invalida: $vol de $hold contratos.",
                broker = exchange
            )
        }
        val px = if (limite) {
            BigDecimal.valueOf(precioLimite).setScale(escala, RoundingMode.HALF_EVEN).toDouble()
        } else {
            intent.refPrice.takeIf { it > 0.0 } ?: ticker(intent.symbol).price
        }
        val payload = JsonObject()
        payload.addProperty("symbol", TradeSymbols.mexc(intent.symbol))
        payload.addProperty("price", BigDecimal.valueOf(px).setScale(escala, RoundingMode.HALF_EVEN))
        payload.addProperty("vol", BigDecimal.valueOf(vol).setScale(maxOf(0, contract.volScale), RoundingMode.HALF_EVEN))
        // 4 cierra long / 2 cierra short
        payload.addProperty("side", if (intent.side == "LONG") 4 else 2)
        payload.addProperty("type", if (limite) 1 else 5)
        payload.addProperty("openType", intent.openType)
        payload.addProperty("externalOid", UUID.randomUUID().toString().replace("-", "").take(24))
        val data = postJson("/api/v1/private/order/create", payload)
        return TradeOrderResult(data?.str("orderId") ?: "?", vol, px)
    }

    // Cerrar todas las posiciones del broker. (V) mexc.py: close_all
    suspend fun closeAll() {
        postJson("/api/v1/private/position/close_all", JsonObject())
    }

    // ------------------------------------------------- M3: TP/SL, margen, ordenes
    // TP/SL vigentes: `open_positions` no los trae, viven en otro endpoint y se
    // cruzan por `positionId`. (V) mexc.py: tpsl_list
    suspend fun stops(): List<TradeStop> {
        val rows = getData(
            "/api/v1/private/stoporder/list/orders",
            mapOf("is_finished" to 0, "page_num" to 1, "page_size" to 100)
        )?.rows().orEmpty()
        return rows.mapNotNull { row ->
            val id = row.str("id")
            if (id.isEmpty()) return@mapNotNull null
            TradeStop(
                exchange = exchange,
                id = id,
                positionId = row.str("positionId"),
                symbol = TradeSymbols.display(row.str("symbol")),
                tp = row.num("takeProfitPrice"),
                sl = row.num("stopLossPrice")
            )
        }
    }

    // Poner el TP/SL de una posicion. (V) mexc.py: tpsl_place
    suspend fun placeTpsl(intent: TradeTpslIntent) {
        val payload = JsonObject()
        payload.addProperty("positionId", intent.positionId.toLong())
        payload.addProperty("vol", BigDecimal.valueOf(intent.qty).setScale(8, RoundingMode.HALF_EVEN))
        payload.addProperty("lossTrend", 1)
        payload.addProperty("profitTrend", 1)
        payload.addProperty("priceProtect", 0)
        intent.tp?.let {
            payload.addProperty("takeProfitPrice", it)
            // 0 = TP a mercado
            payload.addProperty("takeProfitType", 0)
        }
        intent.sl?.let {
            payload.addProperty("stopLossPrice", it)
            payload.addProperty("stopLossType", 0)
        }
        postJson("/api/v1/private/stoporder/place", payload)
    }

    // Cancelar un stop. El body es un array de objetos, no un objeto.
    // (V) mexc.py: tpsl_cancel
    suspend fun cancelStop(stopId: String) {
        val item = JsonObject()
        item.addProperty("stopPlanOrderId", stopId.toLong())
        val body = JsonArray().apply { add(item) }
        postAny("/api/v1/private/stoporder/cancel", body)
    }

    // Cancelar ordenes: **array de ids como texto**, no `{"orderIds": [...]}`
    // (con el objeto MEXC responde 600). (V) mexc.py: cancel
    suspend fun cancelOrders(orders: List<Pair<String, String>>) {
        val ids = orders.map { it.first }.filter { it.isNotEmpty() }
        if (ids.isEmpty()) return
        postAny("/api/v1/private/order/cancel", JsonArray().apply { ids.forEach { add(it) } })
    }

    // MEXC no tiene cancelar-todo: se cancelan las vivas de una sola vez.
    suspend fun cancelAllOrders() {
        cancelOrders(openOrders().map { it.orderId to it.symbol })
    }

    // Margen: `type` ADD/SUB y `amount` siempre positivo. (V) mexc.py: change_margin
    suspend fun changeMargin(intent: TradeMarginIntent) {
        val payload = JsonObject()
        payload.addProperty("positionId", intent.positionId.toLong())
        payload.addProperty("amount", BigDecimal.valueOf(intent.amount).setScale(8, RoundingMode.HALF_EVEN))
        payload.addProperty("type", if (intent.add) "ADD" else "SUB")
        postJson("/api/v1/private/position/change_margin", payload)
    }

    // Reverse nativo y atomico. (V) mexc.py: reverse
    suspend fun reverse(position: TradePosition) {
        val payload = JsonObject()
        payload.addProperty("symbol", TradeSymbols.mexc(position.symbol))
        payload.addProperty("positionId", position.positionId.toLong())
        payload.addProperty("vol", BigDecimal.valueOf(position.qty).setScale(8, RoundingMode.HALF_EVEN))
        postJson("/api/v1/private/position/reverse", payload)
    }

    // POST con cualquier JSON (arrays incluidos). (V) mexc.py: _post
    private suspend fun postAny(path: String, payload: JsonElement): JsonElement? {
        val ts = timestamp()
        val body = payload.toString()
        return data(post(path, body, headers(ts, body)))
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
