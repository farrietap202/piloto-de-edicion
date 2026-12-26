package app.piloto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class VersionTest {
    private fun ficha(archivo: String = "piloto-de-edicion-0.5.apk", sha: String = "AB".repeat(32), bytes: Long = 30) =
        """{"codigo":5,"nombre":"0.5","archivo":"$archivo","bytes":$bytes,"sha256":"$sha","novedades":"Más rápida"}"""

    @Test fun `lee una ficha correcta`() {
        val v = Version.leer(ficha())
        assertEquals(5, v.codigo)
        assertEquals("ab".repeat(32), v.sha256)
        assertEquals("Más rápida", v.novedades)
    }

    @Test fun `rechaza fichas rotas o que apuntan a otro sitio`() {
        for (mala in listOf("no es json", "{}", ficha(archivo = "../otro/x.apk"), ficha(archivo = "x.zip"), ficha(sha = "123"), ficha(bytes = 0), ficha(bytes = 1L shl 40))) {
            assertThrows(IOException::class.java) { Version.leer(mala) }
        }
    }
}
