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
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient
import java.util.concurrent.ConcurrentHashMap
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

    // Contrato del par (cacheado): lo pide cada apertura.
    private val contractCache = ConcurrentHashMap<String, MarketContract>()
    // Fila cruda del contrato por simbolo: el endpoint devuelve todos los pares.
    private val contractRows = ConcurrentHashMap<String, JsonObject>()
    // Apalancamiento ya puesto por par y lado (60 s).
    private val leverageCache = ConcurrentHashMap<String, Pair<Int, Long>>()
    // Ancla por posicion ("simbolo|positionId"): la primera vez que se la vio,
    // con la hora pisada. Vive mientras la sesion: si el proceso muere se pierde
    // y el ancla arranca de nuevo (el financiamiento anterior no se recupera).
    private val anclas = ConcurrentHashMap<String, Long>()
    // Sumas de fee y funding por posicion, con su hora de lectura.
    private val incomeCache = ConcurrentHashMap<String, EntradaCostos>()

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
        val posiciones = data(response)?.rows().orEmpty().mapNotNull { row ->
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
                margin = row.num("margin", "isolatedMargin"),
                openedAt = row.num("updateTime", "createTime").toLong()
            )
        }
        return conCostos(posiciones)
    }

    // `/positions` no manda fee ni funding: viven en el income como eventos
    // FUNDING_FEE / TRADING_FEE. Como no traen positionId, la suma arranca del
    // ultimo cierre del lado opuesto anterior a la primera vista: en modo de una
    // viaja todo lo de despues es de esta posicion (verificado contra la app de
    // BingX: reproduce su "Tarifa de financiacion" y sus "Tarifas"). Sin ningun
    // cierre en la ventana, todo el historial del par es de esta posicion.
    // shortcut: un cierre parcial de esta misma posicion anterior a la primera
    // vista adelanta el ancla y pierde el financiamiento de ese tramo; y en modo
    // cobertura (largo y corto a la vez) los eventos de la otra viaja se mezclan.
    // El income se pide como maximo una vez por COSTOS_TTL_MS: el poller pasa
    // cada 3 s. Un fallo del income deja los dos en 0: la posicion se lee igual.
    private suspend fun conCostos(posiciones: List<TradePosition>): List<TradePosition> {
        if (posiciones.isEmpty()) {
            synchronized(anclas) {
                anclas.keys.clear()
                incomeCache.keys.clear()
            }
            return posiciones
        }
        val ahora = clock()
        synchronized(anclas) {
            val vivas = posiciones.map { "${it.symbol}|${it.positionId}" }.toSet()
            anclas.keys.retainAll(vivas)
            incomeCache.keys.retainAll(vivas)
            vivas.forEach { clave -> anclas.getOrPut(clave) { ahora } }
        }
        return posiciones.map { posicion ->
            val clave = "${posicion.symbol}|${posicion.positionId}"
            val primeraVez = synchronized(anclas) { anclas[clave] } ?: return@map posicion
            val costos = costos(clave, posicion.symbol, primeraVez)
            // convenio de costo (igual que MEXC y Bitunix): lo pagado es positivo
            // y suma al neto; el financiamiento recibido queda negativo y tambien.
            posicion.copy(fee = -costos.fee, funding = -costos.funding)
        }
    }

    private suspend fun costos(
        clave: String,
        symbol: String,
        primeraVez: Long
    ): BingxCostos {
        incomeCache[clave]?.let { entrada ->
            if (clock() - entrada.at < COSTOS_TTL_MS) return entrada.costos
        }
        val resultado = try {
            val response = get(
                "/openApi/swap/v2/user/income",
                signedParams(mapOf("symbol" to TradeSymbols.bingx(symbol), "limit" to 1000)),
                headers()
            )
            val filas = data(response)?.rows().orEmpty()
            // El ultimo cierre de CUALQUIER lado es la frontera: en modo de una via
            // (lo normal) toda posicion anterior quedo cerrada ahi y lo posterior es
            // de esta. Mirar solo el lado opuesto colaba la posicion anterior del
            // MISMO lado cuando el usuario venia de flip-ear: sus fees y su
            // financiamiento se sumaban a esta. El cierre trae su propia comision en
            // el mismo instante, por eso la fila del borde se excluye.
            val ancla = filas
                .filter { it.str("incomeType").uppercase() == "REALIZED_PNL" }
                .filter {
                    val info = it.str("info")
                    info.contains("close", ignoreCase = true) &&
                        (info.contains("LONG", ignoreCase = true) || info.contains("SHORT", ignoreCase = true))
                }
                .map { it.num("time").toLong() }
                .filter { it <= primeraVez }
                .maxOrNull()
                ?: 0L
            var funding = 0.0
            var fee = 0.0
            for (row in filas) {
                if (row.num("time").toLong() <= ancla) continue
                when (row.str("incomeType").uppercase()) {
                    "FUNDING_FEE" -> funding += row.num("income")
                    "TRADING_FEE" -> fee += row.num("income")
                }
            }
            BingxCostos(funding, fee)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            BingxCostos(0.0, 0.0)
        }
        incomeCache[clave] = EntradaCostos(resultado, clock())
        return resultado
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
                orderId = row.str("orderId"),
                leverage = leverageOf(row.str("leverage")),
                contractSize = 1.0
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

    // BingX si publica la tasa: el premiumIndex es publico y trae la tasa vigente,
    // el proximo cobro y el ciclo. (V) docs/TRADE_DESK.md §2
    suspend fun funding(symbol: String): TradeFunding {
        val data = getData(
            "/openApi/swap/v2/quote/premiumIndex",
            mapOf(
                "symbol" to TradeSymbols.bingx(symbol),
                "timestamp" to clock().toString()
            ),
            signed = false
        ) ?: return TradeFunding(0.0, 0.0, 8)
        return TradeFunding(
            rate = data.num("lastFundingRate"),
            nextAtSeconds = data.num("nextFundingTime") / 1000.0,
            cycleHours = data.num("fundingIntervalHours", default = 8.0).toInt()
        )
    }

    // ------------------------------------------------------------------ escritura
    // Cantidad que se enviaria con ese nocional (DRY-RUN y resumen).
    suspend fun sizeFor(symbol: String, notional: Double, price: Double): Double {
        val contract = contract(symbol)
        val qty = TradeSizing.qty(contract.minQty, 8, notional, price)
        if (qty <= 0.0) {
            throw TradeBrokerError(
                "${contract.baseCoin.ifEmpty { TradeSymbols.display(symbol) }}: " +
                    "el tamaño no llega al minimo (${contract.minQty} monedas)",
                broker = exchange
            )
        }
        return qty
    }

    // BingX manda los POST en la query, con el cuerpo vacio.
    private suspend fun postParams(path: String, params: Map<String, Any?>): JsonObject? {
        val query = signedParams(params)
        val response = postQuery(path, query, headers())
        return unwrap(response)
    }

    // Contrato del par: el que manda para el step y el minimo.
    // El endpoint devuelve todos los pares: se piden una vez y se cachean.
    suspend fun contract(symbol: String): MarketContract {
        val clave = TradeSymbols.canonical(symbol)
        contractCache[clave]?.let { return it }
        if (contractRows.isEmpty()) {
            val response = get("/openApi/swap/v2/quote/contracts")
            for (row in data(response)?.rows().orEmpty()) {
                contractRows[TradeSymbols.canonical(row.str("symbol"))] = row
            }
        }
        val row = contractRows[clave]
            ?: throw TradeBrokerError("BingX no devolvio el contrato de $symbol.", broker = exchange)
        val contract = MarketContract(
            symbol = TradeSymbols.bingx(symbol),
            baseCoin = clave.substringBefore('-'),
            quoteCoin = clave.substringAfter('-', "USDT"),
            contractSize = 1.0,
            maxLeverage = row.num("maxLeverage", default = 1.0).toInt(),
            priceScale = row.num("pricePrecision", default = 2.0).toInt(),
            minQty = row.num("tradeMinQuantity", "tradeMinLimit", default = 0.0001),
            minNotional = row.num("tradeMinUSDT", default = 2.0)
        )
        contractCache[clave] = contract
        return contract
    }

    // El apalancamiento ya puesto no se vuelve a poner (cada viaje cuesta).
    private suspend fun setLeverage(symbol: String, leverage: Int, side: String) {
        val clave = "${TradeSymbols.bingx(symbol)}|$side"
        val puesto = leverageCache[clave]
        val ahora = System.nanoTime() / 1_000_000L
        if (puesto != null && puesto.first == leverage && ahora - puesto.second < 60_000L) return
        postParams(
            "/openApi/swap/v2/trade/leverage",
            mapOf(
                "symbol" to TradeSymbols.bingx(symbol),
                "side" to side,
                "leverage" to leverage
            )
        )
        leverageCache[clave] = leverage to ahora
    }

    // Abrir a mercado o limite. (V) bingx.py: open_market
    suspend fun openOrder(intent: TradeOpenIntent): TradeOrderResult {
        val contract = contract(intent.symbol)
        val precioLimite = intent.price ?: 0.0
        val limite = precioLimite > 0.0
        val px = if (limite) {
            precioLimite
        } else {
            intent.refPrice.takeIf { it > 0.0 } ?: ticker(intent.symbol).price
        }
        val qty = TradeSizing.qty(contract.minQty, 8, intent.notional, px)
        if (qty <= 0.0) {
            throw TradeBrokerError(
                "${contract.baseCoin.ifEmpty { TradeSymbols.display(intent.symbol) }}: " +
                    "el tamaño no llega al minimo (${contract.minQty} monedas)",
                broker = exchange
            )
        }
        val lado = if (intent.side == "LONG") "LONG" else "SHORT"
        setLeverage(intent.symbol, intent.leverage, lado)
        val params = LinkedHashMap<String, Any?>()
        params["symbol"] = TradeSymbols.bingx(intent.symbol)
        params["side"] = if (intent.side == "LONG") "BUY" else "SELL"
        params["positionSide"] = lado
        params["type"] = if (limite) "LIMIT" else "MARKET"
        params["quantity"] = TradeSizing.decimalText(qty, 8)
        if (limite) params["price"] = TradeSizing.priceText(precioLimite, contract.priceScale)
        // TP/SL de BingX: JSON compacto dentro del parametro de la orden.
        intent.tp?.let { params["takeProfit"] = tpSlJson("TAKE_PROFIT_MARKET", it) }
        intent.sl?.let { params["stopLoss"] = tpSlJson("STOP_MARKET", it) }
        val data = postParams("/openApi/swap/v2/trade/order", params)
        return TradeOrderResult(data?.str("orderId") ?: "?", qty, px)
    }

    // Cerrar con una orden al lado contrario. En HEDGE el `positionSide` ya
    // identifica que se cierra: mandar `reduceOnly` da 109400. Si el broker lo
    // pide (one-way), se reintenta con `reduceOnly`.
    // (V) bingx.py: close_position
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
        val lado = if (intent.side == "LONG") "LONG" else "SHORT"
        val params = LinkedHashMap<String, Any?>()
        params["symbol"] = TradeSymbols.bingx(intent.symbol)
        params["side"] = if (lado == "LONG") "SELL" else "BUY"
        params["positionSide"] = lado
        params["type"] = if (limite) "LIMIT" else "MARKET"
        params["quantity"] = TradeSizing.decimalText(qty, 8)
        if (limite) params["price"] = TradeSizing.priceText(precioLimite, contract.priceScale)
        val px = if (limite) precioLimite else (intent.refPrice.takeIf { it > 0.0 } ?: 0.0)
        return try {
            val data = postParams("/openApi/swap/v2/trade/order", params)
            TradeOrderResult(data?.str("orderId") ?: "?", qty, px)
        } catch (e: TradeBrokerError) {
            if (!e.message.orEmpty().contains("educe")) throw e
            params["reduceOnly"] = "true"
            val data = postParams("/openApi/swap/v2/trade/order", params)
            TradeOrderResult(data?.str("orderId") ?: "?", qty, px)
        }
    }

    // ------------------------------------------------ M3: TP/SL, margen, ordenes
    // Las condicionales TP/SL de BingX son ordenes vivas (`TAKE_PROFIT_MARKET` /
    // `STOP_MARKET`) con `stopPrice`; se agrupan por par y lado.
    // (V) bingx_comun.py: _tp_sl_de
    suspend fun stops(): List<TradeStop> {
        val response = get("/openApi/swap/v2/trade/openOrders", signedParams(emptyMap()), headers())
        val agrupado = LinkedHashMap<String, TradeStop>()
        for (row in data(response)?.rows().orEmpty()) {
            val tipo = row.str("type").uppercase()
            val precio = row.num("stopPrice")
            if (precio <= 0.0) continue
            val esTp = tipo.contains("TAKE_PROFIT")
            val esSl = tipo.contains("STOP")
            if (!esTp && !esSl) continue
            val symbol = TradeSymbols.canonical(row.str("symbol"))
            if (symbol.isEmpty()) continue
            val clave = "$symbol|${row.str("positionSide").uppercase()}"
            val previo = agrupado[clave]
            agrupado[clave] = TradeStop(
                exchange = exchange,
                id = previo?.id?.takeIf { it.isNotEmpty() } ?: row.str("orderId"),
                // la condicional no trae positionId: se cruza por par
                positionId = "",
                symbol = TradeSymbols.display(symbol),
                tp = if (esTp) precio else (previo?.tp ?: 0.0),
                sl = if (esSl) precio else (previo?.sl ?: 0.0)
            )
        }
        return agrupado.values.toList()
    }

    // Todas las ordenes condicionales vivas de ese par y lado (TP y SL son ordenes
    // SEPARADAS en BingX: si solo se cancela una, la otra sobrevive y el colocador
    // nuevo choca con ella). (V) bingx.py: _condicionales
    private suspend fun condicionales(symbol: String, side: String): List<String> {
        val response = get("/openApi/swap/v2/trade/openOrders", signedParams(emptyMap()), headers())
        return data(response)?.rows().orEmpty()
            .filter { row ->
                val tipo = row.str("type").uppercase()
                (tipo.contains("TAKE_PROFIT") || tipo.contains("STOP")) &&
                    TradeSymbols.canonical(row.str("symbol")) == TradeSymbols.canonical(symbol) &&
                    row.str("positionSide").uppercase().let { it == side || it.isEmpty() }
            }
            .map { it.str("orderId") }
            .filter { it.isNotEmpty() }
    }

    // Dos condicionales con la cantidad de la posicion. `closePosition` cierra la
    // posicion entera al dispararse; la doc exige igual `quantity` y `stopPrice`,
    // y prohibe combinarlo con `reduceOnly`. Antes se cancelan las viejas.
    // (V) bingx.py: tpsl_place
    suspend fun placeTpsl(intent: TradeTpslIntent) {
        val symbol = TradeSymbols.bingx(intent.symbol)
        val lado = if (intent.side == "SHORT") "SHORT" else "LONG"
        val qty = TradeSizing.decimalText(intent.qty, 8)
        // cancelar TODAS las condicionales vivas de ese par y lado, una por una:
        // `stops()` las agrupa en una sola fila con un unico id, asi que cancelar
        // por ahi dejaba siempre una viva (el SL nuevo la pisaba y no se colocaba)
        for (orden in condicionales(intent.symbol, lado)) {
            runCatching { cancelOrders(listOf(orden to intent.symbol)) }
                .onFailure { throw TradeBrokerError("BingX: no se pudo cancelar una condicional TP/SL anterior: ${it.message}", broker = exchange) }
        }
        val niveles = listOf("TAKE_PROFIT_MARKET" to intent.tp, "STOP_MARKET" to intent.sl)
        for ((tipo, precio) in niveles) {
            if (precio == null || precio <= 0.0) continue
            val params = LinkedHashMap<String, Any?>()
            params["symbol"] = symbol
            params["side"] = if (lado == "LONG") "SELL" else "BUY"
            params["positionSide"] = lado
            params["type"] = tipo
            params["stopPrice"] = TradeSizing.priceText(precio, contract(intent.symbol).priceScale)
            params["quantity"] = qty
            params["closePosition"] = "true"
            params["workingType"] = "MARK_PRICE"
            postParams("/openApi/swap/v2/trade/order", params)
        }
    }

    // Cancelar un stop: es una orden mas, con simbolo. (V) bingx.py: tpsl_cancel
    suspend fun cancelStop(stopId: String, symbol: String) {
        cancelOrders(listOf(stopId to symbol))
    }

    // Cancelar ordenes: DELETE por orden, con el simbolo. (V) bingx.py: cancel
    suspend fun cancelOrders(orders: List<Pair<String, String>>) {
        for ((orderId, symbol) in orders) {
            if (orderId.isEmpty()) continue
            val params = LinkedHashMap<String, Any?>()
            params["symbol"] = TradeSymbols.bingx(symbol)
            params["orderId"] = orderId
            deleteParams("/openApi/swap/v2/trade/order", params)
        }
    }

    // BingX cancela por simbolo: se recorre cada par con ordenes vivas.
    // (V) bingx.py: cancel_all
    suspend fun cancelAllOrders() {
        val simbolos = openOrders().map { it.symbol }.distinct()
        for (symbol in simbolos) {
            val params = LinkedHashMap<String, Any?>()
            params["symbol"] = TradeSymbols.bingx(symbol)
            deleteParams("/openApi/swap/v2/trade/order", params)
        }
    }

    // `type` 1 anade y 2 quita. (V) bingx.py: change_margin
    suspend fun changeMargin(intent: TradeMarginIntent) {
        val params = LinkedHashMap<String, Any?>()
        params["symbol"] = TradeSymbols.bingx(intent.symbol)
        params["amount"] = abs(intent.amount)
        params["type"] = if (intent.add) 1 else 2
        params["positionSide"] = if (intent.side == "SHORT") "SHORT" else "LONG"
        postParams("/openApi/swap/v2/trade/positionMargin", params)
    }

    // Modo de margen de la cuenta para ese par: la orden nueva usa el vigente,
    // asi que se lee antes de abrir. (V) GET /trade/marginType
    suspend fun marginMode(symbol: String): String {
        val data = getData(
            "/openApi/swap/v2/trade/marginType",
            mapOf("symbol" to TradeSymbols.bingx(symbol))
        )
        val raw = data?.str("marginType").orEmpty().uppercase()
        if (raw.isEmpty()) {
            throw TradeBrokerError("BingX no devolvio el modo de margen de $symbol.", broker = exchange)
        }
        return TradeMarginModes.fromBingx(raw)
    }

    // Cambiar el modo de margen. Con posicion u orden abierta BingX responde
    // 109400 y ese texto sube tal cual: el lote aborta el item.
    // (V) POST /trade/marginType
    suspend fun setMarginMode(symbol: String, mode: String) {
        postParams(
            "/openApi/swap/v2/trade/marginType",
            mapOf(
                "symbol" to TradeSymbols.bingx(symbol),
                "marginType" to TradeMarginModes.bingx(mode)
            )
        )
    }

    // Cierra a mercado y abre la contraria con el mismo tamaño (+1 % de margen:
    // con el nocional justo un tick de mas deja el floor en 0). (V) bingx.py: reverse
    suspend fun reverse(position: TradePosition) {
        val symbol = TradeSymbols.canonical(position.symbol)
        val cantidad = position.qty
        val entrada = position.entryPrice.takeIf { it > 0.0 } ?: ticker(symbol).price
        val importe = cantidad * entrada * 1.01
        closeOrder(
            TradeCloseIntent(
                exchange = exchange,
                symbol = position.symbol,
                positionId = position.positionId,
                side = position.side,
                qty = 0.0,
                holdQty = cantidad,
                openType = 1,
                refPrice = position.markPrice
            )
        )
        esperarSinPosicion(symbol)
        openOrder(
            TradeOpenIntent(
                exchange = exchange,
                symbol = position.symbol,
                side = if (position.side == "LONG") "SHORT" else "LONG",
                notional = importe,
                leverage = position.leverage.coerceAtLeast(1),
                openType = 1,
                refPrice = entrada
            )
        )
    }

    // El cierre es asincrono: se espera (4 s) a que la posicion desaparezca.
    // (V) bingx.py: _esperar_sin_posicion
    private suspend fun esperarSinPosicion(symbol: String) {
        val busado = TradeSymbols.canonical(symbol)
        val fin = System.currentTimeMillis() + 4_000L
        while (System.currentTimeMillis() < fin) {
            val abiertas = positions().any { TradeSymbols.canonical(it.symbol) == busado && it.qty > 0.0 }
            if (!abiertas) return
            delay(250)
        }
    }

    // DELETE con la query firmada.
    private suspend fun deleteParams(path: String, params: Map<String, Any?>): JsonObject? {
        val query = signedParams(params)
        val response = delete(path, query, headers())
        return unwrap(response)
    }

    // TP/SL como JSON compacto dentro del parametro de la orden.
    private fun tpSlJson(type: String, price: Double): String =
        "{\"type\":\"$type\",\"stopPrice\":$price,\"workingType\":\"MARK_PRICE\"}"

    // BingX manda el apalancamiento como "10X"
    private fun leverageOf(value: String): Int {
        val text = value.trim().uppercase().removeSuffix("X")
        return text.toDoubleOrNull()?.toInt() ?: 1
    }

    private companion object {
        // el income se re-lee cada 30 s: el poller de posiciones pasa cada 3 s
        const val COSTOS_TTL_MS = 30_000L
    }
}

// Sumas de fee y funding tal cual vienen del income (con signo: - = se pago).
private data class BingxCostos(val funding: Double, val fee: Double)

private data class EntradaCostos(val costos: BingxCostos, val at: Long)
