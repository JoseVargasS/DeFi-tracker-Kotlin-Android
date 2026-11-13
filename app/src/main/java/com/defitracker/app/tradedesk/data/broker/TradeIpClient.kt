package com.defitracker.app.tradedesk.data.broker

import com.defitracker.app.tradedesk.domain.model.TradeIp
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

// IP publica de salida.
//
// La key esta atada a la IP y el exchange ve la que usa la conexion: si el
// cliente sale por IPv6 (BingX responde `100419`), whitelistear la IPv4 no
// sirve. Se consultan las dos: la IPv4 forzada (como los clientes) y la IPv6
// con el DNS normal.
// (V) session.py: _cargar_ip
@Singleton
class TradeIpClient @Inject constructor() {

    // IPv4 forzada: el mismo cliente que habla con los brokers
    private val v4 = TradeHttp.client(5)

    // IPv6: aqui el DNS normal, porque el host solo resuelve en IPv6
    private val v6 = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .build()

    // Cada parte por separado: si falla una, la otra sigue serve.
    suspend fun fetch(): TradeIp = TradeIp(fetchV4(), fetchV6())

    private suspend fun fetchV4(): String = try {
        get(v4, "https://api.ipify.org")
    } catch (_: Exception) {
        ""
    }

    private suspend fun fetchV6(): String = try {
        get(v6, "https://api6.ipify.org")
    } catch (_: Exception) {
        ""
    }

    private suspend fun get(client: OkHttpClient, url: String): String =
        suspendCancellableCoroutine { cont ->
            val call = client.newCall(Request.Builder().url(url).get().build())
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isCancelled) return
                    cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use {
                        cont.resume(it.body?.string()?.trim().orEmpty())
                    }
                }
            })
        }
}
