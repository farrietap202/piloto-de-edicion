package app.piloto

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

class InstaladorTest {
    private val guion = File("src/main/assets/pc/piloto.ps1").readText()

    @Test fun `la conexion es un JSON que Claude Code entiende`() {
        val p = JSONObject(ServidorPc.conexion("192.168.1.20", "abc")).getJSONObject("mcpServers").getJSONObject("piloto")
        assertEquals("http://192.168.1.20:8765/mcp", p.getString("url"))
        assertEquals("Bearer abc", p.getJSONObject("headers").getString("Authorization"))
    }

    @Test fun `nada del guion cierra antes de tiempo el texto que se pega`() {
        assertFalse(guion.lines().any { it.startsWith("'@") })
        System.getenv("PILOTO_INSTALADOR")?.let { File(it).writeText(ServidorPc.instalador(guion, ServidorPc.conexion("127.0.0.1", "abc"))) }
    }
}
