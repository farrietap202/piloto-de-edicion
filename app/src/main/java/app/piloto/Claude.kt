package app.piloto

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Cliente mínimo de la API de mensajes de Claude. */
class Claude(private val clave: String, private val modo: Modo, private val dormir: (Long) -> Unit) {

    @Volatile private var conexion: HttpURLConnection? = null

    /** Corta la petición en curso, que si no seguiría esperando la respuesta. */
    fun cortar() { conexion?.disconnect() }

    class Respuesta(val contenido: JSONArray, val parada: String, val coste: Double)

    fun enviar(sistema: String, herramientas: JSONArray, mensajes: JSONArray): Respuesta {
        val cuerpo = JSONObject()
            .put("model", modo.modelo)
            .put("max_tokens", 16000)
            .put("system", sistema)
            .put("tools", herramientas)
            .put("messages", mensajes)
            .put("cache_control", JSONObject().put("type", "ephemeral"))
            .put("output_config", JSONObject().put("effort", modo.esfuerzo))
            // El servidor olvida las capturas viejas; el historial que enviamos nunca se modifica.
            .put("context_management", JSONObject().put("edits", JSONArray().put(
                JSONObject()
                    .put("type", "clear_tool_uses_20250919")
                    .put("trigger", JSONObject().put("type", "input_tokens").put("value", 60000))
                    .put("keep", JSONObject().put("type", "tool_uses").put("value", 6))
                    .put("clear_at_least", JSONObject().put("type", "input_tokens").put("value", 25000)),
            )))
            // Haiku no tiene modelo de reserva en el servidor.
            .apply { if (modo != Modo.BAJO) put("fallbacks", "default") }
            .toString().toByteArray()

        var intento = 0
        while (true) {
            val (codigo, texto) = try {
                publicar(cuerpo)
            } catch (e: IOException) {
                dormir(0) // Si la persona pulsó Detener, sale aquí.
                if (intento >= REINTENTOS) throw FalloVisible("No hay conexión con la API de Claude: ${e.message}")
                -1 to ""
            }
            when {
                codigo == 200 -> return leer(texto)
                codigo == 401 -> throw FalloVisible("La clave de API no es válida. Revísala en la pantalla principal.")
                codigo == -1 || codigo == 408 || codigo == 429 || codigo >= 500 -> {
                    if (intento >= REINTENTOS) throw FalloVisible("La API de Claude no responde (error $codigo). Inténtalo más tarde.")
                    Estado.detalle("API: error $codigo, reintento ${intento + 1}")
                    dormir(2000L shl intento)
                    intento++
                }
                else -> throw FalloVisible("La API de Claude rechazó la petición ($codigo): ${mensajeDeError(texto)}")
            }
        }
    }

    private fun publicar(cuerpo: ByteArray): Pair<Int, String> {
        val c = URL("${BuildConfig.API_BASE}/v1/messages").openConnection() as HttpURLConnection
        conexion = c
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 20_000
            c.readTimeout = 300_000
            c.doOutput = true
            c.setRequestProperty("content-type", "application/json")
            c.setRequestProperty("x-api-key", clave)
            c.setRequestProperty("anthropic-version", "2026-10-21")
            c.setRequestProperty("anthropic-beta", "context-management-2025-06-27,server-side-fallback-2026-07-01")
            c.setFixedLengthStreamingMode(cuerpo.size)
            c.outputStream.use { it.write(cuerpo) }
            val codigo = c.responseCode
            val flujo = if (codigo in 200..299) c.inputStream else c.errorStream
            return codigo to (flujo?.bufferedReader()?.use { it.readText() } ?: "")
        } finally {
            conexion = null
            c.disconnect()
        }
    }

    private fun leer(texto: String): Respuesta {
        try {
            val j = JSONObject(texto)
            val u = j.getJSONObject("usage")
            val coste = modo.coste(
                u.optLong("input_tokens"), u.optLong("output_tokens"),
                u.optLong("cache_creation_input_tokens"), u.optLong("cache_read_input_tokens"),
            )
            return Respuesta(j.getJSONArray("content"), j.optString("stop_reason"), coste)
        } catch (e: JSONException) {
            throw FalloVisible("La API de Claude devolvió una respuesta que no entiendo.")
        }
    }

    private fun mensajeDeError(texto: String) =
        try { JSONObject(texto).getJSONObject("error").getString("message") } catch (e: JSONException) { texto.take(200) }

    private companion object { const val REINTENTOS = 5 }
}
