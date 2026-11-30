package com.defitracker.app.tradedesk.data.broker

import com.defitracker.app.tradedesk.domain.TradeBrokers

// Error de negocio de un broker: viene con HTTP 200 dentro del cuerpo.
// El codigo se conserva porque algunos errores se reintentan (5004 de MEXC).
class TradeBrokerError(
    message: String,
    val code: Int? = null,
    val broker: String? = null
) : Exception(message)

// Fallo de transporte (red, timeout). El resultado es **incierto**: la orden
// puede haber llegado al broker, asi que nunca se reenvia sin verificar.
class TradeTransportException(
    message: String,
    cause: Throwable? = null
) : Exception(message, cause)

// Errores que valen la pena traducir. (V) mexc.py: ERRORES
object TradeErrors {

    val MEXC: Map<Int, String> = mapOf(
        401 to "Sesion no valida. Revisa la API key.",
        402 to "API key expirada. Crea una nueva.",
        406 to "Tu IP no esta autorizada en MEXC. Agrega la IP actual al whitelist de la key.",
        510 to "Demasiadas peticiones. Espera un segundo.",
        511 to "La key no tiene permiso para esta accion.",
        600 to "Parametro invalido.",
        602 to "Firma invalida. Revisa el secret.",
        1004 to "Cantidad invalida.",
        2001 to "Direccion de orden invalida.",
        2015 to "Precision de precio o cantidad invalida para este contrato.",
        5002 to "La orden TP/SL ya no existe: puede haberse ejecutado o estar cancelandose.",
        5003 to "Precio de TP/SL invalido: MEXC exige que el TP este del lado de la ganancia y el SL del lado de la perdida, tomando como referencia el precio actual.",
        5004 to "La cantidad de la orden mas el TP/SL vigente supera lo cerrable. La orden anterior se cancela de forma asincrona: reintenta en un segundo."
    )

    // el mensaje de IP no autorizada, por broker
    fun ipNotAuthorized(broker: String): String = when (broker) {
        TradeBrokers.MEXC -> "Tu IP no esta autorizada en MEXC. Agrega la IP actual al whitelist de la key."
        TradeBrokers.BINGX -> "Tu IP no esta autorizada en BingX. Agrega la IP actual al whitelist de la key."
        TradeBrokers.BITUNIX -> "Tu IP no esta autorizada en Bitunix. Agrega la IP actual al whitelist de la key."
        else -> "Tu IP no esta autorizada en el broker. Agrega la IP actual al whitelist de la key."
    }
}
