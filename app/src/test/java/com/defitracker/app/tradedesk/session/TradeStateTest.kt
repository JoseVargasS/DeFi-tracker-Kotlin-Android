package com.defitracker.app.tradedesk.session

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// AGENTS.md: "DRY-RUN starts ON on every cold start and is never persisted". Las dos
// reglas se cumplen porque TradeState no recibe nada por constructor: no tiene a donde
// escribir el valor. Si alguien lo persiste (prefs, config.json, keystore), esa clase
// necesita una dependencia, `TradeState()` deja de compilar y este test lo avisa.
class TradeStateTest {

    @Test
    fun `dry-run arranca encendido`() {
        assertTrue(TradeState().dryRun.value)
    }

    @Test
    fun `apagarlo no sobrevive a un arranque en frio`() {
        val caliente = TradeState()
        caliente.dryRun.value = false
        assertFalse(caliente.dryRun.value)

        // arranque en frio = instancia nueva: vuelve a encendido
        assertTrue(TradeState().dryRun.value)
    }

    @Test
    fun `el estado no guarda nada por si mismo`() {
        // sin constructor con dependencias no hay por donde persistir el dry-run
        val constructores = TradeState::class.java.declaredConstructors
        constructores.forEach { ctor ->
            assertTrue(
                "TradeState recibiria ${ctor.parameterTypes.toList()}: ahi se colaria la persistencia",
                ctor.parameterTypes.isEmpty()
            )
        }
    }
}