package com.defitracker.app.tradedesk.data.store

import android.content.Context
import com.defitracker.app.data.remote.optString
import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.model.TradeCard
import com.defitracker.app.tradedesk.domain.model.TradeConfig
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import dagger.hilt.android.qualifiers.ApplicationContext
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import javax.inject.Inject
import javax.inject.Singleton

// Configuracion de la mesa: mismo esquema que el config.json del escritorio, en
// filesDir/tradedesk/config.json, para poder copiar el archivo del PC al telefono.
// (V) session.py: config.json
@Singleton
class TradeConfigStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val archivo: java.io.File
        get() = java.io.File(context.filesDir, "tradedesk/config.json")

    // Aviso para la barra de estado (fallo de lectura o escritura), igual que
    // el escritorio. Un fallo no borra el archivo anterior.
    var status: String? = null
        private set

    // Si el archivo no se puede leer: no se borra, se avisa y se arranca sin tarjetas.
    fun read(): TradeConfig {
        status = null
        if (!archivo.exists()) return TradeConfig()
        return try {
            val root = Gson().fromJson(archivo.readText(), JsonObject::class.java)
            val cards = root.getAsJsonArray("cards") ?: JsonArray()
            TradeConfig(cards.mapNotNull { readCard(it) })
        } catch (e: Exception) {
            status = "No se pudo leer config.json: ${e.message ?: "error"}"
            TradeConfig()
        }
    }

    // Escritura atomica (tmp + rename): un fallo a mitad no deja el archivo a
    // medias ni se lleva el anterior. (V) session.py: _guardar_config
    fun write(config: TradeConfig) {
        status = null
        val root = JsonObject().apply {
            add("cards", JsonArray().apply {
                config.cards.forEach { add(writeCard(it)) }
            })
        }
        val file = archivo
        val tmp = java.io.File(file.parentFile, file.name + ".tmp")
        try {
            file.parentFile?.mkdirs()
            tmp.writeText(root.toString())
            try {
                Files.move(
                    tmp.toPath(),
                    file.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE
                )
            } catch (_: Exception) {
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (e: Exception) {
            status = "No se pudo guardar config.json: ${e.message ?: "error"}"
            tmp.delete()
        }
    }

    // Importar el config.json del PC: se valida parseando con las mismas reglas
    // de compatibilidad y se guarda normalizado. Devuelve las tarjetas o null si
    // el archivo no es un config.
    // (V) docs/TRADE_DESK.md §7: import desde el PC
    fun importText(text: String): TradeConfig? {
        val root = try {
            Gson().fromJson(text, JsonObject::class.java)
        } catch (_: Exception) {
            return null
        } ?: return null
        val cards = root.getAsJsonArray("cards") ?: return null
        val config = TradeConfig(cards.mapNotNull { readCard(it) })
        write(config)
        return config
    }

    private fun readCard(element: com.google.gson.JsonElement?): TradeCard? {
        val obj = element?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
        val symbol = obj.optString("symbol").orEmpty()
        if (symbol.isEmpty()) return null
        val id = obj.optString("id").orEmpty().ifEmpty { symbol }
        // tarjetas viejas (sin exchange) son de MEXC; una tarjeta sin broker
        // elegido se guarda con "" y se respeta
        val exchange = if (obj.has("exchange")) obj.optString("exchange").orEmpty() else TradeBrokers.MEXC
        return TradeCard(
            id = id,
            symbol = symbol,
            exchange = exchange,
            leverage = obj.optString("leverage").orEmpty().ifEmpty { "10" },
            marginMode = obj.optString("margin").orEmpty().ifEmpty { "Aislado" },
            sizeMode = obj.optString("size_mode").orEmpty().ifEmpty { "Margen" }
        )
    }

    private fun writeCard(card: TradeCard): JsonObject = JsonObject().apply {
        addProperty("id", card.id)
        addProperty("symbol", card.symbol)
        addProperty("exchange", card.exchange)
        addProperty("leverage", card.leverage)
        addProperty("margin", card.marginMode)
        addProperty("size_mode", card.sizeMode)
    }
}
