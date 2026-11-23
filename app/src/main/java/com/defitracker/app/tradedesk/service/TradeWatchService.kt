package com.defitracker.app.tradedesk.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.content.ContextCompat
import androidx.core.app.NotificationCompat
import com.defitracker.app.MainActivity
import com.defitracker.app.R
import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.TradeFormat
import com.defitracker.app.tradedesk.session.TradeBrokerGateway
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

// M6 (opcional): mantener posiciones y PnL visibles con la app cerrada.
//
// Regla dura: **solo lectura**. Este servicio nunca abre, cierra ni modifica
// nada: consulta las posiciones de los brokers con claves y actualiza una
// notificacion fija con el numero de posiciones y el PnL abierto.
// (V) docs/TRADE_DESK.md §1: fase opcional 6
@AndroidEntryPoint
class TradeWatchService : Service() {

    @Inject
    lateinit var gateway: TradeBrokerGateway

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        crearCanal()
        startForeground(NOTI_ID, notificacion("Consultando posiciones…"))
        scope.launch { vigilar() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        running = false
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun vigilar() {
        while (scope.isActive) {
            val (cuantas, pnl) = cuenta()
            notificar(
                if (cuantas == 0) {
                    "Sin posiciones abiertas"
                } else {
                    "$cuantas posiciones · ${TradeFormat.pnl(pnl)} USDT"
                }
            )
            delay(INTERVALO_MS)
        }
    }

    // Lee las posiciones de los brokers con claves. Un broker caido no rompe la
    // cuenta: se muestran los que respondieron.
    private suspend fun cuenta(): Pair<Int, Double> {
        var cuantas = 0
        var pnl = 0.0
        for (broker in TradeBrokers.ALL.filter { gateway.connected(it) }) {
            runCatching { gateway.positions(broker) }.onSuccess { lista ->
                cuantas += lista.size
                pnl += lista.sumOf { it.pnl }
            }
        }
        return cuantas to pnl
    }

    private fun notificar(texto: String) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        runCatching { nm.notify(NOTI_ID, notificacion(texto)) }
    }

    private fun notificacion(texto: String) =
        NotificationCompat.Builder(this, CANAL)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Mesa de trading")
            .setContentText(texto)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    this,
                    0,
                    Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            )
            .build()

    private fun crearCanal() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CANAL, "Mesa de trading", NotificationManager.IMPORTANCE_LOW)
                .apply { description = "Posiciones y PnL con la app cerrada (solo lectura)" }
        )
    }

    companion object {
        const val CANAL = "trade_watch"
        const val NOTI_ID = 7421
        private const val INTERVALO_MS = 15_000L

        // El estado vive en el proceso: la pantalla lo lee para pintar el menu.
        @Volatile
        var running: Boolean = false
            private set

        fun start(context: Context) {
            // el flag se pone antes de arrancar: la pantalla lo lee en el acto
            running = true
            ContextCompat.startForegroundService(
                context,
                Intent(context, TradeWatchService::class.java)
            )
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, TradeWatchService::class.java))
            running = false
        }
    }
}
