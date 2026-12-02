package com.defitracker.app.tradedesk.data.broker

import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.TradeMarginModes
import com.defitracker.app.tradedesk.domain.TradeSizing
import com.defitracker.app.tradedesk.domain.TradeSymbols
import com.defitracker.app.tradedesk.domain.model.HistoryOrder
import com.defitracker.app.tradedesk.domain.model.MarketContract
import com.defitracker.app.tradedesk.domain.model.TradeBalance
import com.defitracker.app.tradedesk.domain.model.TradeCloseIntent
import com.defitracker.app.tradedesk.domain.model.TradeFunding
import com.defitracker.app.tradedesk.domain.model.TradeMarginIntent
import com.defitracker.app.tradedesk.domain.model.TradeModifyIntent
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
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

    // Contrato del par (cacheado): lo pide cada apertura.
    private val contractCache = ConcurrentHashMap<String, MarketContract>()
    // Modo de posicion: HEDGE o ONE_WAY. Define si la orden lleva `tradeSide`.
    @Volatile
    private var modoCache: String? = null
    // Apalancamiento ya puesto por par (60 s): no se reenvia en cada orden.
    private val leverageCache = ConcurrentHashMap<String, Pair<Int, Long>>()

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

    // POST firmado: la firma va sobre el JSON compacto del cuerpo.
    private suspend fun postJson(path: String, payload: JsonObject): JsonObject? {
        val body = payload.toString()
        return unwrap(post(path, body, headers(emptyMap(), body)))
    }

    // ---------------------------------------------------------------- publico
    suspend fun ticker(symbol: String): TradeTicker {
        // El endpoint real devuelve `data` como LISTA suelta, no como objeto:
        // se lee el elemento crudo y `rows()` acepta las dos formas. Con `getData`
        // (solo objetos) la lista se descartaba y la tarjeta se quedaba en "—".
        val response = signedGet(
            "/api/v1/futures/market/tickers",
            mapOf("symbols" to TradeSymbols.bitunix(symbol))
        )
        val row = data(response)?.rows()?.firstOrNull()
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
                // Bitunix firma los dos como el income: negativo = se pago,
                // positivo = entro (verificado en device: fee -0,9971 cobrada y
                // funding +0,6354 recibido). Se pasan al convenio de costo del
                // resto de la app (positivo = pagado) para que el neto reste.
                fee = -row.num("fee", "totalFee"),
                funding = -row.num("funding"),
                margin = row.num("margin", "im", "marginAmount"),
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
                orderId = row.str("orderId"),
                leverage = row.num("leverage", default = 1.0).toInt().coerceAtLeast(1),
                contractSize = 1.0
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

    // ------------------------------------------------------------------ escritura
    // Cantidad que se enviaria con ese nocional (DRY-RUN y resumen).
    suspend fun sizeFor(symbol: String, notional: Double, price: Double): Double {
        val contract = contract(symbol)
        val qty = TradeSizing.qty(contract.qtyStep, contract.qtyPrecision, notional, price)
        if (qty <= 0.0) throw TradeBrokerError("La cantidad quedo en 0: subí el tamaño", broker = exchange)
        return qty
    }

    // Contrato del par: el que manda para el step y las precisiones.
    suspend fun contract(symbol: String): MarketContract {
        val clave = TradeSymbols.bitunix(symbol)
        contractCache[clave]?.let { return it }
        val response = signedGet("/api/v1/futures/market/trading_pairs", mapOf("symbols" to clave))
        val row = data(response)?.rows()?.firstOrNull { TradeSymbols.canonical(it.str("symbol")) == clave }
            ?: throw TradeBrokerError("Bitunix no devolvio el contrato de $symbol.", broker = exchange)
        val contract = MarketContract(
            symbol = clave,
            baseCoin = row.str("base"),
            quoteCoin = row.str("quote"),
            contractSize = 1.0,
            maxLeverage = row.num("maxLeverage", default = 1.0).toInt(),
            priceScale = row.num("quotePrecision", default = 4.0).toInt(),
            qtyStep = row.num("minTradeVolume", default = 0.0001),
            qtyPrecision = row.num("basePrecision", default = 4.0).toInt()
        )
        contractCache[clave] = contract
        return contract
    }

    // HEDGE o ONE_WAY. Si la consulta falla se usa HEDGE (el escritorio igual).
    suspend fun positionMode(): String {
        modoCache?.let { return it }
        return try {
            val data = getData("/api/v1/futures/account/position_mode")
            val modo = data?.str("positionMode")?.uppercase()?.takeIf { it.isNotEmpty() } ?: "HEDGE"
            modoCache = modo
            modo
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            modoCache = "HEDGE"
            "HEDGE"
        }
    }

    // El apalancamiento ya puesto no se vuelve a poner (cada viaje cuesta).
    private suspend fun setLeverage(symbol: String, leverage: Int) {
        val clave = TradeSymbols.bitunix(symbol)
        val puesto = leverageCache[clave]
        val ahora = System.nanoTime() / 1_000_000L
        if (puesto != null && puesto.first == leverage && ahora - puesto.second < 60_000L) return
        val payload = JsonObject()
        payload.addProperty("symbol", clave)
        payload.addProperty("leverage", leverage)
        payload.addProperty("marginCoin", "USDT")
        postJson("/api/v1/futures/account/change_leverage", payload)
        leverageCache[clave] = leverage to ahora
    }

    // Abrir a mercado o limite. (V) bitunix.py: open_market
    suspend fun openOrder(intent: TradeOpenIntent): TradeOrderResult {
        val contract = contract(intent.symbol)
        val precioLimite = intent.price ?: 0.0
        val limite = precioLimite > 0.0
        val px = if (limite) {
            precioLimite
        } else {
            intent.refPrice.takeIf { it > 0.0 } ?: ticker(intent.symbol).price
        }
        if (px <= 0.0) throw TradeBrokerError("Sin precio para calcular la cantidad", broker = exchange)
        val qty = TradeSizing.qty(contract.qtyStep, contract.qtyPrecision, intent.notional, px)
        if (qty <= 0.0) throw TradeBrokerError("La cantidad quedo en 0: subí el tamaño", broker = exchange)
        setLeverage(intent.symbol, intent.leverage)
        val payload = JsonObject()
        payload.addProperty("symbol", TradeSymbols.bitunix(intent.symbol))
        payload.addProperty("qty", TradeSizing.decimalText(qty, 8))
        payload.addProperty("side", if (intent.side == "LONG") "BUY" else "SELL")
        payload.addProperty("orderType", if (limite) "LIMIT" else "MARKET")
        if (positionMode() == "HEDGE") payload.addProperty("tradeSide", "OPEN")
        if (limite) {
            payload.addProperty("price", TradeSizing.priceText(precioLimite, contract.priceScale))
            payload.addProperty("effect", "GTC")
        }
        intent.tp?.let {
            payload.addProperty("tpPrice", TradeSizing.priceText(it, contract.priceScale))
            payload.addProperty("tpStopType", "LAST_PRICE")
            payload.addProperty("tpOrderType", "MARKET")
        }
        intent.sl?.let {
            payload.addProperty("slPrice", TradeSizing.priceText(it, contract.priceScale))
            payload.addProperty("slStopType", "LAST_PRICE")
            payload.addProperty("slOrderType", "MARKET")
        }
        val data = postJson("/api/v1/futures/trade/place_order", payload)
        return TradeOrderResult(data?.str("orderId") ?: "?", qty, px)
    }

    // Cerrar una posicion. Sin cantidad ni precio va por `flash_close_position`
    // (mercado, total): es la via que no tiene la ambiguedad del `side`.
    // (V) bitunix.py: close_position
    suspend fun closeOrder(intent: TradeCloseIntent): TradeOrderResult {
        val contract = contract(intent.symbol)
        val precioLimite = intent.price ?: 0.0
        val limite = precioLimite > 0.0
        val hold = if (intent.holdQty > 0.0) intent.holdQty else intent.qty
        val qty = if (intent.qty > 0.0) intent.qty else hold
        if (qty <= 0.0 || qty > hold) {
            throw TradeBrokerError(
                "Cantidad a cerrar invalida: $qty de $hold monedas.",
                broker = exchange
            )
        }
        if (!limite && intent.qty <= 0.0) {
            val payload = JsonObject()
            payload.addProperty("positionId", intent.positionId)
            postJson("/api/v1/futures/trade/flash_close_position", payload)
            return TradeOrderResult(intent.positionId, qty, intent.refPrice)
        }
        val px = if (limite) precioLimite else (intent.refPrice.takeIf { it > 0.0 } ?: ticker(intent.symbol).price)
        val payload = JsonObject()
        payload.addProperty("symbol", TradeSymbols.bitunix(intent.symbol))
        payload.addProperty("qty", TradeSizing.decimalText(qty, 8))
        // BUY cierra long / SELL cierra short
        payload.addProperty("side", if (intent.side == "LONG") "BUY" else "SELL")
        payload.addProperty("orderType", if (limite) "LIMIT" else "MARKET")
        payload.addProperty("reduceOnly", true)
        payload.addProperty("positionId", intent.positionId)
        if (positionMode() == "HEDGE") payload.addProperty("tradeSide", "CLOSE")
        if (limite) {
            payload.addProperty("price", TradeSizing.priceText(precioLimite, contract.priceScale))
            payload.addProperty("effect", "GTC")
        }
        val data = postJson("/api/v1/futures/trade/place_order", payload)
        return TradeOrderResult(data?.str("orderId") ?: "?", qty, px)
    }

    // ------------------------------------------------- M3: TP/SL, margen, ordenes
    // TP/SL vigentes. Llegan partidos en dos registros (uno con `tpPrice` y otro
    // con `slPrice`) que se juntan por simbolo. (V) bitunix.py: tpsl_list
    suspend fun stops(): List<TradeStop> {
        val response = signedGet("/api/v1/futures/tpsl/get_pending_orders", emptyMap())
        val rows = data(response)?.rows().orEmpty()
        val porSimbolo = LinkedHashMap<String, TradeStop>()
        for (row in rows) {
            val clave = TradeSymbols.canonical(row.str("symbol"))
            if (clave.isEmpty()) continue
            val previo = porSimbolo[clave]
            porSimbolo[clave] = TradeStop(
                exchange = exchange,
                id = previo?.id?.takeIf { it.isNotEmpty() } ?: row.str("id", "orderId"),
                positionId = previo?.positionId?.takeIf { it.isNotEmpty() } ?: row.str("positionId"),
                symbol = TradeSymbols.display(clave),
                tp = row.num("tpPrice", "takeProfitPrice").takeIf { it > 0.0 } ?: (previo?.tp ?: 0.0),
                sl = row.num("slPrice", "stopLossPrice").takeIf { it > 0.0 } ?: (previo?.sl ?: 0.0)
            )
        }
        return porSimbolo.values.toList()
    }

    // TP/SL a nivel de posicion (sin `qty`): al dispararse cierra la posicion
    // entera. Exige al menos uno de los dos. (V) bitunix.py: tpsl_place
    suspend fun placeTpsl(intent: TradeTpslIntent) {
        val symbol = TradeSymbols.canonical(intent.symbol)
        val payload = JsonObject()
        payload.addProperty("symbol", symbol)
        payload.addProperty("positionId", intent.positionId)
        intent.tp?.let {
            payload.addProperty("tpPrice", TradeSizing.priceText(it, contract(intent.symbol).priceScale))
            payload.addProperty("tpStopType", "LAST_PRICE")
        }
        intent.sl?.let {
            payload.addProperty("slPrice", TradeSizing.priceText(it, contract(intent.symbol).priceScale))
            payload.addProperty("slStopType", "LAST_PRICE")
        }
        if (intent.tp == null && intent.sl == null) {
            throw TradeBrokerError("Hay que indicar un TP o un SL", broker = exchange)
        }
        postJson("/api/v1/futures/tpsl/position/place_order", payload)
    }

    // Cancelar un stop: hay que mandar el simbolo. (V) bitunix.py: tpsl_cancel
    suspend fun cancelStop(stopId: String, symbol: String) {
        val payload = JsonObject()
        payload.addProperty("symbol", TradeSymbols.canonical(symbol))
        payload.addProperty("orderId", stopId)
        postJson("/api/v1/futures/tpsl/cancel_order", payload)
    }

    // Cancelar ordenes: Bitunix pide el simbolo, asi que se agrupa por par.
    // (V) bitunix.py: cancel
    suspend fun cancelOrders(orders: List<Pair<String, String>>) {
        val porSimbolo = orders
            .filter { it.first.isNotEmpty() }
            .groupBy({ TradeSymbols.canonical(it.second) }, { it.first })
        for ((symbol, ids) in porSimbolo) {
            if (symbol.isEmpty() || ids.isEmpty()) continue
            val item = JsonArray()
            ids.forEach { id -> item.add(JsonObject().apply { addProperty("orderId", id) }) }
            val payload = JsonObject()
            payload.addProperty("symbol", symbol)
            payload.add("orderList", item)
            postJson("/api/v1/futures/trade/cancel_orders", payload)
        }
    }

    // Sin simbolo cancela todo. (V) bitunix.py: cancel_all
    suspend fun cancelAllOrders() {
        postJson("/api/v1/futures/trade/cancel_all_orders", JsonObject())
    }

    // El `amount` va con signo (negativo para quitar). (V) bitunix.py: change_margin
    suspend fun changeMargin(intent: TradeMarginIntent) {
        val delta = kotlin.math.abs(intent.amount) * if (intent.add) 1.0 else -1.0
        val payload = JsonObject()
        payload.addProperty("marginCoin", "USDT")
        payload.addProperty("amount", TradeSizing.decimalText(delta, 8))
        payload.addProperty("positionId", intent.positionId)
        payload.addProperty("symbol", TradeSymbols.canonical(intent.symbol))
        payload.addProperty("side", intent.side)
        postJson("/api/v1/futures/account/adjust_position_margin", payload)
    }

    // Modo de margen de la cuenta para ese par. Se lee antes de abrir: la orden
    // no lo lleva y usaria el que ya estaba. (V) get_leverage_and_margin_mode
    suspend fun marginMode(symbol: String): String {
        val data = getData(
            "/api/v1/futures/account/get_leverage_margin_mode",
            mapOf("symbol" to TradeSymbols.bitunix(symbol), "marginCoin" to "USDT")
        )
        val raw = data?.str("marginMode").orEmpty().uppercase()
        if (raw.isEmpty()) {
            throw TradeBrokerError("Bitunix no devolvio el modo de margen de $symbol.", broker = exchange)
        }
        return TradeMarginModes.fromBitunix(raw)
    }

    // Cambiar el modo de margen. Bitunix lo rechaza con posicion u orden abierta
    // en el par: ese error sube tal cual y el lote aborta el item.
    // (V) change_margin_mode
    suspend fun setMarginMode(symbol: String, mode: String) {
        val payload = JsonObject()
        payload.addProperty("marginMode", TradeMarginModes.bitunix(mode))
        payload.addProperty("symbol", TradeSymbols.bitunix(symbol))
        payload.addProperty("marginCoin", "USDT")
        postJson("/api/v1/futures/account/change_margin_mode", payload)
    }

    // No hay reverse nativo: se cierra a mercado y se abre la contraria. El
    // cierre va con `place_order` + reduceOnly y **no** con flash close: despues
    // de un flash close Bitunix rechaza la apertura del mismo par con 30016.
    // (V) bitunix.py: reverse
    suspend fun reverse(position: TradePosition) {
        val symbol = TradeSymbols.canonical(position.symbol)
        val largo = position.side == "LONG"
        val hedge = positionMode() == "HEDGE"
        val cierre = JsonObject()
        cierre.addProperty("symbol", symbol)
        cierre.addProperty("qty", TradeSizing.decimalText(position.qty, 8))
        cierre.addProperty("side", if (largo) "SELL" else "BUY")
        cierre.addProperty("orderType", "MARKET")
        cierre.addProperty("reduceOnly", true)
        cierre.addProperty("positionId", position.positionId)
        if (hedge) cierre.addProperty("tradeSide", "CLOSE")
        postJson("/api/v1/futures/trade/place_order", cierre)

        esperarSinPosicion(symbol)

        val apertura = JsonObject()
        apertura.addProperty("symbol", symbol)
        apertura.addProperty("qty", TradeSizing.decimalText(position.qty, 8))
        apertura.addProperty("side", if (largo) "BUY" else "SELL")
        apertura.addProperty("orderType", "MARKET")
        if (hedge) apertura.addProperty("tradeSide", "OPEN")
        try {
            postJson("/api/v1/futures/trade/place_order", apertura)
        } catch (e: CancellationException) {
            throw e
        } catch (e: TradeBrokerError) {
            throw TradeBrokerError(
                "Se cerro la posicion pero no se pudo abrir la contraria: ${e.message}",
                broker = exchange
            )
        }
    }

    // El cierre es asincrono: se espera a que la posicion desaparezca (4 s) antes
    // de abrir la contraria, o el broker la rechaza. (V) _esperar_sin_posicion
    private suspend fun esperarSinPosicion(symbol: String) {
        val fin = System.currentTimeMillis() + 4_000L
        while (System.currentTimeMillis() < fin) {
            val abiertas = positions().any {
                TradeSymbols.canonical(it.symbol) == TradeSymbols.canonical(symbol)
            }
            if (!abiertas) return
            delay(250)
        }
    }

    // Edicion nativa, sin cancelar y reenviar. (V) bitunix.py: modify_order
    suspend fun modifyOrder(intent: TradeModifyIntent) {
        val symbol = TradeSymbols.canonical(intent.symbol)
        val scale = contract(intent.symbol).priceScale
        val payload = JsonObject()
        payload.addProperty("orderId", intent.orderId)
        payload.addProperty("symbol", symbol)
        payload.addProperty("qty", TradeSizing.decimalText(intent.qty, 8))
        payload.addProperty("price", TradeSizing.priceText(intent.price, scale))
        intent.tp?.let {
            payload.addProperty("tpPrice", TradeSizing.priceText(it, scale))
            payload.addProperty("tpStopType", "LAST_PRICE")
            payload.addProperty("tpOrderType", "MARKET")
        }
        intent.sl?.let {
            payload.addProperty("slPrice", TradeSizing.priceText(it, scale))
            payload.addProperty("slStopType", "LAST_PRICE")
            payload.addProperty("slOrderType", "MARKET")
        }
        postJson("/api/v1/futures/trade/modify_order", payload)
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
