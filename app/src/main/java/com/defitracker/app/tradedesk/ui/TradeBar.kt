package com.defitracker.app.tradedesk.ui

// Estado de la barra para un error del poller: el texto y hasta cuando vale.
data class TradeBarError(val texto: String, val hasta: Long)

// Un error del poller (ticker, posiciones, catalogo) se queda 8 s y el mismo
// texto repetido no reinicia el reloj. Devuelve `null` cuando el error ya esta
// vigente y hay que ignorarlo; si no, el estado nuevo.
// (V) qt/ventana.py: _drenar / _mostrar_estado(..., 8000)
fun siguienteErrorDeBarra(
    actual: TradeBarError?,
    texto: String,
    ahora: Long,
    ventanaMs: Long = 8_000L
): TradeBarError? =
    if (actual != null && actual.texto == texto && ahora < actual.hasta) {
        null
    } else {
        TradeBarError(texto, ahora + ventanaMs)
    }
