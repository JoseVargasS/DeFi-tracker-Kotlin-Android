package com.defitracker.app.tradedesk.session

import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.TradeOperations
import com.defitracker.app.tradedesk.domain.archive.TradeArchive
import com.defitracker.app.tradedesk.domain.model.HistoryOrder
import com.defitracker.app.tradedesk.domain.model.OperationRow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex

// Historial de los tres brokers: una fila por operacion, guardada en disco.
//
// - El cache `(broker, orderId)` guarda la ultima version de cada orden: un
//   refresco no borra lo viejo ni duplica filas.
// - La pagina 1 se refresca sola; "Ver mas" pide la siguiente.
// - Al final se fusiona con el archivo local (R1-R4): lo que el broker ya no
//   devuelve sigue en pantalla.
// (V) session.py: cargar_historial
class TradeHistoryStore(
    private val gateway: TradeBrokerGateway,
    private val archive: TradeArchive,
    private val pageSize: Int = TradeSession.HISTORIAL_PAGINA
) {

    // cache (broker, orderId) -> ultima version
    private val cache = LinkedHashMap<String, HistoryOrder>()
    // por broker: si hay una pagina mas
    private val hasMore = TradeBrokers.ALL.associateWith { true }.toMutableMap()
    private var page = 1

    // una carga por vez: el refresco automatico no pisa al boton "Ver mas"
    private val lock = Mutex()

    data class HistoryResult(
        val rows: List<OperationRow>,
        val more: Boolean,
        val errors: List<String>
    )

    // Solo cuentan los brokers con claves: uno sin key no tiene paginas.
    val more: Boolean
        get() = TradeBrokers.ALL
            .filter { gateway.connected(it) }
            .any { hasMore[it] != false }

    // Carga el historial. `mas` pide la pagina siguiente.
    // Devuelve null si ya hay una carga en curso.
    suspend fun load(mas: Boolean): HistoryResult? {
        if (!lock.tryLock()) return null
        try {
            if (mas) page += 1 else page = maxOf(1, page)
            // el refresco automatico pide siempre la 1 (los cierres nuevos)
            val target = if (mas) page else 1
            val brokers = TradeBrokers.ALL.filter { gateway.connected(it) }
            val errores = mutableListOf<String>()
            val resultados = coroutineScope {
                brokers.map { broker ->
                    async {
                        broker to safe { gateway.history(broker, target, pageSize) }
                    }
                }.awaitAll()
            }
            for ((broker, resultado) in resultados) {
                val rows = resultado.getOrNull()
                if (rows == null) {
                    errores += "historial $broker: ${resultado.exceptionOrNull()?.message ?: "error"}"
                    continue
                }
                for (order in rows) {
                    val id = order.orderId
                    if (id.isNullOrEmpty()) continue
                    cache["$broker|$id"] = order
                }
                // una pagina corta significa que no hay mas
                hasMore[broker] = rows.size >= pageSize
            }
            val rows = archive.merge(TradeOperations.group(cache.values.toList()))
            return HistoryResult(rows, more, errores)
        } finally {
            lock.unlock()
        }
    }

    // Un error de red no es cancelacion: se sigue, pero el aviso sale.
    private suspend fun <T> safe(block: suspend () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
}
