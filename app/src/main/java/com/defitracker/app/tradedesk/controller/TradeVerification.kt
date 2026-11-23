package com.defitracker.app.tradedesk.controller

import com.defitracker.app.tradedesk.session.TradeBrokerGateway
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Verificacion de solo lectura cuando el resultado de una escritura quedo
// desconocido (timeout, corte de red). Nunca reenvia: consulta al broker unas
// muestras y avisa si la operacion llego o no.
// (V) controller_verificacion.py
class TradeVerification(
    private val gateway: TradeBrokerGateway,
    private val scope: () -> CoroutineScope?,
    private val status: (String) -> Unit,
    private val error: (String) -> Unit,
    private val log: (String) -> Unit = {}
) {

    // `chequeo` devuelve true si encontro evidencia, false si no, y null si el
    // broker no respondio (se reintenta).
    fun verify(accion: String, chequeo: suspend () -> Boolean?) {
        scope()?.launch {
            status("Consultando al broker para verificar $accion…")
            val esperas = listOf(400L, 1_000L, 2_000L, 3_000L)
            var sinRespuesta = false
            for (espera in esperas) {
                delay(espera)
                try {
                    when (chequeo()) {
                        true -> {
                            log("OK  verificado $accion")
                            status("El broker confirmó la operación: $accion.")
                            return@launch
                        }
                        false -> {
                            status(
                                "No se encontró evidencia de $accion. Revisa Posiciones/Órdenes " +
                                    "antes de decidir si vuelves a intentarlo."
                            )
                            return@launch
                        }
                        null -> sinRespuesta = true
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // error no recuperable: se explica y se corta
                    log("ERR verificar $accion: ${e.message ?: "error"}")
                    error("No se pudo verificar $accion: ${e.message ?: "error"}. Revisa Posiciones/Órdenes.")
                    return@launch
                }
            }
            // el broker sigue sin contestar: unos reintentos mas espaciados
            repeat(3) {
                delay(2_000L)
                try {
                    if (chequeo() == true) {
                        log("OK  verificado $accion")
                        status("El broker confirmó la operación: $accion.")
                        return@launch
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // se sigue intentando hasta agotar los reintentos
                }
            }
            if (sinRespuesta) {
                status(
                    "La conexión sigue sin responder; no se pudo verificar $accion. " +
                        "Revisa Posiciones/Órdenes."
                )
            } else {
                status(
                    "No se encontró evidencia de $accion. Revisa Posiciones/Órdenes " +
                        "antes de decidir si vuelves a intentarlo."
                )
            }
        }
    }
}
