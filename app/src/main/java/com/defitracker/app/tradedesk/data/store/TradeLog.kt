package com.defitracker.app.tradedesk.data.store

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

// Rastro de lo que la mesa manda y de lo que falla, en
// `filesDir/tradedesk/trades.log`. Sin claves, sin firmas, sin secretos.
// Un fallo de log nunca rompe la operacion: se avisa una sola vez y se sigue.
// (V) session.py: log / _rotar_log
@Singleton
class TradeLog @Inject constructor(@ApplicationContext context: Context) {

    private val archivo = File(File(context.filesDir, "tradedesk"), "trades.log")

    // La escritura vive fuera del hilo que opera: un log lento no frena una orden.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()

    // Como `_log_error_reported` en el escritorio: un solo aviso por racha.
    @Volatile
    private var falloReportado = false

    // `onError` solo se llama la primera vez que falla una escritura.
    fun write(message: String, onError: (String) -> Unit) {
        scope.launch {
            val fallo = try {
                mutex.withLock { append(archivo, message) }
                null
            } catch (e: Exception) {
                e.message ?: "error"
            }
            if (fallo != null && !falloReportado) {
                falloReportado = true
                onError("No se pudo escribir trades.log: $fallo")
            }
        }
    }

    companion object {
        // Rotacion: al pasar de 1 MB se guardan 3 copias (`trades.log.1..3`).
        const val LIMITE_BYTES = 1_000_000L
        const val COPIAS = 3

        private val FORMATO = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

        // Una linea con la hora local; si el archivo ya paso el limite, primero
        // se rota. Es sincrona a proposito: el `Mutex` la serializa y asi se
        // puede probar sin Android.
        fun append(
            archivo: File,
            message: String,
            ahora: LocalDateTime = LocalDateTime.now(),
            limite: Long = LIMITE_BYTES,
            copias: Int = COPIAS
        ) {
            archivo.parentFile?.mkdirs()
            if (archivo.length() >= limite) rotar(archivo, copias)
            archivo.appendText("${FORMATO.format(ahora)}  $message\n", Charsets.UTF_8)
        }

        // `trades.log` -> `.1`, `.1` -> `.2`, ... y la copia mas vieja se pierde.
        // (V) session.py: _rotar_log
        fun rotar(archivo: File, copias: Int = COPIAS) {
            val padre = archivo.parentFile
            for (indice in copias downTo 1) {
                val origen = if (indice == 1) archivo else File(padre, "${archivo.name}.${indice - 1}")
                if (!origen.exists()) continue
                val destino = File(padre, "${archivo.name}.$indice")
                Files.move(
                    origen.toPath(),
                    destino.toPath(),
                    StandardCopyOption.REPLACE_EXISTING
                )
            }
        }
    }
}
