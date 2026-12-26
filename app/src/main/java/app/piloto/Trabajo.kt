package app.piloto

import android.net.Uri
import android.os.Handler
import android.os.Looper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArraySet

/** Lo que la persona pide: vídeos originales e instrucciones. */
data class Pedido(val videos: List<Uri>, val instrucciones: String)

enum class Fase { QUIETO, EN_MARCHA, HECHO, FALLO, DETENIDO }

/** Estado del trabajo en curso, visible desde la pantalla principal. */
object Estado {
    @Volatile var fase = Fase.QUIETO; private set
    @Volatile var mensaje = ""; private set
    @Volatile var resultado: Uri? = null; private set
    @Volatile var gastado = 0.0

    private val lineas = ArrayDeque<String>()
    private val oyentes = CopyOnWriteArraySet<() -> Unit>()
    private val principal = Handler(Looper.getMainLooper())

    fun escuchar(f: () -> Unit) { oyentes.add(f) }
    fun dejar(f: () -> Unit) { oyentes.remove(f) }

    fun empezar() {
        synchronized(lineas) { lineas.clear() }
        gastado = 0.0
        resultado = null
        cambiar(Fase.EN_MARCHA, "Preparando los vídeos")
    }

    fun cambiar(nueva: Fase, texto: String, video: Uri? = null) {
        fase = nueva
        if (video != null) resultado = video
        anotar(texto)
    }

    fun anotar(texto: String) {
        mensaje = texto
        detalle(texto)
        principal.post { oyentes.forEach { it() } }
    }

    /** Solo al registro, sin cambiar el mensaje visible. */
    fun detalle(texto: String) {
        val hora = SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(Date())
        synchronized(lineas) {
            lineas.addLast("$hora  $texto")
            while (lineas.size > 3000) lineas.removeFirst()
        }
        if (BuildConfig.DEBUG) android.util.Log.i("Piloto", texto)
    }

    fun registro(): String = synchronized(lineas) { lineas.joinToString("\n") }
}

/** Fallo con un mensaje que la persona puede entender y resolver. */
class FalloVisible(mensaje: String) : Exception(mensaje)

/** Quien decide los pasos: la API desde el teléfono o Claude Code desde el PC. */
interface Conductor {
    /** Trabaja hasta terminar. Lanza [FalloVisible] si no se puede. */
    fun trabajar(): Hecho

    /** Corta cualquier espera de red en curso. */
    fun cortar()
}
