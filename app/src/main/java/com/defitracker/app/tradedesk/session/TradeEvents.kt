package com.defitracker.app.tradedesk.session

// Los eventos de un solo uso de la mesa y su rastro en `trades.log`.
//
// Tres clases de evento y cada una va a un sitio distinto:
// - `Error`: fallo del poller (ticker, posiciones, catalogo). Es transitorio y va
//   a la barra de estado, donde se apaga solo a los 8 s. (V) ventana.py
// - `Alert`: fallo de una escritura (rechazada, resultado desconocido). Va en un
//   dialogo: un "Orden rechazada" no puede desaparecer. (V) controller.py
// - `Notice`: aviso del archivo local. (V) archivo.py
//
// Todo lo que se emite queda tambien en `trades.log` (linea `ERR ...`), salvo el
// fallo del propio log: eso se avisa una sola vez y no se vuelve a loguear.

// Rastro en `trades.log` de lo que se manda y de lo que falla. El fallo del
// propio log se avisa en la barra, sin recursion. (V) session.py: log
internal fun TradeSession.log(message: String) {
    tradeLog.write(message) { texto -> state.events.trySend(TradeEvent.Error(texto)) }
}

// Error de una orden: dialogo, no barra.
internal fun TradeSession.emitAlert(message: String) {
    log("ERR $message")
    state.events.trySend(TradeEvent.Alert(message))
}

// Error del poller: barra de estado, 8 s y con dedupe en la pantalla.
internal fun TradeSession.emitError(message: String) {
    log("ERR $message")
    state.events.trySend(TradeEvent.Error(message))
}
