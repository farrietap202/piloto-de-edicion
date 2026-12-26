package app.piloto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoriaTest {
    private fun edicion(musica: String) = Memoria.Edicion("Receta", "limpio", musica, "")

    @Test fun `reconoce una cancion ya usada aunque cambie como se escribe`() {
        val m = Memoria().apply { anotarEdicion(edicion("Sunny Day - Ana; Otra")) }
        assertEquals(listOf("sunny day – ANA"), m.repetidas("sunny day – ANA; Nueva"))
        assertTrue(m.repetidas("Nueva").isEmpty())
    }

    @Test fun `no llevar musica no cuenta como repetir`() {
        val m = Memoria().apply { anotarEdicion(edicion("ninguna")); anotarEdicion(edicion("original")) }
        assertTrue(m.repetidas("Ninguna").isEmpty())
        assertTrue(m.repetidas("original").isEmpty())
    }

    @Test fun `guarda y recupera, sin crecer sin limite`() {
        val m = Memoria()
        repeat(60) { m.anotar("nota  $it"); m.anotarEdicion(edicion("cancion $it")) }
        m.anotar("NOTA 59")
        val r = Memoria.desde(m.aJson())
        assertEquals(m.texto(), r.texto())
        assertEquals(40, r.texto().lines().count { it.startsWith("- nota", ignoreCase = true) })
        assertTrue(r.repetidas("cancion 0").isEmpty())
        assertFalse(r.repetidas("cancion 59").isEmpty())
        assertEquals("", Memoria.desde("roto").texto())
    }
}
