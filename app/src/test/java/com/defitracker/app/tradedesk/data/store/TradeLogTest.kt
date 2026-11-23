package com.defitracker.app.tradedesk.data.store

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDateTime

// trades.log: una linea por evento y rotacion de 1 MB con tres copias.
// (V) tests/test_respaldos_y_config.py: test_log_rota_a_un_mega, ...
class TradeLogTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val hora = LocalDateTime.of(2026, 11, 22, 18, 30, 5)

    @Test
    fun `escribe la hora local y el mensaje`() {
        val archivo = File(folder.root, "trades.log")
        TradeLog.append(archivo, "OK  LONG enviado", ahora = hora)

        val lineas = archivo.readLines()
        assertEquals(listOf("2026-11-22 18:30:05  OK  LONG enviado"), lineas)
    }

    @Test
    fun `no rota mientras no pase el limite`() {
        val archivo = File(folder.root, "trades.log")
        archivo.writeText("x".repeat(1_000))

        TradeLog.append(archivo, "hola", ahora = hora)

        assertTrue(archivo.readText().contains("hola"))
        assertTrue(!File(folder.root, "trades.log.1").exists())
    }

    @Test
    fun `al pasar un mega rota y sigue escribiendo`() {
        val archivo = File(folder.root, "trades.log")
        archivo.writeText("x".repeat(1_000_005))

        TradeLog.append(archivo, "hola", ahora = hora)

        // la copia se lleva el contenido viejo y el archivo nuevo solo la linea
        assertTrue(File(folder.root, "trades.log.1").exists())
        assertEquals(1_000_005L, File(folder.root, "trades.log.1").length())
        assertEquals(listOf("2026-11-22 18:30:05  hola"), archivo.readLines())
    }

    @Test
    fun `la rotacion respeta tres copias`() {
        val archivo = File(folder.root, "trades.log")
        archivo.writeText("x".repeat(1_000_005))
        File(folder.root, "trades.log.1").writeText("b")
        File(folder.root, "trades.log.2").writeText("c")
        File(folder.root, "trades.log.3").writeText("d")

        TradeLog.append(archivo, "nueva", ahora = hora)

        // .3 se descarta, .2 pasa a .3 y .1 a .2: nunca hay 4 copias
        assertEquals("c", File(folder.root, "trades.log.3").readText())
        assertEquals("b", File(folder.root, "trades.log.2").readText())
        assertTrue(File(folder.root, "trades.log.1").exists())
        assertTrue(!File(folder.root, "trades.log.4").exists())
    }

    @Test
    fun `crea la carpeta si no existe`() {
        val archivo = File(folder.root, "tradedesk/trades.log")

        TradeLog.append(archivo, "hola", ahora = hora)

        assertEquals(listOf("2026-11-22 18:30:05  hola"), archivo.readLines())
    }
}
