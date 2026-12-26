package app.piloto

import android.content.Context
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.DigestInputStream
import java.security.MessageDigest
import kotlin.concurrent.thread

/** El modelo que entiende la voz. Pesa demasiado para ir dentro del APK y se descarga una vez. */
object Voz {
    const val MEGAS = 102
    private const val NOMBRE = "sherpa-onnx-nemo-fast-conformer-ctc-be-de-en-es-fr-hr-it-pl-ru-uk-20k-int8"
    private const val ORIGEN = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/$NOMBRE.tar.bz2"
    private val ARCHIVOS = mapOf(
        "model.int8.onnx" to "e3ea888bcc90cafdeeedeea26f6e8ca2186d8af7939236e0eb246206f5098c00",
        "tokens.txt" to "bc7068b51c00a995dd9562385768b45a9f8ca41fffa5cb11137bdbcc04e7f6f0",
    )

    /** Porcentaje de la descarga en curso, o null si no hay ninguna. */
    @Volatile var progreso: Int? = null; private set

    private fun carpeta(c: Context) = File(c.filesDir, "voz")
    fun modelo(c: Context) = File(carpeta(c), "model.int8.onnx")
    fun simbolos(c: Context) = File(carpeta(c), "tokens.txt")
    fun lista(c: Context) = modelo(c).exists() && simbolos(c).exists()

    /** [alAcabar] recibe null si fue bien o el motivo del fallo. Se llama desde otro hilo. */
    fun descargar(contexto: Context, alAcabar: (String?) -> Unit) {
        val c = contexto.applicationContext
        synchronized(this) {
            if (progreso != null || lista(c)) return
            progreso = 0
        }
        thread(name = "voz") {
            val temporal = File(c.filesDir, "voz.tmp")
            val fallo = try {
                temporal.deleteRecursively()
                temporal.mkdirs()
                bajar(temporal)
                carpeta(c).deleteRecursively()
                if (temporal.renameTo(carpeta(c))) null else "No pude guardar el modelo."
            } catch (e: IOException) {
                "No pude descargar el modelo de voz: ${e.message}"
            } finally {
                temporal.deleteRecursively()
                progreso = null
            }
            Estado.avisar()
            alAcabar(fallo)
        }
        Estado.avisar()
    }

    private fun bajar(destino: File) {
        val con = URL(ORIGEN).openConnection() as HttpURLConnection
        con.connectTimeout = 20_000
        con.readTimeout = 30_000
        try {
            if (con.responseCode != 200) throw IOException("el servidor respondió ${con.responseCode}")
            val total = con.contentLengthLong.takeIf { it > 0 } ?: (MEGAS * 1_000_000L)
            extraer(Contador(con.inputStream, total), destino)
        } finally {
            con.disconnect()
        }
    }

    /** Saca del paquete solo lo que hace falta y comprueba que es exactamente lo esperado. */
    internal fun extraer(entrada: InputStream, destino: File) {
        val faltan = ARCHIVOS.keys.toMutableSet()
        TarArchiveInputStream(BZip2CompressorInputStream(BufferedInputStream(entrada, 1 shl 16))).use { tar ->
            while (faltan.isNotEmpty()) {
                val e = tar.nextEntry ?: break
                val nombre = e.name.substringAfterLast('/')
                if (!e.isFile || nombre !in faltan) continue
                val huella = MessageDigest.getInstance("SHA-256")
                File(destino, nombre).outputStream().use { DigestInputStream(tar, huella).copyTo(it, 1 shl 16) }
                if (huella.digest().joinToString("") { "%02x".format(it) } != ARCHIVOS[nombre]) throw IOException("el archivo llegó dañado")
                faltan.remove(nombre)
            }
        }
        if (faltan.isNotEmpty()) throw IOException("faltan archivos")
    }

    private class Contador(e: InputStream, private val total: Long) : FilterInputStream(e) {
        private var leidos = 0L
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { n ->
            if (n <= 0) return@also
            leidos += n
            val ahora = (leidos * 100 / total).toInt().coerceAtMost(99)
            if (ahora != progreso) { progreso = ahora; Estado.avisar() }
        }
    }
}
