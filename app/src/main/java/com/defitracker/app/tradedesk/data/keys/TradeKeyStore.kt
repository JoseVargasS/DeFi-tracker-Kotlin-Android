package com.defitracker.app.tradedesk.data.keys

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.defitracker.app.data.remote.optString
import com.google.gson.Gson
import com.google.gson.JsonObject
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

// Claves de la mesa: cifradas con una clave del AndroidKeyStore que no sale del telefono.
// El blob vive en noBackupFilesDir (nunca se copia al backup) y el AAD es el nombre del
// broker: un blob no se puede usar bajo otro broker.
// Reglas de la app: la key nunca pasa por DataStore, Room, logs, BuildConfig ni Compose.
@Singleton
class TradeKeyStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val archivo: java.io.File
        get() = java.io.File(context.noBackupFilesDir, "tradedesk/keys.bin")

    private fun keystore(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun secretKey(): SecretKey {
        val store = keystore()
        (store.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                // operar exige el telefono desbloqueado, no biometria por orden
                .setUserAuthenticationRequired(false)
                .build()
        )
        return generator.generateKey()
    }

    fun has(broker: String): Boolean = readBlob(broker) != null

    // Devuelve key y secret, o null si el broker no tiene claves guardadas.
    fun load(broker: String): TradeKeys? {
        val blob = readBlob(broker) ?: return null
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                secretKey(),
                GCMParameterSpec(128, Base64.decode(blob.iv, Base64.NO_WRAP))
            )
            cipher.updateAAD(broker.toByteArray(Charsets.UTF_8))
            val plain = cipher.doFinal(Base64.decode(blob.data, Base64.NO_WRAP))
            val json = Gson().fromJson(String(plain, Charsets.UTF_8), JsonObject::class.java)
            val key = json.optString("key") ?: return null
            val secret = json.optString("secret") ?: return null
            TradeKeys(key, secret)
        } catch (_: Exception) {
            null
        }
    }

    fun save(broker: String, keys: TradeKeys) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        cipher.updateAAD(broker.toByteArray(Charsets.UTF_8))
        val plain = JsonObject().apply {
            addProperty("key", keys.key)
            addProperty("secret", keys.secret)
        }.toString().toByteArray(Charsets.UTF_8)
        val blob = TradeKeyBlob(
            iv = Base64.encodeToString(cipher.iv, Base64.NO_WRAP),
            data = Base64.encodeToString(cipher.doFinal(plain), Base64.NO_WRAP)
        )
        writeBlob(broker, blob)
    }

    fun clear(broker: String) {
        val root = JsonObject()
        readAll().forEach { (name, blob) ->
            if (name != broker) root.add(name, blob.toJson())
        }
        writeAll(root)
    }

    private fun readBlob(broker: String): TradeKeyBlob? = readAll()[broker]

    private fun readAll(): Map<String, TradeKeyBlob> {
        val file = archivo
        if (!file.exists()) return emptyMap()
        return try {
            val root = Gson().fromJson(file.readText(), JsonObject::class.java)
            root.entrySet().associate { (name, value) ->
                val obj = value.asJsonObject
                name to TradeKeyBlob(
                    obj.optString("iv").orEmpty(),
                    obj.optString("data").orEmpty()
                )
            }
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun writeBlob(broker: String, blob: TradeKeyBlob) {
        val root = JsonObject()
        readAll().forEach { (name, value) -> root.add(name, value.toJson()) }
        root.add(broker, blob.toJson())
        writeAll(root)
    }

    private fun writeAll(root: JsonObject) {
        val file = archivo
        file.parentFile?.mkdirs()
        val tmp = java.io.File(file.parentFile, file.name + ".tmp")
        tmp.writeText(root.toString())
        if (file.exists()) file.delete()
        tmp.renameTo(file)
    }

    private data class TradeKeyBlob(val iv: String, val data: String) {
        fun toJson(): JsonObject = JsonObject().apply {
            addProperty("iv", iv)
            addProperty("data", data)
        }
    }

    private companion object {
        const val ALIAS = "tradedesk-keys"
    }
}

// Credenciales de un broker. (V) creds.py
data class TradeKeys(val key: String, val secret: String)
