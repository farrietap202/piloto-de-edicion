package app.piloto

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.concurrent.thread

/** Una versión publicada, tal como la describe `apk/version.json` en el repositorio. */
data class Version(val codigo: Int, val nombre: String, val archivo: String, val bytes: Long, val sha256: String, val novedades: String) {
    companion object {
        private val ARCHIVO = Regex("[A-Za-z0-9._-]+\\.apk")
        private val HUELLA = Regex("[0-9a-f]{64}")

        /** Lanza [IOException] si el texto no describe una versión válida. */
        fun leer(texto: String): Version = try {
            val j = JSONObject(texto)
            Version(j.getInt("codigo"), j.getString("nombre"), j.getString("archivo"), j.getLong("bytes"), j.getString("sha256").lowercase(), j.optString("novedades"))
        } catch (e: JSONException) {
            throw IOException("la ficha de la versión no se entiende")
        }.also {
            if (!ARCHIVO.matches(it.archivo) || !HUELLA.matches(it.sha256) || it.bytes !in 1..MAX_BYTES) throw IOException("la ficha de la versión no es válida")
        }

        private const val MAX_BYTES = 100_000_000L
    }
}

/** Busca versiones nuevas en el repositorio y las instala encima. Android exige que lleven la misma firma. */
object Actualizacion {
    private const val CARPETA = "/repos/farrietap202/piloto-de-edicion/contents/apk"
    private const val CADA = 3 * 3600_000L

    /** La versión nueva que se puede instalar, o null. */
    @Volatile var disponible: Version? = null; private set
    /** Porcentaje de la descarga en curso, o null si no hay ninguna. */
    @Volatile var progreso: Int? = null; private set
    @Volatile private var buscando = false
    @Volatile private var ultima = 0L

    /** El repositorio es privado y no hay llave, o la que hay no sirve. */
    class SinAcceso(mensaje: String) : IOException(mensaje)

    /** Al abrir la app: busca como mucho cada tres horas y no molesta si falla. */
    fun buscarSiToca(c: Context) {
        if (System.currentTimeMillis() - ultima > CADA) buscar(c) {}
    }

    /** [alAcabar] recibe null si pudo mirar o el fallo si no. Se llama desde otro hilo. */
    fun buscar(contexto: Context, alAcabar: (IOException?) -> Unit) {
        val c = contexto.applicationContext
        synchronized(this) {
            if (buscando || progreso != null) return
            buscando = true
        }
        thread(name = "buscar-version") {
            val fallo = try {
                val v = Version.leer(abrir(c, "version.json") { e -> e.readBytes().toString(Charsets.UTF_8) })
                disponible = v.takeIf { it.codigo > BuildConfig.VERSION_CODE }
                ultima = System.currentTimeMillis()
                null
            } catch (e: IOException) {
                e
            } finally {
                buscando = false
            }
            Estado.avisar()
            alAcabar(fallo)
        }
    }

    /** Descarga [v] y se la entrega a Android, que pide confirmación si hace falta. */
    fun instalar(contexto: Context, v: Version, alFallar: (String) -> Unit) {
        val c = contexto.applicationContext
        synchronized(this) {
            if (progreso != null) return
            progreso = 0
        }
        thread(name = "actualizar") {
            val apk = File(c.cacheDir, "nueva.apk")
            try {
                abrir(c, v.archivo) { e -> apk.outputStream().use { s -> copiar(e, s, v) } }
                entregar(c, apk)
            } catch (e: IOException) {
                alFallar("No pude actualizar: ${e.message}")
            } finally {
                apk.delete()
                progreso = null
                Estado.avisar()
            }
        }
        Estado.avisar()
    }

    private fun copiar(e: InputStream, s: java.io.OutputStream, v: Version) {
        val huella = MessageDigest.getInstance("SHA-256")
        val trozo = ByteArray(1 shl 16)
        var leidos = 0L
        while (true) {
            val n = e.read(trozo)
            if (n < 0) break
            leidos += n
            if (leidos > v.bytes) break
            huella.update(trozo, 0, n)
            s.write(trozo, 0, n)
            val ahora = (leidos * 100 / v.bytes).toInt().coerceAtMost(99)
            if (ahora != progreso) { progreso = ahora; Estado.avisar() }
        }
        if (leidos != v.bytes || huella.digest().joinToString("") { "%02x".format(it) } != v.sha256) throw IOException("el archivo llegó dañado")
    }

    private fun <T> abrir(c: Context, archivo: String, usar: (InputStream) -> T): T {
        val llave = Ajustes(c).llaveGithub
        val con = URL("${BuildConfig.GITHUB_API}$CARPETA/$archivo?ref=main").openConnection() as HttpURLConnection
        con.connectTimeout = 15_000
        con.readTimeout = 30_000
        con.useCaches = false
        con.setRequestProperty("Accept", "application/vnd.github.raw+json")
        con.setRequestProperty("User-Agent", "piloto-de-edicion")
        if (llave != null) con.setRequestProperty("Authorization", "Bearer $llave")
        try {
            when (val r = con.responseCode) {
                200 -> return con.inputStream.use(usar)
                401 -> throw SinAcceso("la llave de GitHub no vale o ha caducado")
                404 -> throw SinAcceso(if (llave == null) "el repositorio es privado" else "la llave de GitHub no da acceso al repositorio")
                403, 429 -> throw if (r == 429 || con.getHeaderField("x-ratelimit-remaining") == "0" || llave == null) IOException("GitHub pide esperar un rato")
                else SinAcceso("la llave de GitHub no da acceso al repositorio")
                else -> throw IOException("GitHub respondió $r")
            }
        } finally {
            con.disconnect()
        }
    }

    private fun entregar(c: Context, apk: File) {
        val instalador = c.packageManager.packageInstaller
        val p = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        p.setAppPackageName(c.packageName)
        p.setSize(apk.length())
        // Desde la segunda vez, Android puede actualizar sin volver a preguntar.
        if (Build.VERSION.SDK_INT >= 31) p.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        val id = instalador.createSession(p)
        try {
            instalador.openSession(id).use { s ->
                s.openWrite("piloto", 0, apk.length()).use { salida ->
                    apk.inputStream().use { it.copyTo(salida, 1 shl 16) }
                    s.fsync(salida)
                }
                // Android rellena el resultado en este aviso, por eso tiene que ser modificable.
                val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                val aviso = PendingIntent.getBroadcast(c, id, Intent(c, Resultado::class.java), PendingIntent.FLAG_UPDATE_CURRENT or mutable)
                s.commit(aviso.intentSender)
            }
        } catch (e: Exception) {
            instalador.abandonSession(id)
            throw if (e is IOException) e else IOException(e.message)
        }
    }

    /** Lo que responde Android al instalar. No es accesible para otras apps. */
    class Resultado : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (val estado = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    @Suppress("DEPRECATION") val confirmar = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                    c.startActivity(confirmar.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> Unit
                else -> {
                    val motivo = when (estado) {
                        PackageInstaller.STATUS_FAILURE_STORAGE -> "no hay espacio en el teléfono"
                        PackageInstaller.STATUS_FAILURE_CONFLICT -> "la versión instalada tiene otra firma"
                        PackageInstaller.STATUS_FAILURE_BLOCKED -> "el teléfono bloqueó la instalación"
                        else -> i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Android no dio el motivo"
                    }
                    android.widget.Toast.makeText(c, "No pude actualizar: $motivo", android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}
