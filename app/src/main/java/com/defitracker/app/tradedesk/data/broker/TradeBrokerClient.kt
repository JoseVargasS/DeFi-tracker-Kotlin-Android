package com.defitracker.app.tradedesk.data.broker

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Headers.Companion.toHeaders
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

// Respuesta cruda del broker: el codigo HTTP y el cuerpo.
// El status no decide nada: los tres brokers meten el error en el cuerpo.
data class TradeResponse(val code: Int, val body: String)

// Base de los tres clientes: solo transporte. Cada broker interpreta su
// envelope (MEXC `success`, Bitunix/BingX `code`) en su subclase.
abstract class TradeBrokerClient(val exchange: String) {

    protected abstract val baseUrl: String

    protected open val httpClient: OkHttpClient by lazy { TradeHttp.client() }

    // Red sin reintentos: OkHttp reintentaria solo y podria duplicar una orden.
    protected suspend fun execute(request: Request): TradeResponse =
        suspendCancellableCoroutine { cont ->
            val call = httpClient.newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isCancelled) return
                    cont.resumeWithException(
                        TradeTransportException(e.message ?: "Fallo de red", e)
                    )
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use {
                        cont.resume(TradeResponse(it.code, it.body?.string().orEmpty()))
                    }
                }
            })
        }

    protected fun url(path: String, query: Map<String, String> = emptyMap()): HttpUrl {
        val builder = (baseUrl.trimEnd('/') + path).toHttpUrlOrNull()?.newBuilder()
            ?: throw IllegalStateException("URL invalida: $baseUrl$path")
        query.forEach { (key, value) -> builder.addQueryParameter(key, value) }
        return builder.build()
    }

    protected suspend fun get(
        path: String,
        query: Map<String, String> = emptyMap(),
        headers: Map<String, String> = emptyMap()
    ): TradeResponse {
        val request = Request.Builder()
            .url(url(path, query))
            .headers(headers.toHeaders())
            .get()
            .build()
        return execute(request)
    }

    protected suspend fun post(
        path: String,
        body: String,
        headers: Map<String, String> = emptyMap()
    ): TradeResponse {
        val request = Request.Builder()
            .url(url(path))
            .headers(headers.toHeaders())
            .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        return execute(request)
    }

    protected suspend fun delete(
        path: String,
        query: Map<String, String> = emptyMap(),
        headers: Map<String, String> = emptyMap()
    ): TradeResponse {
        val request = Request.Builder()
            .url(url(path, query))
            .headers(headers.toHeaders())
            .delete()
            .build()
        return execute(request)
    }

    // BingX manda los POST en la query con el cuerpo vacio: con
    // "application/json" el broker responde 109400.
    protected suspend fun postQuery(
        path: String,
        query: Map<String, String>,
        headers: Map<String, String> = emptyMap()
    ): TradeResponse {
        val request = Request.Builder()
            .url(url(path, query))
            .headers(headers.toHeaders())
            .post(ByteArray(0).toRequestBody(null))
            .build()
        return execute(request)
    }
}
