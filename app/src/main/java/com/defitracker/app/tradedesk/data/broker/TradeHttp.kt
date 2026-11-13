package com.defitracker.app.tradedesk.data.broker

import okhttp3.Dns
import okhttp3.OkHttpClient
import java.net.Inet4Address
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

// Transporte de la mesa: un cliente propio, con las reglas que pide el trading.
// (A) el escritorio usa httpx; aqui OkHttp con las mismas garantias.
object TradeHttp {

    // el WAF de MEXC devuelve 403 con el User-Agent por defecto de las librerias
    const val USER_AGENT: String =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    // IPv4 forzada: las keys estan atadas a la IPv4 del usuario y sin esto la
    // conexion puede salir por IPv6 (BingX responde 100419)
    private val ipv4Dns = object : Dns {
        override fun lookup(hostname: String): List<java.net.InetAddress> {
            val v4 = Dns.SYSTEM.lookup(hostname).filterIsInstance<Inet4Address>()
            if (v4.isEmpty()) throw UnknownHostException("Sin IPv4 para $hostname")
            return v4
        }
    }

    // connect 8 s, read 15 s, write 15 s. retryOnConnectionFailure(false): un reintento
    // automatico de OkHttp duplicaria una orden.
    fun client(timeoutSeconds: Int = 15): OkHttpClient = OkHttpClient.Builder()
        .dns(ipv4Dns)
        .connectTimeout(timeoutSeconds.toLong(), TimeUnit.SECONDS)
        .readTimeout(timeoutSeconds.toLong(), TimeUnit.SECONDS)
        .writeTimeout(timeoutSeconds.toLong(), TimeUnit.SECONDS)
        .callTimeout(timeoutSeconds.toLong() * 2, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .addInterceptor { chain ->
            chain.proceed(
                chain.request().newBuilder()
                    .header("User-Agent", USER_AGENT)
                    .build()
            )
        }
        .build()

    // MEXC tiene su propio timeout (8 s) y header de JSON
    fun mexcClient(): OkHttpClient = OkHttpClient.Builder()
        .dns(ipv4Dns)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .callTimeout(23, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .addInterceptor { chain ->
            chain.proceed(
                chain.request().newBuilder()
                    .header("User-Agent", USER_AGENT)
                    .header("Content-Type", "application/json")
                    .build()
            )
        }
        .build()
}
