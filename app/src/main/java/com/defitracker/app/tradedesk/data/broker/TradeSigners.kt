package com.defitracker.app.tradedesk.data.broker

import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

// Firmas de los tres brokers, puras: reciben los valores y devuelven el texto
// que se firma. (V) plan §4.1-4.3, identico a mexc.py/bitunix.py/bingx.py
object TradeMexcSigner {

    // HMAC-SHA256(secret, apiKey + ts + payload) en hex
    fun sign(secret: String, apiKey: String, ts: String, payload: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val msg = (apiKey + ts + payload).toByteArray(Charsets.UTF_8)
        return mac.doFinal(msg).toHex()
    }

    // Query string ordenado por clave, sin nulos: k=v&k2=v2
    fun queryString(params: Map<String, Any?>): String =
        params.entries
            .filter { it.value != null }
            .sortedBy { it.key }
            .joinToString("&") { "${it.key}=${it.value}" }
}

object TradeBitunixSigner {

    // SHA256(SHA256(nonce + timestamp + apiKey + queryParams + body) + secret) en hex
    fun sign(
        secret: String,
        apiKey: String,
        nonce: String,
        timestamp: String,
        queryParams: String,
        body: String
    ): String {
        val inner = sha256Hex(nonce + timestamp + apiKey + queryParams + body)
        return sha256Hex(inner + secret)
    }

    // Bitunix firma los params SIN separadores: `id=1&uid=200` -> "id1uid200".
    // Con `&`/`=` el broker responde 10007 Signature Error.
    fun concatParams(params: Map<String, Any?>): String =
        params.entries
            .filter { it.value != null }
            .sortedBy { it.key }
            .joinToString("") { "${it.key}${it.value}" }
}

object TradeBingxSigner {

    // Params ordenados + `timestamp` al final -> HMAC-SHA256(secret, query) en hex.
    // La firma viaja como parametro `signature`; la key va en la cabecera.
    fun signedParams(secret: String, params: Map<String, Any?>, timestamp: String): Map<String, String> {
        val limpio = params.filterValues { it != null }
        val orden = limpio.entries
            .sortedBy { it.key }
            .map { it.key to it.value.toString() }
            .toMutableList()
        orden.add("timestamp" to timestamp)
        val consulta = orden.joinToString("&") { "${it.first}=${it.second}" }
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val firma = mac.doFinal(consulta.toByteArray(Charsets.UTF_8)).toHex()
        val firmado = LinkedHashMap<String, String>()
        orden.forEach { (clave, valor) -> firmado[clave] = valor }
        firmado["signature"] = firma
        return firmado
    }
}

internal fun sha256Hex(text: String): String =
    MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray(Charsets.UTF_8))
        .toHex()

internal fun ByteArray.toHex(): String {
    val out = StringBuilder(size * 2)
    for (b in this) {
        val v = b.toInt() and 0xFF
        out.append(HEX[v ushr 4]).append(HEX[v and 0x0F])
    }
    return out.toString()
}

private const val HEX = "0123456789abcdef"
