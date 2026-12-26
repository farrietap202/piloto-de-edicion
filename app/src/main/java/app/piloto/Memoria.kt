package app.piloto

import android.content.Context
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.Locale

/** Lo que se recuerda de una edición a otra: qué se usó, para no repetirlo, y cómo es el CapCut de esta persona. */
class Memoria(
    private val ediciones: MutableList<Edicion> = ArrayList(),
    private val notas: MutableList<String> = ArrayList(),
) {
    class Edicion(val tipo: String, val estilo: String, val musica: String, val efectos: String)

    fun anotarEdicion(e: Edicion) {
        ediciones.add(e)
        while (ediciones.size > MAX_EDICIONES) ediciones.removeAt(0)
    }

    fun anotar(nota: String) {
        val corta = nota.replace(Regex("\\s+"), " ").trim().take(LARGO_NOTA)
        if (corta.isEmpty()) return
        notas.removeAll { it.equals(corta, ignoreCase = true) }
        notas.add(corta)
        while (notas.size > MAX_NOTAS) notas.removeAt(0)
    }

    /** Las canciones de [musica], separadas por punto y coma, que ya sonaron en ediciones anteriores. */
    fun repetidas(musica: String): List<String> {
        val usadas = ediciones.flatMap { canciones(it.musica) }.map(::clave).toSet()
        return canciones(musica).filter { clave(it) in usadas }
    }

    fun texto(): String = buildString {
        if (notas.isNotEmpty()) append("Lo que ya sabes del CapCut de esta persona, por ediciones anteriores (si la pantalla lo contradice, manda la pantalla):\n")
        notas.forEach { append("- ").append(it).append('\n') }
        if (ediciones.isNotEmpty()) append("Ediciones anteriores, de la más antigua a la más reciente. No repitas su música, y no calques su estilo:\n")
        ediciones.forEach {
            append("- ").append(it.tipo).append(". Estilo: ").append(it.estilo).append(". Música: ").append(it.musica.ifBlank { "ninguna" })
            if (it.efectos.isNotBlank()) append(". Efectos de sonido: ").append(it.efectos)
            append('\n')
        }
    }.trim()

    fun aJson(): String = JSONObject().put("notas", JSONArray(notas)).put("ediciones", JSONArray().also { a ->
        ediciones.forEach { a.put(JSONObject().put("tipo", it.tipo).put("estilo", it.estilo).put("musica", it.musica).put("efectos", it.efectos)) }
    }).toString()

    fun guardar(c: Context) = archivo(c).writeText(aJson())

    companion object {
        private const val MAX_EDICIONES = 15
        private const val MAX_NOTAS = 40
        private const val LARGO_NOTA = 220
        private val SIN_MUSICA = setOf("", "ninguna", "original", "sin música", "la original", "no")

        private fun archivo(c: Context) = File(c.filesDir, "memoria.json")

        private fun canciones(t: String) = t.split(';', '\n').map { it.trim() }.filter { it.lowercase(Locale.ROOT) !in SIN_MUSICA }

        private fun clave(t: String) = t.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }

        fun leer(c: Context): Memoria = try { desde(archivo(c).readText()) } catch (e: IOException) { Memoria() }

        fun desde(texto: String): Memoria = try {
            val j = JSONObject(texto)
            val e = j.getJSONArray("ediciones")
            val n = j.getJSONArray("notas")
            Memoria(
                (0 until e.length()).mapTo(ArrayList()) { i -> e.getJSONObject(i).let { Edicion(it.getString("tipo"), it.getString("estilo"), it.getString("musica"), it.getString("efectos")) } },
                (0 until n.length()).mapTo(ArrayList()) { n.getString(it) },
            )
        } catch (e: JSONException) {
            Memoria()
        }

        fun borrar(c: Context) { archivo(c).delete() }
    }
}
