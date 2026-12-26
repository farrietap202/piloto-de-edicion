package app.piloto

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException

/** Lo que hay que recordar del proyecto que quedó en CapCut para poder cambiarlo o exportarlo después. */
class Proyecto(
    val clips: List<Clip>,
    /** Lo que se oye en cada vídeo, en el mismo orden. */
    val oido: List<String>,
    val instrucciones: String,
    var plan: String = "",
    var resumen: String = "",
    var subtitulos: Boolean = false,
    /** Falso si la edición se paró a medias. */
    var completo: Boolean = false,
    val cambios: MutableList<String> = ArrayList(),
) {
    fun guardar(c: Context) {
        val lista = JSONArray()
        for ((i, v) in clips.withIndex()) {
            lista.put(JSONObject().put("uri", v.uri.toString()).put("nombre", v.nombre).put("segundos", v.segundos)
                .put("ancho", v.ancho).put("alto", v.alto).put("oido", oido[i]))
        }
        val j = JSONObject().put("clips", lista).put("instrucciones", instrucciones).put("plan", plan).put("resumen", resumen)
            .put("subtitulos", subtitulos).put("completo", completo).put("cambios", JSONArray(cambios))
        archivo(c).writeText(j.toString())
        actual = this
        leido = true
    }

    companion object {
        private var actual: Proyecto? = null
        private var leido = false
        private fun archivo(c: Context) = File(c.filesDir, "proyecto.json")

        @Synchronized fun leer(c: Context): Proyecto? {
            if (!leido) {
                leido = true
                actual = try { desde(JSONObject(archivo(c).readText())) } catch (e: IOException) { null } catch (e: JSONException) { null }
            }
            return actual
        }

        private fun desde(j: JSONObject): Proyecto {
            val lista = j.getJSONArray("clips").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
            return Proyecto(
                lista.map { Clip(Uri.parse(it.getString("uri")), it.getString("nombre"), it.getDouble("segundos"), it.getInt("ancho"), it.getInt("alto")) },
                lista.map { it.getString("oido") }, j.getString("instrucciones"), j.getString("plan"), j.getString("resumen"),
                j.getBoolean("subtitulos"), j.getBoolean("completo"),
                j.getJSONArray("cambios").let { a -> (0 until a.length()).mapTo(ArrayList()) { a.getString(it) } },
            )
        }
    }
}
