package com.defitracker.app.tradedesk.session

import com.defitracker.app.tradedesk.domain.model.TradeOpenOrder
import com.defitracker.app.tradedesk.domain.model.TradePosition
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

// Escrituras en curso de la mesa.
//
// Un toque en un boton que ya esta trabajando no puede mandar otra solicitud: el
// broker la rechaza (BingX contesta `100410 endpoint trigger frequency limit` a la
// tercera) y el usuario se queda creyendo que no paso nada. Mientras hay una
// escritura en curso, la UI deja todos los botones de escritura apagados y la
// barra muestra que esta pasando.
//
// `entrar` devuelve false si esa clave ya esta en curso: el segundo toque se
// ignora sin tocar la red. (V) ritmo.py: candado del escritorio
class TradeBusy {

    private val lock = Any()
    private val _claves = MutableStateFlow<Set<String>>(emptySet())

    // claves en curso; la UI la colecta para apagar los botones
    val claves: StateFlow<Set<String>> = _claves

    fun estaOcupada(clave: String): Boolean = clave in _claves.value

    // true = entro y hay que mandar; false = ya habia una igual en curso
    fun entrar(clave: String): Boolean = synchronized(lock) {
        if (clave in _claves.value) {
            false
        } else {
            _claves.value = _claves.value + clave
            true
        }
    }

    fun salir(clave: String) {
        synchronized(lock) { _claves.value = _claves.value - clave }
    }

    // Corre el bloque marcando la clave. Si ya habia una igual, no corre nada.
    fun ejecutar(scope: CoroutineScope?, clave: String, bloque: suspend () -> Unit) {
        val alcance = scope ?: return
        if (!entrar(clave)) return
        alcance.launch {
            try {
                bloque()
            } finally {
                salir(clave)
            }
        }
    }
}

// Claves compartidas entre los controllers y la pantalla: si no son las mismas,
// el boton no se apaga mientras la solicitud viaja.
object TradeBusyKeys {

    // una posicion: el mismo candado para BE, TP/SL, margen, cierre y reverse
    fun fila(pos: TradePosition): String =
        "fila|${pos.exchange}|${pos.symbol}|${pos.side}|${pos.positionId}"

    fun orden(order: TradeOpenOrder): String = "orden|${order.exchange}|${order.orderId}"

    fun apertura(exchange: String, symbol: String): String = "apertura|$exchange|$symbol"

    const val CERRAR_MARCADAS = "cerrar|marcadas"
    const val CERRAR_TODO = "cerrar|todo"
    const val BE_TODAS = "be|todas"
    const val CANCELAR_TODO = "cancelar|todo"
    const val LOTE = "lote"
}
