package app.piloto

import android.content.Context
import android.net.Uri
import com.k2fsa.sherpa.onnx.AudioTagging
import com.k2fsa.sherpa.onnx.AudioTaggingConfig
import com.k2fsa.sherpa.onnx.AudioTaggingModelConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineNemoEncDecCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

class Palabra(val desde: Double, val texto: String)
class Frase(val desde: Double, val hasta: Double, val palabras: List<Palabra>) {
    val texto get() = palabras.joinToString(" ") { it.texto }
}
class Sonido(val nombre: String, val tramos: List<Pair<Double, Double>>)

/** Lo que se oye en un vídeo, en segundos desde su inicio. [frases] es null si falta el modelo de voz. */
class Escucha(
    val segundos: Double,
    private val frases: List<Frase>?,
    private val hayVoz: List<Pair<Double, Double>>,
    private val sonidos: List<Sonido>,
    private val ritmos: List<Ritmo>,
    private val volumen: Volumen,
) {
    /** Resumen de todo el vídeo para Claude. */
    fun resumen(): String = buildString {
        if (volumen.niveles.isEmpty()) return "Audio: vacío."
        when {
            hayVoz.isEmpty() -> append("Voz: nadie habla.")
            frases == null -> append("Voz (s), sin transcripción: ").append(tramos(hayVoz))
            else -> {
                append("Voz, transcrita en el teléfono; puede tener errores, sobre todo en nombres y en la primera palabra:")
                var letras = 0
                for (f in frases) {
                    if (letras > MAX_LETRAS) { append("\n(Sigue. Usa oir_video para el resto.)"); break }
                    append("\n[").append(seg(f.desde)).append('-').append(seg(f.hasta)).append("] ").append(f.texto)
                    letras += f.texto.length
                }
            }
        }
        val silencios = Silencios.buscar(volumen.niveles, Volumen.VENTANA, 0.6)
        append("\nSilencios (s): ").append(if (silencios.isEmpty()) "ninguno largo" else tramos(silencios))
        if (sonidos.isNotEmpty()) append("\nSonidos (s): ").append(sonidos.joinToString("; ") { "${it.nombre} ${tramos(it.tramos)}" })
        for (r in ritmos) {
            append("\nMúsica con pulso claro: ").append(r.ppm).append(" ppm, golpes de ")
                .append(seg(r.golpes.first())).append(" a ").append(seg(r.golpes.last())).append(". Usa oir_video para ver cada golpe.")
        }
        val picos = volumen.picos(5)
        if (picos.isNotEmpty()) append("\nMomentos más fuertes (s): ").append(picos.sorted().joinToString(", ") { seg(it) })
        val conVoz = volumen.medio(hayVoz)
        val sinVoz = volumen.medio(huecos())
        if (conVoz != null && sinVoz != null) append(String.format(Locale.ROOT, "\nVolumen medio: %.0f dB cuando hablan, %.0f dB cuando no.", conVoz, sinVoz))
    }

    /** Palabra por palabra y golpe por golpe, para cortar con precisión. */
    fun detalle(desde: Double, hasta: Double): String = buildString {
        val palabras = frases.orEmpty().flatMap { it.palabras }.filter { it.desde in desde..hasta }
        append("Palabras (segundo en que empieza cada una): ")
        append(if (palabras.isEmpty()) "ninguna" else palabras.take(600).joinToString(" ") { "${seg2(it.desde)}|${it.texto}" })
        val golpes = ritmos.flatMap { it.golpes }.filter { it in desde..hasta }
        if (golpes.isNotEmpty()) append("\nGolpes de la música (s): ").append(golpes.take(400).joinToString(" ") { seg2(it) })
        val v = volumen.niveles
        val a = desde.toInt()
        append("\nVolumen por segundo desde ").append(a).append(" (dB): ")
        append((a until min(hasta.toInt() + 1, a + 300)).mapNotNull { s -> volumen.medio(listOf(s.toDouble() to s + 1.0)) }
            .joinToString(" ") { String.format(Locale.ROOT, "%.0f", it) })
        if (v.isEmpty()) append("sin datos")
    }

    private fun huecos(): List<Pair<Double, Double>> {
        var t = 0.0
        val salida = ArrayList<Pair<Double, Double>>()
        for ((a, b) in hayVoz) { if (a - t > 0.5) salida.add(t to a); t = b }
        if (segundos - t > 0.5) salida.add(t to segundos)
        return salida
    }

    private fun tramos(l: List<Pair<Double, Double>>) =
        l.take(60).joinToString(", ") { "${seg(it.first)}-${seg(it.second)}" } + if (l.size > 60) "…" else ""
    private fun seg(t: Double) = String.format(Locale.ROOT, "%.1f", t)
    private fun seg2(t: Double) = String.format(Locale.ROOT, "%.2f", t)

    private companion object { const val MAX_LETRAS = 12_000 }
}

/** Escucha vídeos sin que el sonido salga del teléfono. Hay que cerrarlo: los modelos ocupan mucha memoria. */
class Oido(private val c: Context, private val medios: Medios) : AutoCloseable {
    private val hilos = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)
    private val etiquetas = AudioTagging(c.assets, AudioTaggingConfig(
        model = AudioTaggingModelConfig(ced = "oido/sonidos.onnx", numThreads = hilos), labels = "oido/sonidos.csv", topK = 6,
    ))
    private val transcriptor = if (!Voz.lista(c)) null else OfflineRecognizer(null, OfflineRecognizerConfig(
        modelConfig = OfflineModelConfig(
            nemo = OfflineNemoEncDecCtcModelConfig(model = Voz.modelo(c).path), tokens = Voz.simbolos(c).path, numThreads = hilos,
        ),
    ))

    /** Null si el vídeo no tiene audio que se pueda leer. */
    fun escuchar(uri: Uri): Escucha? {
        val volumen = Volumen()
        val ataques = Ataques()
        val frases = ArrayList<Frase>()
        val hayVoz = ArrayList<Pair<Double, Double>>()
        val porTramo = ArrayList<Map<String, Float>>()
        val memoria = Memoria(MEMORIA * FRECUENCIA)
        val tramo = Memoria(TRAMO * FRECUENCIA)
        var enTramo = 0
        val vad = Vad(c.assets, VadModelConfig(
            sileroVadModelConfig = SileroVadModelConfig(model = "oido/voz.onnx", minSilenceDuration = 0.3f, maxSpeechDuration = 20f),
            sampleRate = FRECUENCIA,
        ))
        try {
            fun recoger() {
                while (!vad.empty()) {
                    val s = vad.front()
                    vad.pop()
                    medios.comprobar()
                    val inicio = s.start.toLong()
                    val fin = inicio + s.samples.size
                    hayVoz.add(inicio.toDouble() / FRECUENCIA to fin.toDouble() / FRECUENCIA)
                    val (desde, audio) = memoria.leer(inicio - MARGEN, fin + MARGEN)
                    transcribir(audio, desde.toDouble() / FRECUENCIA, fin.toDouble() / FRECUENCIA)?.let { frases.add(it) }
                }
            }
            val hay = medios.audio(uri) { x ->
                volumen.meter(x)
                ataques.meter(x)
                memoria.meter(x)
                vad.acceptWaveform(x)
                recoger()
                var i = 0
                while (i < x.size) {
                    val n = min(x.size - i, TRAMO * FRECUENCIA - enTramo)
                    tramo.meter(x.copyOfRange(i, i + n))
                    i += n
                    enTramo += n
                    if (enTramo == TRAMO * FRECUENCIA) { porTramo.add(etiquetar(tramo.ultimos(enTramo))); enTramo = 0 }
                }
            }
            if (!hay) return null
            vad.flush()
            recoger()
            if (enTramo > FRECUENCIA) porTramo.add(etiquetar(tramo.ultimos(enTramo)))
        } finally {
            vad.release()
        }
        val segundos = volumen.niveles.size * Volumen.VENTANA
        val sonidos = agrupar(porTramo, segundos)
        val musica = sonidos.firstOrNull { it.nombre == MUSICA }?.tramos.orEmpty()
        return Escucha(segundos, if (transcriptor == null) null else frases, hayVoz, sonidos,
            musica.mapNotNull { ataques.ritmo(it.first, it.second) }, volumen)
    }

    private fun transcribir(audio: FloatArray, desde: Double, fin: Double): Frase? {
        val t = transcriptor ?: return null
        val flujo = t.createStream()
        try {
            flujo.acceptWaveform(audio, FRECUENCIA)
            t.decode(flujo)
            val r = t.getResult(flujo)
            val palabras = juntar(r.tokens, r.timestamps, desde)
            return if (palabras.isEmpty()) null else Frase(palabras.first().desde, max(fin, palabras.last().desde), palabras)
        } finally {
            flujo.release()
        }
    }

    private fun etiquetar(audio: FloatArray): Map<String, Float> {
        val flujo = etiquetas.createStream()
        try {
            flujo.acceptWaveform(audio, FRECUENCIA)
            return etiquetas.compute(flujo, 6).associate { it.name to it.prob }
        } finally {
            flujo.release()
        }
    }

    override fun close() {
        etiquetas.release()
        transcriptor?.release()
    }

    /** Las últimas muestras, localizables por su posición desde el inicio. */
    internal class Memoria(private val capacidad: Int) {
        private val datos = FloatArray(capacidad)
        private var total = 0L

        fun meter(x: FloatArray) { for (v in x) datos[(total++ % capacidad).toInt()] = v }

        /** Devuelve la posición real del primer dato y las muestras. */
        fun leer(desde: Long, hasta: Long): Pair<Long, FloatArray> {
            val a = desde.coerceIn(max(0L, total - capacidad), total)
            val b = hasta.coerceIn(a, total)
            return a to FloatArray((b - a).toInt()) { datos[((a + it) % capacidad).toInt()] }
        }

        fun ultimos(n: Int) = leer(total - n, total).second
    }

    companion object {
        private const val MUSICA = "Music"
        private const val TRAMO = 5
        private const val MEMORIA = 60
        private const val MARGEN = FRECUENCIA / 5L
        private const val SEGURO = 0.3f
        private val YA_CONTADO = setOf("Speech", "Silence", "Speech synthesizer", "Male speech, man speaking", "Female speech, woman speaking", "Narration, monologue", "Conversation", "Inside, small room", "Inside, large room or hall")

        /** Une las sílabas del modelo en palabras. Una sílaba que empieza por espacio abre palabra. */
        internal fun juntar(silabas: Array<String>, tiempos: FloatArray, desde: Double): List<Palabra> {
            val salida = ArrayList<Palabra>()
            var texto = StringBuilder()
            var inicio = 0.0
            fun cerrar() { if (texto.isNotBlank()) salida.add(Palabra(inicio, texto.toString().trim())); texto = StringBuilder() }
            for ((i, s) in silabas.withIndex()) {
                if (s.startsWith(" ") || s.startsWith("▁") || i == 0) { cerrar(); inicio = desde + (tiempos.getOrNull(i) ?: 0f) }
                texto.append(s.removePrefix("▁"))
            }
            cerrar()
            return salida
        }

        /** Junta los tramos seguidos en los que suena lo mismo. */
        internal fun agrupar(porTramo: List<Map<String, Float>>, segundos: Double): List<Sonido> {
            val nombres = porTramo.flatMap { t -> t.filter { it.value >= SEGURO }.keys }.distinct() - YA_CONTADO
            return nombres.map { n ->
                val tramos = ArrayList<Pair<Double, Double>>()
                for ((i, t) in porTramo.withIndex()) {
                    if ((t[n] ?: 0f) < SEGURO) continue
                    val a = (i * TRAMO).toDouble()
                    val b = min(a + TRAMO, segundos)
                    if (tramos.isNotEmpty() && tramos.last().second == a) tramos[tramos.lastIndex] = tramos.last().first to b else tramos.add(a to b)
                }
                Sonido(n, tramos)
            }.sortedByDescending { s -> s.tramos.sumOf { it.second - it.first } }.take(12)
        }
    }
}
