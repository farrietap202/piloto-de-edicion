package app.piloto

import android.net.Uri
import android.os.Handler
import android.os.Looper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArraySet

/** Lo que la persona pide. */
sealed interface Pedido {
    /** Montar un proyecto nuevo y dejarlo sin exportar. */
    data class Nuevo(val videos: List<Uri>, val instrucciones: String, val subtitulos: Subtitulos) : Pedido

    /** Tocar algo del proyecto que ya está en CapCut. */
    data class Cambio(val texto: String) : Pedido

    /** Guardar en la galería el proyecto tal como está. */
    data object Exportar : Pedido
}

enum class Subtitulos(val etiqueta: String, val detalle: String, val orden: String) {
    AUTO("Automáticos", "Si alguien habla", "Subtítulos: ponlos si alguien habla."),
    SI("Con", "Siempre", "Subtítulos: la persona los quiere. Ponlos en todo lo que se diga."),
    NO("Sin", "Nunca", "Subtítulos: la persona no los quiere. No los pongas."),
}

/** LISTO: el proyecto espera en CapCut a que la persona lo revise. HECHO: el vídeo está exportado. */
enum class Fase { QUIETO, EN_MARCHA, LISTO, HECHO, FALLO, DETENIDO }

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
        cambiar(Fase.EN_MARCHA, "Preparando")
    }

    fun cambiar(nueva: Fase, texto: String, video: Uri? = null) {
        fase = nueva
        if (video != null) resultado = video
        anotar(texto)
    }

    fun anotar(texto: String) {
        mensaje = texto
        detalle(texto)
        avisar()
    }

    /** Pide a las pantallas que se vuelvan a pintar. */
    fun avisar() { principal.post { oyentes.forEach { it() } } }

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
