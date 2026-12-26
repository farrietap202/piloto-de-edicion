package app.piloto

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** Modo sin PC: el propio teléfono llama a la API de Claude con la clave de la persona. */
class Agente(private val s: PilotService, private val editor: Editor, private val ajustes: Ajustes) : Conductor {
    private val claude = Claude(
        ajustes.clave ?: throw FalloVisible("Falta la clave de API de Claude."), ajustes.modo,
    ) { s.dormir(it) }

    override fun cortar() = claude.cortar()

    override fun trabajar(): Hecho {
        val contenido = editor.preparar()
        editor.abrir().let { for (i in 0 until it.length()) contenido.put(it.get(i)) }
        val mensajes = JSONArray().put(mensaje("user", contenido))
        val limite = ajustes.gastoMaximo
        var sinHerramienta = 0
        for (paso in 1..MAX_PASOS) {
            s.comprobar()
            val r = claude.enviar(Editor.SISTEMA, Editor.HERRAMIENTAS, mensajes)
            Estado.gastado += r.coste
            s.comprobar()
            if (r.parada == "refusal") throw FalloVisible("Claude no quiso continuar con esta edición.")
            mensajes.put(mensaje("assistant", r.contenido))

            val usos = (0 until r.contenido.length()).map { r.contenido.getJSONObject(it) }.filter { it.optString("type") == "tool_use" }
            if (usos.isEmpty()) {
                if (++sinHerramienta > 2) throw FalloVisible("Claude dejó de dar instrucciones antes de terminar.")
                mensajes.put(mensaje("user", JSONArray().put(texto("Sigue con una herramienta. Cuando termines, llama a terminar."))))
                continue
            }
            sinHerramienta = 0

            val resultados = JSONArray()
            var cancelar: String? = if (r.parada == "tool_use") null else "La respuesta se cortó; repite la acción."
            for ((i, uso) in usos.withIndex()) {
                val motivo = cancelar
                if (motivo != null) {
                    resultados.put(resultado(uso, JSONArray().put(texto(motivo)), error = true))
                    continue
                }
                // Una sola mirada por turno: la del último paso.
                val res = editor.usar(uso.getString("name"), uso.optJSONObject("input") ?: JSONObject(), mirar = i == usos.lastIndex)
                res.hecho?.let { return it }
                if (res.error) cancelar = "No se ejecutó porque falló la acción anterior."
                resultados.put(resultado(uso, res.contenido, res.error))
            }
            mensajes.put(mensaje("user", resultados))
            Estado.detalle(String.format(Locale.ROOT, "Paso %d. Gasto: %.3f USD", paso, Estado.gastado))
            if (Estado.gastado >= limite) {
                throw FalloVisible(String.format(Locale.ROOT, "Paré al llegar al gasto máximo de %.2f USD. El proyecto sigue en CapCut.", limite))
            }
        }
        throw FalloVisible("Paré tras $MAX_PASOS pasos sin terminar. El proyecto sigue en CapCut.")
    }

    private fun texto(t: String) = JSONObject().put("type", "text").put("text", t)
    private fun mensaje(rol: String, c: JSONArray) = JSONObject().put("role", rol).put("content", c)
    private fun resultado(uso: JSONObject, c: JSONArray, error: Boolean) = JSONObject()
        .put("type", "tool_result").put("tool_use_id", uso.getString("id")).put("content", c)
        .apply { if (error) put("is_error", true) }

    private companion object { const val MAX_PASOS = 250 }
}
