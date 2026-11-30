package com.defitracker.app.data.remote

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.WebSocket

// Un WebSocket que muere en silencio (TCP medio-abierto: sin FIN, sin RST, sin close de
// aplicacion) no dispara onFailure ni onClosed: el reader de OkHttp se queda bloqueado
// en read() y el flujo se cuelga para siempre, sin dejar rastro en logcat. Pasa al
// apagar la pantalla con WiFi, cuando el router suelta el flujo de su tabla NAT.
// Este watchdog mide el silencio y cancela la socket a la fuerza, lo que si dispara
// onFailure y deja correr el reintento.
internal const val SOCKET_SILENCE_MS = 30_000L

internal fun socketIsSilent(lastMessageAtMs: Long, nowMs: Long, silenceMs: Long): Boolean =
    nowMs - lastMessageAtMs >= silenceMs

internal fun CoroutineScope.watchSocketLiveness(
    socket: () -> WebSocket?,
    lastMessageAt: () -> Long,
    silenceMs: Long = SOCKET_SILENCE_MS
): Job = launch {
    while (true) {
        delay(silenceMs)
        if (socketIsSilent(lastMessageAt(), System.currentTimeMillis(), silenceMs)) {
            // cancel, no close: close espera el frame de cierre del peer, que en un
            // socket medio-abierto nunca llega
            socket()?.cancel()
            return@launch
        }
    }
}