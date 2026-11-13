package com.defitracker.app.tradedesk.data.broker

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject

// Lectura de JSON de los brokers: los tres cambian los nombres de los campos
// entre endpoints, asi que se busca el primero que exista.
// (V) bitunix.py: _filas, _numero, _texto

internal fun parseJsonObject(text: String): JsonObject? =
    try {
        Gson().fromJson(text, JsonObject::class.java)
    } catch (_: Exception) {
        null
    }

// Normaliza la respuesta a una lista de filas: algunos endpoints devuelven la
// lista suelta y otros la envuelven en un objeto.
internal fun JsonElement?.rows(): List<JsonObject> {
    val element = this ?: return emptyList()
    if (element.isJsonArray) {
        return element.asJsonArray.mapNotNull { it.takeIf { e -> e.isJsonObject }?.asJsonObject }
    }
    if (!element.isJsonObject) return emptyList()
    val obj = element.asJsonObject
    for (clave in listOf("list", "orderList", "rows", "tickers", "positions", "orders", "data")) {
        val value = obj.get(clave)
        if (value != null && value.isJsonArray) {
            return value.asJsonArray.mapNotNull { it.takeIf { e -> e.isJsonObject }?.asJsonObject }
        }
    }
    return listOf(obj)
}

// Primer campo numerico que exista
internal fun JsonObject.num(vararg keys: String, default: Double = 0.0): Double {
    for (key in keys) {
        val value = get(key)
        if (value == null || value.isJsonNull) continue
        if (value.isJsonPrimitive) {
            val prim = value.asJsonPrimitive
            if (prim.isNumber) return prim.asDouble
            if (prim.isString) prim.asString.trim().toDoubleOrNull()?.let { return it }
        }
    }
    return default
}

// Primer campo de texto que exista
internal fun JsonObject.str(vararg keys: String, default: String = ""): String {
    for (key in keys) {
        val value = get(key)
        if (value == null || value.isJsonNull) continue
        if (value.isJsonPrimitive) {
            val prim = value.asJsonPrimitive
            if (prim.isString) return prim.asString
            if (prim.isNumber) return prim.asString
        }
    }
    return default
}

internal fun JsonObject.boolOrNull(vararg keys: String): Boolean? {
    for (key in keys) {
        val value = get(key)
        if (value == null || value.isJsonNull) continue
        if (!value.isJsonPrimitive) continue
        val prim = value.asJsonPrimitive
        if (prim.isBoolean) return prim.asBoolean
        if (prim.isString) {
            when (prim.asString.trim().lowercase()) {
                "true", "1" -> return true
                "false", "0" -> return false
            }
        }
        if (prim.isNumber) return prim.asDouble != 0.0
    }
    return null
}
