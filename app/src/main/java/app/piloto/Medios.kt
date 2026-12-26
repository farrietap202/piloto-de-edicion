package app.piloto

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

/** Un vídeo ya copiado a la galería, con lo que sabemos de él. */
class Clip(val uri: Uri, val nombre: String, val segundos: Double, val ancho: Int, val alto: Int) {
    val vertical get() = alto > ancho
}

/** [seguir] se llama a menudo y lanza una excepción si la persona ha detenido el trabajo. */
class Medios(private val context: Context, private val seguir: () -> Unit = {}) {
    private val resolver get() = context.contentResolver

    /**
     * Copia los vídeos a un álbum propio. CapCut enseña primero lo más nuevo, así que se copian
     * en orden inverso: el primer vídeo de la persona queda el primero de la lista.
     */
    fun copiarAGaleria(videos: List<Uri>): List<Clip> {
        val marca = System.currentTimeMillis() / 1000
        return videos.withIndex().reversed().map { (i, origen) ->
            seguir()
            val nombre = "piloto_${marca}_${i + 1}.mp4"
            val datos = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, nombre)
                put(MediaStore.Video.Media.MIME_TYPE, resolver.getType(origen)?.takeIf { it.startsWith("video/") } ?: "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/$ALBUM")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val destino = resolver.insert(COLECCION, datos) ?: throw FalloVisible("No pude crear la copia del vídeo ${i + 1} en la galería.")
            try {
                val entrada = resolver.openInputStream(origen) ?: throw FalloVisible("No pude abrir el vídeo ${i + 1}.")
                entrada.use { e -> resolver.openOutputStream(destino)!!.use { s -> e.copyTo(s, 1 shl 16) } }
                resolver.update(destino, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) {
                resolver.delete(destino, null, null)
                throw if (e is FalloVisible) e else FalloVisible("No pude copiar el vídeo ${i + 1}: ${e.message}")
            }
            describir(destino, nombre)
        }.reversed()
    }

    private fun describir(uri: Uri, nombre: String): Clip = conMetadatos(uri) { r ->
        fun n(clave: Int) = r.extractMetadata(clave)?.toIntOrNull() ?: 0
        val girado = n(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % 180 != 0
        val w = n(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
        val h = n(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
        val ms = n(MediaMetadataRetriever.METADATA_KEY_DURATION)
        if (ms <= 0) throw FalloVisible("El archivo $nombre no parece un vídeo válido.")
        Clip(uri, nombre, ms / 1000.0, if (girado) h else w, if (girado) w else h)
    }

    /** Lee un vídeo recién exportado. Null si CapCut todavía lo está escribiendo. */
    fun leer(uri: Uri): Clip? = try { describir(uri, "exportado") } catch (e: FalloVisible) { null } catch (e: RuntimeException) { null }

    private fun <T> conMetadatos(uri: Uri, f: (MediaMetadataRetriever) -> T): T {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(context, uri)
            return f(r)
        } finally {
            r.release()
        }
    }

    /** Lámina de fotogramas con el segundo escrito en cada uno. */
    fun lamina(clip: Clip, desde: Double, hasta: Double, cuantos: Int = 12): Bitmap = conMetadatos(clip.uri) { r ->
        val columnas = if (clip.vertical) 6 else 4
        val filas = (cuantos + columnas - 1) / columnas
        val w = LAMINA / columnas
        val h = max(1, w * max(1, clip.alto) / max(1, clip.ancho))
        val salida = Bitmap.createBitmap(w * columnas, h * filas, Bitmap.Config.ARGB_8888)
        val lienzo = Canvas(salida)
        val texto = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 20f }
        // En tramos largos basta el fotograma clave más cercano, que es mucho más rápido de sacar.
        val modo = if ((hasta - desde) / cuantos >= 2) MediaMetadataRetriever.OPTION_CLOSEST_SYNC else MediaMetadataRetriever.OPTION_CLOSEST
        val fondo = Paint().apply { color = 0xCC000000.toInt() }
        for (i in 0 until cuantos) {
            seguir()
            val t = desde + (hasta - desde) * (i + 0.5) / cuantos
            val x = (i % columnas) * w
            val y = (i / columnas) * h
            r.getScaledFrameAtTime((t * 1e6).toLong(), modo, w, h)?.let {
                lienzo.drawBitmap(it, x + (w - it.width) / 2f, y + (h - it.height) / 2f, null)
                it.recycle()
            }
            val etiqueta = String.format(Locale.ROOT, "%.1fs", t)
            lienzo.drawRect(x.toFloat(), y.toFloat(), x + texto.measureText(etiqueta) + 10, y + 26f, fondo)
            lienzo.drawText(etiqueta, x + 5f, y + 20f, texto)
        }
        salida
    }

    /**
     * Tramos en silencio de al menos [MIN_SILENCIO] segundos. El umbral es relativo a la parte más
     * alta del audio. Devuelve null si el vídeo no tiene audio que se pueda leer.
     */
    fun silencios(clip: Clip): List<Pair<Double, Double>>? {
        val niveles = try { nivelesDeAudio(clip.uri) } catch (e: java.io.IOException) { null } catch (e: IllegalStateException) { null }
        if (niveles.isNullOrEmpty()) return null
        return Silencios.buscar(niveles, VENTANA, MIN_SILENCIO)
    }

    /** Volumen en dB de cada ventana de [VENTANA] segundos. */
    private fun nivelesDeAudio(uri: Uri): List<Double>? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            val pista = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null
            val formato = extractor.getTrackFormat(pista)
            extractor.selectTrack(pista)
            codec = MediaCodec.createDecoderByType(formato.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(formato, null, null, 0)
            codec.start()

            val niveles = ArrayList<Double>()
            var porVentana = muestrasPorVentana(formato)
            var suma = 0.0
            var cuenta = 0
            var finEntrada = false
            val info = MediaCodec.BufferInfo()
            var vueltas = 0
            while (true) {
                if (vueltas++ % 200 == 0) seguir()
                if (!finEntrada) {
                    val i = codec.dequeueInputBuffer(5_000)
                    if (i >= 0) {
                        val n = extractor.readSampleData(codec.getInputBuffer(i)!!, 0)
                        if (n < 0) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            finEntrada = true
                        } else {
                            codec.queueInputBuffer(i, 0, n, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 5_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = codec.outputFormat
                    if (f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                        f.getInteger(MediaFormat.KEY_PCM_ENCODING) != AudioFormat.ENCODING_PCM_16BIT
                    ) return null
                    porVentana = muestrasPorVentana(f)
                } else if (o >= 0) {
                    val pcm = codec.getOutputBuffer(o)!!.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                    while (pcm.hasRemaining()) {
                        val v = pcm.get() / 32768.0
                        suma += v * v
                        if (++cuenta == porVentana) {
                            niveles.add(20 * log10(sqrt(suma / cuenta) + 1e-6))
                            suma = 0.0
                            cuenta = 0
                        }
                    }
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return niveles
                }
            }
        } finally {
            codec?.release()
            extractor.release()
        }
    }

    private fun muestrasPorVentana(f: MediaFormat) =
        (f.getInteger(MediaFormat.KEY_SAMPLE_RATE) * f.getInteger(MediaFormat.KEY_CHANNEL_COUNT) * VENTANA).toInt()

    /** El vídeo más nuevo de la galería creado desde [desde] (segundos Unix) que no sea una copia nuestra. */
    fun exportadoDesde(desde: Long, paqueteCapCut: String): Uri? {
        val columnas = arrayOf(
            MediaStore.Video.Media._ID, MediaStore.Video.Media.RELATIVE_PATH, MediaStore.MediaColumns.OWNER_PACKAGE_NAME,
        )
        resolver.query(
            COLECCION, columnas, "${MediaStore.Video.Media.DATE_ADDED} >= ?", arrayOf(desde.toString()),
            "${MediaStore.Video.Media.DATE_ADDED} DESC",
        )?.use { c ->
            while (c.moveToNext()) {
                val ruta = c.getString(1).orEmpty()
                val dueno = c.getString(2)
                if (ruta.contains(ALBUM) || (dueno != null && dueno != paqueteCapCut)) continue
                return ContentUris.withAppendedId(COLECCION, c.getLong(0))
            }
        }
        return null
    }

    /** Borra las copias que esta app dejó en la galería. Nunca toca vídeos de otras apps. */
    fun borrarCopias(): Int = resolver.delete(
        COLECCION,
        "${MediaStore.Video.Media.RELATIVE_PATH} = ? AND ${MediaStore.MediaColumns.OWNER_PACKAGE_NAME} = ?",
        arrayOf("${Environment.DIRECTORY_MOVIES}/$ALBUM/", context.packageName),
    )

    companion object {
        const val ALBUM = "Piloto"
        private const val LAMINA = 1176
        private const val VENTANA = 0.1
        private const val MIN_SILENCIO = 0.6
        private val COLECCION: Uri = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    }
}

object Silencios {
    fun buscar(niveles: List<Double>, ventana: Double, minimo: Double): List<Pair<Double, Double>> {
        val alto = niveles.sorted()[(niveles.size * 0.95).toInt().coerceAtMost(niveles.size - 1)]
        if (alto < -55) return listOf(0.0 to niveles.size * ventana) // Todo está en silencio.
        val umbral = max(alto - 26, -55.0)
        val salida = ArrayList<Pair<Double, Double>>()
        var inicio = -1
        for (i in 0..niveles.size) {
            val callado = i < niveles.size && niveles[i] < umbral
            if (callado && inicio < 0) inicio = i
            if (!callado && inicio >= 0) {
                if ((i - inicio) * ventana >= minimo - 1e-9) salida.add(inicio * ventana to i * ventana)
                inicio = -1
            }
        }
        return salida
    }
}
