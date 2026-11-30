package com.defitracker.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Balances e Historial comparten una sola lista: si vuelve a copiarse, esto truena.
class ChainsTest {

    @Test
    fun `ids y nombres no se repiten`() {
        assertEquals(Chains.ALL.size, Chains.ALL.map { it.id }.toSet().size)
        assertEquals(Chains.ALL.size, Chains.ALL.map { it.name }.toSet().size)
        assertTrue(Chains.ALL.none { it.id.isBlank() || it.name.isBlank() })
    }

    @Test
    fun `rank sigue el orden de la lista y manda al final lo desconocido`() {
        assertEquals(0, Chains.rank(Chains.ALL.first().name))
        assertEquals(Chains.ALL.lastIndex, Chains.rank(Chains.ALL.last().name))
        assertEquals(Chains.ALL.size, Chains.rank("Desconocida"))
        assertEquals(Chains.ALL.size, Chains.rank(null))
    }
}
