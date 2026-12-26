package app.piloto

import android.content.Context
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID

/**
 * Modo con PC: un servidor MCP al que se conecta el programa oficial Claude Code, donde la persona ha
 * iniciado sesión con su suscripción. Esta app nunca ve la cuenta ni llama a Claude.
 *
 * Solo escucha mientras hay una edición en marcha, solo en la red Wi-Fi y solo a quien trae la llave.
 */
class ServidorPc(private val s: PilotService, private val editor: Editor, private val ajustes: Ajustes) : Conductor {
    @Volatile private var servidor: ServerSocket? = null
    private lateinit var encargo: JSONArray
    private var abierto = false
    private val id = UUID.randomUUID().toString()
    private var recogido = false

    override fun cortar() { servidor?.close() }

    override fun trabajar(): Hecho {
        val ip = direccion() ?: throw FalloVisible("Conecta el teléfono a la misma red Wi-Fi que tu PC.")
        encargo = editor.preparar()
        ServerSocket().use { srv ->
            srv.reuseAddress = true
            srv.soTimeout = 1000
            try {
                srv.bind(if (BuildConfig.DEBUG) InetSocketAddress(PUERTO) else InetSocketAddress(ip, PUERTO))
            } catch (e: IOException) {
                throw FalloVisible("No pude abrir la conexión para el PC: ${e.message}")
            }
            servidor = srv
            Estado.anotar("Esperando a tu PC")
            var ultimo = System.currentTimeMillis()
            val inicio = ultimo
            var avisado = false
            while (true) {
                s.comprobar()
                if (System.currentTimeMillis() - ultimo > ESPERA_MS) throw FalloVisible("Claude no se ha comunicado desde el PC en ${ESPERA_MS / 60000} minutos.")
                if (!avisado && !recogido && !abierto && System.currentTimeMillis() - inicio > SIN_PC_MS) {
                    avisado = true
                    Estado.anotar("Tu PC no responde. Comprueba que está encendido, en la misma Wi-Fi y con la ventana Piloto abierta. Si has cambiado de red, vuelve a enviarle la conexión.")
                }
                val cliente = try {
                    srv.accept()
                } catch (e: SocketTimeoutException) {
                    continue
                } catch (e: IOException) {
                    s.comprobar() // Cerrado por Detener.
                    throw FalloVisible("Se cortó la conexión con el PC.")
                }
                val (autorizado, hecho) = cliente.use { atender(it) }
                if (hecho != null) return hecho
                if (autorizado) ultimo = System.currentTimeMillis()
            }
        }
    }

    private class Peticion(val metodo: String, val ruta: String, val cabeceras: Map<String, String>, val cuerpo: String)

    /** Atiende una petición. Devuelve si traía la llave y, si el trabajo acabó, el resultado. */
    private fun atender(c: Socket): Pair<Boolean, Hecho?> {
        c.soTimeout = 10_000
        try {
            val p = leer(BufferedInputStream(c.getInputStream())) ?: return false to null
            if (!llaveCorrecta(p.cabeceras["authorization"])) { responder(c, 401, null); return false to null }
            // Una página web no puede hablar con el teléfono aunque conociera la llave.
            if (p.cabeceras.containsKey("origin")) { responder(c, 403, null); return false to null }
            if (p.ruta == "/encargo") {
                if (!recogido) { recogido = true; Estado.anotar("Tu PC ha recibido el encargo") }
                responder(c, 200, JSONObject().put("id", id).put("modelo", ajustes.modo.alias).put("version", ajustes.modo.modelo).put("esfuerzo", ajustes.modo.esfuerzo))
                return false to null // Preguntar no cuenta como trabajar.
            }
            if (p.ruta == "/fin") {
                responder(c, 200, JSONObject())
                val aviso = try { JSONObject(p.cuerpo) } catch (e: JSONException) { return true to null }
                if (aviso.optString("id") != id) return true to null
                throw FalloVisible("Claude se paró en el PC antes de terminar. ${aviso.optString("texto").take(500)}".trim())
            }
            if (p.ruta != "/mcp") { responder(c, 404, null); return true to null }
            if (p.metodo != "POST") { responder(c, 405, null); return true to null }
            val m = try { JSONObject(p.cuerpo) } catch (e: JSONException) { responder(c, 400, null); return true to null }
            if (!m.has("id") || !m.has("method")) { responder(c, 202, null); return true to null }

            var hecho: Hecho? = null
            val r = JSONObject().put("jsonrpc", "2.0").put("id", m.get("id"))
            var fallo: FalloVisible? = null
            try {
                val datos = m.optJSONObject("params") ?: JSONObject()
                when (m.getString("method")) {
                    "initialize" -> r.put("result", presentarse(datos))
                    "ping" -> r.put("result", JSONObject())
                    "tools/list" -> r.put("result", JSONObject().put("tools", herramientas()))
                    "tools/call" -> {
                        val res = llamar(datos.optString("name"), datos.optJSONObject("arguments") ?: JSONObject())
                        hecho = res.hecho
                        r.put("result", JSONObject().put("content", aMcp(res.contenido)).put("isError", res.error))
                    }
                    else -> r.put("error", JSONObject().put("code", -32601).put("message", "Método desconocido"))
                }
            } catch (e: FalloVisible) {
                // Claude, en el PC, también tiene que enterarse de que el trabajo se acabó.
                fallo = e
                r.put("result", JSONObject().put("isError", true).put("content", JSONArray().put(JSONObject().put("type", "text").put("text", "El trabajo ha terminado sin éxito: ${e.message}"))))
            }
            try { responder(c, 200, r) } catch (e: IOException) { if (hecho == null && fallo == null) throw e }
            fallo?.let { throw it }
            return true to hecho
        } catch (e: IOException) {
            Estado.detalle("Conexión con el PC interrumpida: ${e.message}")
            return false to null
        }
    }

    private fun llamar(nombre: String, d: JSONObject): Resultado {
        if (nombre != ENCARGO) {
            if (!abierto) return Resultado(JSONArray().put(JSONObject().put("type", "text").put("text", "Llama primero a $ENCARGO.")), error = true)
            return editor.usar(nombre, d, mirar = true)
        }
        val c = JSONArray().put(JSONObject().put("type", "text").put("text", editor.sistema))
        for (i in 0 until encargo.length()) c.put(encargo.get(i))
        if (!abierto) {
            Estado.anotar("Claude está estudiando el encargo")
            val pantalla = editor.abrir()
            abierto = true
            for (i in 0 until pantalla.length()) c.put(pantalla.get(i))
        }
        return Resultado(c)
    }

    private fun presentarse(d: JSONObject): JSONObject {
        val pedida = d.optString("protocolVersion")
        return JSONObject()
            .put("protocolVersion", if (pedida in VERSIONES) pedida else VERSIONES.first())
            .put("capabilities", JSONObject().put("tools", JSONObject()))
            .put("serverInfo", JSONObject().put("name", "piloto").put("version", BuildConfig.VERSION_NAME))
            .put("instructions", "Maneja CapCut en el teléfono de la persona para editar sus vídeos. Empieza por $ENCARGO, que trae las normas y el material, y sigue hasta que terminar confirme el trabajo. Si el teléfono deja de responder, la persona lo ha detenido: no insistas y acaba.")
    }

    private fun herramientas(): JSONArray {
        val salida = JSONArray().put(
            JSONObject().put("name", ENCARGO)
                .put("description", "Llámala primero. Devuelve las normas de trabajo, el material, lo que pide la persona y la pantalla de CapCut. Vuelve a llamarla si la persona dice que hay un encargo nuevo.")
                .put("inputSchema", JSONObject().put("type", "object").put("properties", JSONObject())),
        )
        for (i in 0 until Editor.HERRAMIENTAS.length()) {
            val h = Editor.HERRAMIENTAS.getJSONObject(i)
            salida.put(JSONObject().put("name", h.get("name")).put("description", h.get("description")).put("inputSchema", h.get("input_schema")))
        }
        return salida
    }

    /** Las imágenes de MCP tienen otra forma que las de la API de mensajes. */
    private fun aMcp(contenido: JSONArray): JSONArray {
        val salida = JSONArray()
        for (i in 0 until contenido.length()) {
            val b = contenido.getJSONObject(i)
            val fuente = b.optJSONObject("source")
            salida.put(if (fuente == null) b else JSONObject().put("type", "image").put("data", fuente.get("data")).put("mimeType", fuente.get("media_type")))
        }
        return salida
    }

    private fun llaveCorrecta(cabecera: String?) = cabecera != null &&
        MessageDigest.isEqual(cabecera.toByteArray(), "Bearer ${ajustes.llavePc}".toByteArray())

    private fun leer(e: InputStream): Peticion? {
        val primera = linea(e)?.split(' ') ?: return null
        if (primera.size < 3) return null
        val cabeceras = HashMap<String, String>()
        while (true) {
            val l = linea(e) ?: return null
            if (l.isEmpty()) break
            if (cabeceras.size > 100) return null
            cabeceras[l.substringBefore(':').trim().lowercase(Locale.ROOT)] = l.substringAfter(':', "").trim()
        }
        val cuerpo = if (cabeceras["transfer-encoding"].equals("chunked", true)) porTrozos(e) else {
            val n = cabeceras["content-length"]?.toIntOrNull() ?: 0
            if (n !in 0..MAX_CUERPO) return null
            exactos(e, n)
        } ?: return null
        return Peticion(primera[0], primera[1].substringBefore('?'), cabeceras, String(cuerpo, Charsets.UTF_8))
    }

    private fun porTrozos(e: InputStream): ByteArray? {
        val todo = ByteArrayOutputStream()
        while (true) {
            val n = linea(e)?.substringBefore(';')?.trim()?.toIntOrNull(16) ?: return null
            if (n < 0 || todo.size() + n.toLong() > MAX_CUERPO) return null
            if (n == 0) { linea(e); return todo.toByteArray() }
            todo.write(exactos(e, n) ?: return null)
            linea(e)
        }
    }

    private fun exactos(e: InputStream, n: Int): ByteArray? = e.readNBytesCompat(n).takeIf { it.size == n }

    private fun InputStream.readNBytesCompat(n: Int): ByteArray {
        val b = ByteArray(n)
        var hay = 0
        while (hay < n) {
            val r = read(b, hay, n - hay)
            if (r < 0) return b.copyOf(hay)
            hay += r
        }
        return b
    }

    private fun linea(e: InputStream): String? {
        val b = ByteArrayOutputStream()
        while (true) {
            val c = e.read()
            if (c < 0) return null
            if (c == '\n'.code) return b.toString("ISO-8859-1").trimEnd('\r')
            if (b.size() > 8192) return null
            b.write(c)
        }
    }

    private fun responder(c: Socket, codigo: Int, json: JSONObject?) {
        val cuerpo = json?.toString()?.toByteArray() ?: ByteArray(0)
        val cabecera = "HTTP/1.1 $codigo ${if (codigo < 300) "OK" else "Error"}\r\n" +
            (if (json != null) "Content-Type: application/json\r\n" else "") +
            "Content-Length: ${cuerpo.size}\r\nConnection: close\r\n\r\n"
        c.getOutputStream().apply { write(cabecera.toByteArray()); write(cuerpo); flush() }
    }

    companion object {
        const val PUERTO = 8765
        private const val ENCARGO = "ver_encargo"
        private const val ESPERA_MS = 20 * 60_000L
        private const val SIN_PC_MS = 40_000L
        private const val MAX_CUERPO = 1 shl 20
        private val VERSIONES = listOf("2025-06-18", "2025-11-25", "2025-03-26")

        /** Dirección del teléfono en la Wi-Fi. */
        fun direccion(): String? = NetworkInterface.getNetworkInterfaces().asSequence()
            .filter { it.isUp && (it.name.startsWith("wlan") || (BuildConfig.DEBUG && it.name.startsWith("eth"))) }
            .flatMap { it.inetAddresses.asSequence() }
            .filterIsInstance<Inet4Address>().firstOrNull { it.isSiteLocalAddress }?.hostAddress

        /**
         * Lo que se pega una vez en PowerShell, o cuando cambia la dirección del teléfono. Guarda la conexión y el guion
         * que espera los encargos, hace que arranque con Windows y lo pone en marcha.
         */
        fun ordenConectar(c: Context, a: Ajustes, ip: String): String {
            return instalador(guion(c), conexion(ip, a.llavePc))
        }

        private fun guion(c: Context) = c.assets.open("pc/piloto.ps1").use { it.readBytes().toString(Charsets.UTF_8) }

        /** Cambia cuando cambia el guion. */
        fun huella(c: Context): String = MessageDigest.getInstance("SHA-256").digest(guion(c).toByteArray()).joinToString("") { "%02x".format(it) }

        internal fun conexion(ip: String, llave: String) =
            """{"mcpServers":{"piloto":{"type":"http","url":"http://$ip:$PUERTO/mcp","headers":{"Authorization":"Bearer $llave"}}}}"""

        internal fun instalador(guion: String, conexion: String) = listOf(
            "\$carpeta = Join-Path \$env:LOCALAPPDATA 'Piloto'",
            "New-Item -ItemType Directory -Force -Path \$carpeta | Out-Null",
            "Set-Content -Encoding ASCII -Path (Join-Path \$carpeta 'conexion.json') -Value '$conexion'",
            "Set-Content -Encoding UTF8 -Path (Join-Path \$carpeta 'piloto.ps1') -Value @'",
            guion.trim(),
            "'@",
            "\$inicio = Join-Path ([Environment]::GetFolderPath('Startup')) 'piloto.cmd'",
            "Set-Content -Encoding ASCII -Path \$inicio -Value '@start \"Piloto\" /min powershell -NoProfile -ExecutionPolicy Bypass -File \"%LOCALAPPDATA%\\Piloto\\piloto.ps1\"'",
            "Start-Process \$inicio",
            "",
        ).joinToString("\n")
    }
}
