package com.defitracker.app.tradedesk.domain.archive

import com.defitracker.app.tradedesk.domain.model.OperationRow
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject

// Lectura y escritura de `operaciones.json` con el **mismo esquema** del
// escritorio: el usuario puede copiar su archivo del PC al telefono.
// (V) plan §7.2, archivo.py
internal object TradeArchiveJson {

    private val gson = Gson()

    // Null si el archivo no es una lista de filas: el llamador lo pone en cuarentena.
    fun read(text: String): List<OperationRow>? {
        val root = try {
            gson.fromJson(text, JsonArray::class.java)
        } catch (_: Exception) {
            null
        } ?: return null
        val out = mutableListOf<OperationRow>()
        for (element in root) {
            if (!element.isJsonObject) continue
            val obj = element.asJsonObject
            val key = obj.get("_clave")?.takeIf { it.isJsonPrimitive }?.asString ?: continue
            out.add(
                OperationRow(
                    symbol = obj.str("symbol"),
                    exchange = obj.str("_exchange"),
                    side = obj.str("lado"),
                    qty = obj.num("qty"),
                    entry = obj.num("entrada"),
                    exit = obj.num("salida"),
                    pnl = obj.num("pnl"),
                    fee = obj.num("fee"),
                    openedAt = obj.num("apertura").toLong(),
                    closedAt = obj.num("cierre").toLong(),
                    openedQty = obj.num("abierta"),
                    closedQty = obj.num("cerrada"),
                    state = obj.str("estado"),
                    key = key,
                    orderRef = obj.num("_orden").toLong(),
                    orderIds = obj.get("_ordenes")
                        ?.takeIf { it.isJsonArray }
                        ?.asJsonArray
                        ?.mapNotNull { if (it.isJsonPrimitive) it.asString else null }
                        ?: emptyList()
                )
            )
        }
        return out
    }

    fun write(rows: List<OperationRow>): String {
        val array = JsonArray()
        for (row in rows) {
            array.add(
                JsonObject().apply {
                    addProperty("symbol", row.symbol)
                    addProperty("_exchange", row.exchange)
                    addProperty("lado", row.side)
                    addProperty("qty", row.qty)
                    addProperty("entrada", row.entry)
                    addProperty("salida", row.exit)
                    addProperty("pnl", row.pnl)
                    addProperty("fee", row.fee)
                    addProperty("apertura", row.openedAt)
                    addProperty("cierre", row.closedAt)
                    addProperty("abierta", row.openedQty)
                    addProperty("cerrada", row.closedQty)
                    addProperty("estado", row.state)
                    addProperty("_clave", row.key)
                    addProperty("_orden", row.orderRef)
                    add(
                        "_ordenes",
                        JsonArray().apply { row.orderIds.forEach { add(it) } }
                    )
                }
            )
        }
        return gson.toJson(array)
    }

    private fun JsonObject.str(key: String): String =
        get(key)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()

    private fun JsonObject.num(key: String): Double {
        val value = get(key) ?: return 0.0
        if (!value.isJsonPrimitive) return 0.0
        val prim = value.asJsonPrimitive
        return if (prim.isNumber) prim.asDouble else prim.asString.trim().toDoubleOrNull() ?: 0.0
    }
}
