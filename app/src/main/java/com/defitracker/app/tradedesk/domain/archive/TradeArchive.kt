package com.defitracker.app.tradedesk.domain.archive

import com.defitracker.app.tradedesk.domain.model.OperationRow
import java.io.File
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.abs

// Aviso para la UI: (titulo, mensaje, detalle, peligro)
data class TradeArchiveNotice(
    val title: String,
    val message: String,
    val detail: String? = null,
    val danger: Boolean = false
)

// Archivo local de operaciones: el broker borra su historial, esto no.
//
// Cada operacion se guarda con una clave estable, asi un refresco la **actualiza**
// (un cierre parcial que despues se completa, o una fee que se ajusta) en vez de
// duplicarla. Con esto la pestana Historial sigue mostrando lo viejo aunque el
// exchange ya no lo devuelva.
//
// Reglas de fusion (R1-R4, iguales que las del escritorio):
// - R1: misma clave y lista de ordenes nueva que es subconjunto estricto de la
//   archivada -> se conserva la archivada; la igualdad si actualiza los datos.
// - R2: fila nueva cuyo conjunto de ordenes es subconjunto estricto de otra
//   archivada -> no se agrega.
// - R3: tras fusionar se borran las filas cuyo conjunto de ordenes es subconjunto
//   estricto de otra.
// - R4: las filas sin ordenes (archivos viejos) no participan en R1-R3; se aplica
//   la heuristica `cierre|`/`fifo|`.
// (V) archivo.py
class TradeArchive(
    private val file: File,
    private val now: () -> LocalDateTime = { LocalDateTime.now() }
) {
    private val rows = LinkedHashMap<String, OperationRow>()

    // aviso para la UI
    var notice: TradeArchiveNotice? = null
    // mensaje de estado para la barra (fallos de lectura o escritura)
    var status: String? = null
    private var readFailed = false

    init {
        load()
    }

    val backup: File
        get() = File(file.parentFile, file.name + ".bak")

    // Todas las operaciones, de la mas nueva a la mas vieja.
    fun all(): List<OperationRow> = rows.values.sortedByDescending { it.openedAt }

    // Guarda las operaciones nuevas o cambiadas y devuelve todo lo archivado.
    fun merge(newRows: List<OperationRow>): List<OperationRow> {
        var changed = false
        val index = orderIndex()
        for (row in newRows) {
            val key = row.key
            if (key.isEmpty()) continue
            val previous = rows[key]
            val orders = row.orderIds.filter { it.isNotEmpty() }.toSet()
            val previousOrders = previous?.orderIds?.filter { it.isNotEmpty() }?.toSet() ?: emptySet()
            // R1
            if (orders.isNotEmpty() && previousOrders.isNotEmpty() && isProperSubset(orders, previousOrders)) continue
            // R4: una fila menos completa no reemplaza a la archivada
            if (previous != null && lessComplete(row, previous)) continue
            // R2
            if (subsetOfArchived(orders, row, key, index)) continue
            if (rows[key] != row) {
                if (previous != null) changeIndex(index, key, previousOrders, false)
                rows[key] = row
                changeIndex(index, key, orders, true)
                changed = true
            }
        }
        changed = removeDuplicateOrderRows(index) || changed
        changed = removeOrphanCloses() || changed
        if (changed) save()
        return all()
    }

    // ------------------------------------------------------------------ lectura
    private fun load() {
        if (!file.exists()) return
        val text = try {
            file.readText()
        } catch (_: Exception) {
            readFailed = true
            val name = datedCopy()
            val recovered = loadBackup()
            status = when {
                name != null && recovered ->
                    "No se pudo leer ${file.name}. Se cargó el respaldo anterior; " +
                        "se guardó una copia fechada ($name). No se escribirá sobre el original."
                name != null ->
                    "No se pudo leer ${file.name} ni recuperar el respaldo; " +
                        "se conservó una copia fechada ($name). No se escribirá sobre el original."
                else ->
                    "No se pudo leer ni respaldar ${file.name}. Se conserva el original sin modificarlo."
            }
            return
        }
        val parsed = TradeArchiveJson.read(text)
        if (parsed == null) {
            recoverCorrupt()
            return
        }
        for (row in parsed) rows[row.key] = row
    }

    private fun loadBackup(): Boolean {
        val parsed = try {
            TradeArchiveJson.read(backup.readText())
        } catch (_: Exception) {
            null
        } ?: return false
        var loaded = 0
        for (row in parsed) {
            rows[row.key] = row
            loaded++
        }
        return loaded > 0
    }

    private fun recoverCorrupt() {
        val name = datedCopy()
        val recovered = loadBackup()
        notice = when {
            recovered && name != null -> TradeArchiveNotice(
                "Historial recuperado",
                "El archivo de operaciones estaba dañado. Se cargó el último respaldo.",
                "Copia guardada como $name",
                true
            )
            recovered -> TradeArchiveNotice(
                "Historial recuperado",
                "El archivo de operaciones estaba dañado. Se cargó el último respaldo.",
                null,
                true
            )
            name != null -> TradeArchiveNotice(
                "Historial dañado",
                "No se pudo leer el archivo de operaciones y no había respaldo.",
                "Copia guardada como $name",
                true
            )
            else -> TradeArchiveNotice(
                "Historial dañado",
                "No se pudo leer el archivo de operaciones.",
                "Revisa ${file.name} en la carpeta de la app.",
                true
            )
        }
    }

    // Copia fechada del archivo original: `operaciones.corrupto-AAAAMMDD-HHMMSS.json`.
    // Se conservan las 3 mas nuevas.
    private fun datedCopy(): String? {
        val stamp = now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
        val parent = file.parentFile ?: return null
        val prefix = "${file.nameWithoutExtension}.corrupto-"
        for (number in 0 until 100) {
            val suffix = if (number == 0) "" else "-$number"
            val target = File(parent, "$prefix$stamp$suffix${file.extension}")
            try {
                file.copyTo(target, overwrite = false)
            } catch (_: FileAlreadyExistsException) {
                // ya existe una copia de este segundo: se prueba el siguiente numero
                continue
            } catch (_: Exception) {
                return null
            }
            rotateDatedCopies(prefix)
            return target.name
        }
        return null
    }

    private fun rotateDatedCopies(prefix: String, keep: Int = 3) {
        val parent = file.parentFile ?: return
        val copies = parent.listFiles { f -> f.name.startsWith(prefix) } ?: return
        val sorted = copies.sortedWith(
            compareBy<File>({ it.name.removePrefix(prefix).take(15) }, { copy ->
                val stamp = copy.name.removePrefix(prefix)
                val cut = stamp.indexOf('-')
                if (cut > 0) stamp.substring(cut + 1).toIntOrNull() ?: 0 else 0
            })
        )
        // se conservan las 3 mas nuevas: las viejas se van
        for (copy in sorted.dropLast(keep)) copy.delete()
    }

    // ------------------------------------------------------------------ escritura
    private fun save() {
        // un archivo ilegible nunca se sobrescribe
        if (readFailed) return
        try {
            file.parentFile?.mkdirs()
            backupCurrent()
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(TradeArchiveJson.write(all()))
            try {
                Files.move(
                    tmp.toPath(),
                    file.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE
                )
            } catch (_: Exception) {
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (e: Exception) {
            status = "No se pudo guardar ${file.name}: ${e.message}"
            File(file.parentFile, file.name + ".tmp").delete()
        }
    }

    private fun backupCurrent() {
        if (!file.exists()) return
        try {
            file.copyTo(backup, overwrite = true)
        } catch (e: Exception) {
            status = "No se pudo crear el respaldo de ${file.name}: ${e.message}"
        }
    }

    // ------------------------------------------------------------------ reglas
    // Subconjunto estricto: todos los elementos de `a` estan en `b` y `a` es mas chico.
    private fun isProperSubset(a: Set<String>, b: Set<String>): Boolean =
        a.size < b.size && a.all { it in b }

    // Una fila nueva con menos datos que la archivada no la reemplaza.
    //
    // La cola FIFO de Bitunix/BingX arma la fila con las ordenes que el broker
    // devolvio en su ventana: si un cierre cae fuera, `TradeOperations.group` emite
    // la fila a medias (salida 0, pnl 0, fee prorrateada) y el merge la escribia
    // encima de la completa que ya estaba archivada. Cada refresco de la pagina 1
    // la volvia a corromper.
    //
    // Antes esto solo miraba MEXC `pos|`: el resto de brokers quedaba sin protección.
    // Se compara contra la archivada por cantidad, precio, salida y pnl.
    private fun lessComplete(new: OperationRow, previous: OperationRow): Boolean {
        if (previous.entry > 0.0 && new.entry <= 0.0) return true
        if (previous.exit > 0.0 && new.exit <= 0.0) return true
        if (previous.pnl != 0.0 && new.pnl == 0.0) return true
        return new.qty + 1e-12 < previous.qty ||
            new.openedQty + 1e-12 < previous.openedQty ||
            new.closedQty + 1e-12 < previous.closedQty ||
            new.exit + 1e-12 < previous.exit ||
            new.pnl + 1e-10 < previous.pnl ||
            new.fee + 1e-10 < previous.fee
    }

    // El conjunto de ordenes de la fila es subconjunto estricto de otra archivada.
    private fun subsetOfArchived(
        orders: Set<String>,
        row: OperationRow,
        key: String,
        index: Map<String, Set<String>>
    ): Boolean {
        if (orders.isEmpty()) return false
        val firstId = row.orderIds.firstOrNull { it.isNotEmpty() } ?: return false
        for (otherKey in index[firstId].orEmpty()) {
            if (otherKey == key) continue
            val other = rows[otherKey] ?: continue
            val otherOrders = other.orderIds.filter { it.isNotEmpty() }.toSet()
            if (isProperSubset(orders, otherOrders)) return true
        }
        return false
    }

    // indice: id de orden -> claves de las filas que la contienen
    private fun orderIndex(): MutableMap<String, MutableSet<String>> {
        val index = LinkedHashMap<String, MutableSet<String>>()
        for ((key, row) in rows) {
            for (id in row.orderIds) {
                if (id.isEmpty()) continue
                index.getOrPut(id) { LinkedHashSet() }.add(key)
            }
        }
        return index
    }

    private fun changeIndex(
        index: MutableMap<String, MutableSet<String>>,
        key: String,
        orders: Set<String>,
        add: Boolean
    ) {
        for (id in orders) {
            val keys = index.getOrPut(id) { LinkedHashSet() }
            if (add) {
                keys.add(key)
            } else {
                keys.remove(key)
                if (keys.isEmpty()) index.remove(id)
            }
        }
    }

    // R3: borra las filas cuyas ordenes son subconjunto estricto de otra.
    private fun removeDuplicateOrderRows(index: MutableMap<String, MutableSet<String>>): Boolean {
        val toDelete = rows.values.filter { row ->
            subsetOfArchived(row.orderIds.filter { it.isNotEmpty() }.toSet(), row, row.key, index)
        }
        for (row in toDelete) {
            changeIndex(index, row.key, row.orderIds.filter { it.isNotEmpty() }.toSet(), false)
            rows.remove(row.key)
        }
        return toDelete.isNotEmpty()
    }

    // R4: un cierre huerfano que repite una fila FIFO se borra.
    private fun removeOrphanCloses(): Boolean {
        val closes = rows.values.filter { it.key.startsWith("cierre|") }
        val fifos = rows.values.filter { it.key.startsWith("fifo|") }
        if (closes.isEmpty() || fifos.isEmpty()) return false
        val matches = closes.associateWith { close -> fifos.filter { isOrphanDuplicate(close, it) } }
        val fifoCount = fifos.associateWith { 0 }.toMutableMap()
        for (candidates in matches.values) {
            for (fifo in candidates) fifoCount[fifo] = (fifoCount[fifo] ?: 0) + 1
        }
        val toDelete = closes.filter { close ->
            val candidates = matches[close].orEmpty()
            candidates.size == 1 && fifoCount[candidates[0]] == 1
        }
        for (close in toDelete) rows.remove(close.key)
        return toDelete.isNotEmpty()
    }

    private fun isOrphanDuplicate(close: OperationRow, fifo: OperationRow): Boolean {
        if (!close.key.startsWith("cierre|") || !fifo.key.startsWith("fifo|")) return false
        if (close.exchange != fifo.exchange || close.symbol != fifo.symbol || close.side != fifo.side) {
            return false
        }
        if (close.closedAt <= 0L || fifo.closedAt <= 0L) return false
        if (abs(close.closedAt - fifo.closedAt) >= 1000L) return false
        if (close.closedQty <= 0.0 || close.exit <= 0.0) return false
        return close.closedQty.isCloseTo(fifo.closedQty, 1e-12) &&
            close.pnl.isCloseTo(fifo.pnl, 1e-10) &&
            close.exit.isCloseTo(fifo.exit, 1e-12)
    }

    private fun Double.isCloseTo(other: Double, absTol: Double): Boolean {
        val diff = abs(this - other)
        return diff <= maxOf(1e-9 * maxOf(abs(this), abs(other)), absTol)
    }
}
