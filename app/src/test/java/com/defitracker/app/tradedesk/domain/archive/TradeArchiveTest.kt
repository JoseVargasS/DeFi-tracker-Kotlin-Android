package com.defitracker.app.tradedesk.domain.archive

import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.model.OperationRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDateTime

// Archivo local de operaciones: sobrevive a fallos y al borrado del broker.
// (V) tests/test_archivo.py
class TradeArchiveTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun file(): File = File(folder.root, "operaciones.json")

    private fun op(
        key: String,
        pnl: Double = 0.0,
        state: String = "Cerrada",
        openedAt: Long = 1000L
    ): OperationRow = OperationRow(
        symbol = "BTC_USDT",
        exchange = TradeBrokers.MEXC,
        side = "LONG",
        qty = 1.0,
        entry = 100.0,
        exit = 101.0,
        pnl = pnl,
        fee = 0.2,
        openedAt = openedAt,
        closedAt = 2000L,
        openedQty = 1.0,
        closedQty = 1.0,
        state = state,
        key = key,
        orderRef = openedAt,
        orderIds = emptyList()
    )

    private fun operation(key: String, vararg changes: Pair<String, Any>): OperationRow {
        var row = OperationRow(
            symbol = "BTCUSDT",
            exchange = TradeBrokers.BITUNIX,
            side = "LONG",
            qty = 1.0,
            entry = 100.0,
            exit = 101.0,
            pnl = 1.0,
            fee = 0.2,
            openedAt = 1000L,
            closedAt = 2000L,
            openedQty = 1.0,
            closedQty = 1.0,
            state = "Cerrada",
            key = key,
            orderRef = 1000L,
            orderIds = emptyList()
        )
        for ((field, value) in changes) {
            row = when (field) {
                "symbol" -> row.copy(symbol = value as String)
                "_exchange" -> row.copy(exchange = value as String)
                "lado" -> row.copy(side = value as String)
                "qty" -> row.copy(qty = value as Double)
                "entrada" -> row.copy(entry = value as Double)
                "salida" -> row.copy(exit = value as Double)
                "abierta" -> row.copy(openedQty = value as Double)
                "cerrada" -> row.copy(closedQty = value as Double)
                "cierre" -> row.copy(closedAt = value as Long)
                "apertura" -> row.copy(openedAt = value as Long)
                "pnl" -> row.copy(pnl = value as Double)
                "fee" -> row.copy(fee = value as Double)
                "estado" -> row.copy(state = value as String)
                "_ordenes" -> row.copy(orderIds = value as List<String>)
                else -> row
            }
        }
        return row
    }

    @Test
    fun `guarda y recarga`() {
        val archive = TradeArchive(file())
        val rows = archive.merge(listOf(op("a"), op("b")))

        assertEquals(2, rows.size)
        val other = TradeArchive(file())
        assertEquals(setOf("a", "b"), other.all().map { it.key }.toSet())
    }

    @Test
    fun `actualiza sin duplicar`() {
        val archive = TradeArchive(file())
        archive.merge(listOf(op("a", pnl = 0.01, state = "Parcial")))
        archive.merge(listOf(op("a", pnl = 0.05, state = "Cerrada")))

        assertEquals(1, archive.all().size)
        assertEquals(0.05, archive.all().first().pnl, 1e-9)
        assertEquals("Cerrada", archive.all().first().state)
    }

    @Test
    fun `un cierre huerfano se reconcilia con su fila fifo`() {
        val archive = TradeArchive(file())
        val orphan = operation(
            "cierre|bitunix|BTCUSDT|2000|LONG|1",
            "entrada" to 0.0,
            "fee" to 0.1
        )
        val fifo = operation(
            "fifo|bitunix|BTCUSDT|LONG|1000|1",
            "fee" to 0.3
        )

        archive.merge(listOf(orphan))
        val rows = archive.merge(listOf(fifo))

        assertEquals(1, rows.size)
        assertEquals(fifo.key, rows.first().key)
        assertEquals(100.0, rows.first().entry, 0.0)
        assertEquals(0.3, rows.first().fee, 1e-9)
    }

    @Test
    fun `conserva cierres huerfanos si el match es ambiguo`() {
        val archive = TradeArchive(file())
        val orphan = operation("cierre|bitunix|BTCUSDT|2000|LONG|1", "entrada" to 0.0)
        val fifoA = operation("fifo|bitunix|BTCUSDT|LONG|1000|1")
        val fifoB = operation("fifo|bitunix|BTCUSDT|LONG|1100|1")

        val rows = archive.merge(listOf(orphan, fifoA, fifoB))

        assertEquals(setOf(orphan.key, fifoA.key, fifoB.key), rows.map { it.key }.toSet())
    }

    @Test
    fun `no borra dos cierres que compiten por la misma fifo`() {
        val archive = TradeArchive(file())
        val closeA = operation(
            "cierre|bitunix|BTCUSDT|1900|LONG|1",
            "entrada" to 0.0,
            "cierre" to 1900L
        )
        val closeB = operation(
            "cierre|bitunix|BTCUSDT|2100|LONG|1",
            "entrada" to 0.0,
            "cierre" to 2100L
        )
        val fifo = operation("fifo|bitunix|BTCUSDT|LONG|1000|1", "cierre" to 2000L)

        val rows = archive.merge(listOf(closeA, closeB, fifo))

        assertEquals(setOf(closeA.key, closeB.key, fifo.key), rows.map { it.key }.toSet())
    }

    @Test
    fun `no reconcilia por cercania si no coinciden los datos`() {
        val archive = TradeArchive(file())
        val orphan = operation("cierre|bitunix|BTCUSDT|2000|LONG|1", "entrada" to 0.0)
        val fifo = operation("fifo|bitunix|BTCUSDT|LONG|1000|1", "pnl" to 2.0)

        assertEquals(2, archive.merge(listOf(orphan, fifo)).size)
    }

    @Test
    fun `no reconcilia filas sin cantidad cerrada`() {
        val archive = TradeArchive(file())
        val orphan = operation(
            "cierre|bitunix|BTCUSDT|2000|LONG|1",
            "entrada" to 0.0,
            "cerrada" to 0.0,
            "salida" to 0.0
        )
        val fifo = operation(
            "fifo|bitunix|BTCUSDT|LONG|1000|1",
            "cerrada" to 0.0,
            "salida" to 0.0
        )

        assertEquals(2, archive.merge(listOf(orphan, fifo)).size)
    }

    @Test
    fun `conserva la fila mexc completa ante un refresco parcial`() {
        val archive = TradeArchive(file())
        val complete = operation(
            "pos|mexc|7",
            "_exchange" to TradeBrokers.MEXC,
            "symbol" to "BTC_USDT",
            "qty" to 2.0,
            "abierta" to 2.0,
            "cerrada" to 1.0,
            "entrada" to 100.0,
            "fee" to 0.5
        )
        val partial = operation(
            "pos|mexc|7",
            "_exchange" to TradeBrokers.MEXC,
            "symbol" to "BTC_USDT",
            "qty" to 1.0,
            "abierta" to 0.0,
            "cerrada" to 1.0,
            "entrada" to 0.0,
            "fee" to 0.2
        )

        archive.merge(listOf(complete))
        val rows = archive.merge(listOf(partial))

        assertEquals(1, rows.size)
        assertEquals(complete, rows.first())
    }

    @Test
    fun `actualiza la fila mexc cuando llega una version completa`() {
        val archive = TradeArchive(file())
        val initial = operation(
            "pos|mexc|7",
            "_exchange" to TradeBrokers.MEXC,
            "symbol" to "BTC_USDT",
            "qty" to 1.0,
            "abierta" to 1.0,
            "cerrada" to 0.0,
            "cierre" to 0L,
            "fee" to 0.1,
            "estado" to "Abierta"
        )
        val updated = initial.copy(
            closedQty = 1.0,
            closedAt = 3000L,
            fee = 0.3,
            state = "Cerrada"
        )

        archive.merge(listOf(initial))
        val rows = archive.merge(listOf(updated))

        assertEquals(1, rows.size)
        assertEquals(updated, rows.first())
    }

    // El caso real que corrompió el archivo: la cola FIFO de BingX arma la fila con
    // las órdenes que el broker devuelve en su ventana. El segundo cierre cae fuera,
    // la fila sale a medias (salida 0, pnl 0, fee prorrateada) y el merge la escribía
    // encima de la completa. `lessComplete` solo miraba MEXC `pos|`.
    @Test
    fun `conserva la fila bingx completa ante un refresco parcial`() {
        val archive = TradeArchive(file())
        val complete = operation(
            "fifo|bingx|ETHUSDT|SHORT|1795444542000|1.38",
            "_exchange" to TradeBrokers.BINGX,
            "symbol" to "ETH-USDT",
            "qty" to 1.38,
            "abierta" to 1.38,
            "cerrada" to 1.38,
            "entrada" to 1800.0,
            "salida" to 1778.83,
            "pnl" to 34.2516,
            "fee" to 2.471912
        )
        val partial = operation(
            "fifo|bingx|ETHUSDT|SHORT|1795444542000|1.38",
            "_exchange" to TradeBrokers.BINGX,
            "symbol" to "ETH-USDT",
            "qty" to 1.38,
            "abierta" to 1.38,
            "cerrada" to 1.38,
            "entrada" to 1800.0,
            "salida" to 0.0,
            "pnl" to 0.0,
            "fee" to 1.244519
        )

        archive.merge(listOf(complete))
        val rows = archive.merge(listOf(partial))

        assertEquals(1, rows.size)
        assertEquals(complete, rows.first())
    }

    // El otro lado del contrato: una fila parcial archivada que después se completa
    // sí tiene que actualizarse. Un `lessComplete` demasiado amplio congela el historial.
    @Test
    fun `actualiza la fila fifo cuando llega la version completa`() {
        val archive = TradeArchive(file())
        val partial = operation(
            "fifo|bingx|ETHUSDT|SHORT|1795444542000|1.38",
            "_exchange" to TradeBrokers.BINGX,
            "symbol" to "ETH-USDT",
            "salida" to 0.0,
            "pnl" to 0.0,
            "fee" to 1.244519
        )
        val complete = partial.copy(
            exit = 1778.83,
            pnl = 34.2516,
            fee = 2.471912
        )

        archive.merge(listOf(partial))
        val rows = archive.merge(listOf(complete))

        assertEquals(1, rows.size)
        assertEquals(complete, rows.first())
    }

    @Test
    fun `archivo corrupto va a cuarentena`() {
        val path = file()
        path.writeText("{esto no es json")
        val archive = TradeArchive(path)

        assertTrue(archive.all().isEmpty())
        assertNotNull(archive.notice)
        val quarantine = folder.root.listFiles { f -> f.name.startsWith("operaciones.corrupto-") }!!
        assertEquals(1, quarantine.size)
        assertTrue(quarantine[0].readText().contains("{esto no es json"))
        assertEquals("{esto no es json", path.readText())
    }

    @Test
    fun `archivo corrupto recupera desde el backup`() {
        val path = file()
        File(folder.root, "operaciones.json.bak").writeText(
            "[{\"_clave\":\"vieja\",\"pnl\":1.5,\"apertura\":1000,\"symbol\":\"BTC_USDT\",\"_exchange\":\"mexc\"}]"
        )
        path.writeText("{roto")
        val archive = TradeArchive(path)

        assertEquals(listOf("vieja"), archive.all().map { it.key })
        assertNotNull(archive.notice)
        assertTrue(archive.notice!!.message.contains("respaldo", ignoreCase = true))
        assertTrue(folder.root.listFiles { f -> f.name.startsWith("operaciones.corrupto-") }!!.isNotEmpty())
    }

    @Test
    fun `guardar crea backup`() {
        val path = file()
        val archive = TradeArchive(path)
        archive.merge(listOf(op("a", pnl = 1.0)))
        assertTrue(!File(folder.root, "operaciones.json.bak").exists())
        archive.merge(listOf(op("b", pnl = 2.0)))

        val backup = TradeArchiveJson.read(File(folder.root, "operaciones.json.bak").readText())!!
        assertEquals(setOf("a"), backup.map { it.key }.toSet())
    }

    @Test
    fun `una fila sin clave se ignora`() {
        val archive = TradeArchive(file())
        assertTrue(archive.merge(listOf(op(""))).isEmpty())
    }

    @Test
    fun `la copia fechada rota a tres`() {
        val path = file()
        val times = mutableListOf(
            LocalDateTime.of(2026, 11, 1, 10, 0, 0),
            LocalDateTime.of(2026, 11, 2, 10, 0, 0),
            LocalDateTime.of(2026, 11, 3, 10, 0, 0),
            LocalDateTime.of(2026, 11, 4, 10, 0, 0)
        )
        var index = 0
        for (time in times) {
            path.writeText("{roto $index")
            TradeArchive(path, now = { times[index] })
            index++
        }

        val copies = folder.root.listFiles { f -> f.name.startsWith("operaciones.corrupto-") }!!
        assertEquals(3, copies.size)
        // se conservan las 3 mas nuevas
        assertTrue(copies.any { it.name.contains("20261104") })
        assertTrue(copies.any { it.name.contains("20261103") })
        assertTrue(copies.any { it.name.contains("20261102") })
        assertTrue(!copies.any { it.name.contains("20261101") })
    }
}
