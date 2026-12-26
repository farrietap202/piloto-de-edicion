package app.piloto

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var ajustes: Ajustes
    private val videos = ArrayList<Uri>()
    private lateinit var requisitos: LinearLayout
    private lateinit var lista: TextView
    private lateinit var encargo: EditText
    private lateinit var cambio: EditText
    private lateinit var actualizar: LinearLayout
    private lateinit var novedades: TextView
    private lateinit var botonActualizar: Button
    private lateinit var seccionProyecto: LinearLayout
    private lateinit var tituloProyecto: TextView
    private lateinit var resumenProyecto: TextView
    private lateinit var alternarSubtitulos: Button
    private lateinit var subtitulos: LinearLayout
    private lateinit var planes: LinearLayout
    private lateinit var opciones: TextView
    private lateinit var modos: LinearLayout
    private lateinit var conexiones: LinearLayout
    private lateinit var ordenes: LinearLayout
    private lateinit var editar: Button
    private lateinit var estado: TextView
    private lateinit var ver: Button
    private lateinit var registro: Button
    private val refrescar: () -> Unit = { pintar() }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        ajustes = Ajustes(this)
        b?.getParcelableArrayList<Uri>("videos")?.let { videos.addAll(it) }
        setContentView(crearPantalla())
        if (b == null) recibir(intent)
    }

    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        recibir(i)
    }

    override fun onSaveInstanceState(b: Bundle) {
        super.onSaveInstanceState(b)
        b.putParcelableArrayList("videos", videos)
    }

    override fun onResume() {
        super.onResume()
        Estado.escuchar(refrescar)
        PilotService.instancia?.quitarAviso()
        Actualizacion.buscarSiToca(this)
        pintar()
    }

    override fun onPause() {
        super.onPause()
        Estado.dejar(refrescar)
        ajustes.instrucciones = encargo.text.toString()
    }

    /** Vídeos compartidos desde la galería. */
    @Suppress("DEPRECATION")
    private fun recibir(i: Intent) {
        val nuevos = when (i.action) {
            Intent.ACTION_SEND -> listOfNotNull(i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
            Intent.ACTION_SEND_MULTIPLE -> i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
            else -> return
        }
        usar(nuevos)
    }

    private fun usar(nuevos: List<Uri>) {
        if (nuevos.isEmpty()) return
        videos.clear()
        videos.addAll(nuevos.take(MAX_VIDEOS).map(::original))
        if (nuevos.size > MAX_VIDEOS) avisar("Uso solo los primeros $MAX_VIDEOS vídeos.")
        pintar()
    }

    @Deprecated("API clásica, suficiente aquí")
    override fun onActivityResult(codigo: Int, resultado: Int, datos: Intent?) {
        if (codigo != ELEGIR || resultado != RESULT_OK || datos == null) return
        val varios = datos.clipData
        usar(if (varios != null) (0 until varios.itemCount).map { varios.getItemAt(it).uri } else listOfNotNull(datos.data))
    }

    override fun onRequestPermissionsResult(c: Int, p: Array<out String>, r: IntArray) {
        if (c == PERMISO && r.firstOrNull() == PackageManager.PERMISSION_DENIED && !shouldShowRequestPermissionRationale(permiso())) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }
        pintar()
    }

    // --- Pantalla ---

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun crearPantalla(): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(28), dp(20), dp(40))
        }
        fun poner(v: View, arriba: Int = 12) = col.addView(v, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(arriba) })

        poner(texto("Piloto de edición", 26f, CLARO).apply { typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }, 0)
        poner(texto("Elige los vídeos, di qué quieres y CapCut se maneja solo.", 15f, GRIS), 4)

        estado = texto("", 15f, CLARO).apply {
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = fondo(PANEL, 12)
        }
        poner(estado, 16)
        ver = boton("Ver el vídeo", false) { abrirResultado() }
        poner(ver, 8)
        registro = boton("Compartir registro", false) { compartirRegistro() }
        poner(registro, 8)

        actualizar = crearSeccionActualizar()
        poner(actualizar, 20)

        seccionProyecto = crearSeccionProyecto()
        poner(seccionProyecto, 20)

        requisitos = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        poner(requisitos, 20)

        poner(titulo("Vídeo nuevo"), 24)
        lista = texto("", 14f, GRIS)
        poner(lista, 4)
        poner(boton("Elegir de la galería", false) { elegir() }, 8)
        poner(boton("Abrir Fotos u otra app", false) { elegirEnOtraApp() }, 8)

        poner(titulo("Qué quieres (opcional)"), 24)
        poner(texto("Si lo dejas vacío, Claude estudia tus vídeos y decide el montaje.", 14f, GRIS), 4)
        encargo = campo("Ej.: vertical de 30 s, corta los silencios, títulos grandes y música animada. También puedes pegar un enlace a una plantilla de CapCut.", 4, PANEL)
        encargo.setText(ajustes.instrucciones)
        poner(encargo, 8)

        poner(titulo("Subtítulos"), 24)
        subtitulos = LinearLayout(this)
        poner(subtitulos, 8)

        poner(titulo("Tu plan de CapCut"), 24)
        planes = LinearLayout(this)
        poner(planes, 8)

        poner(titulo("Modo de consumo"), 24)
        modos = LinearLayout(this)
        poner(modos, 8)

        poner(titulo("Con qué se paga"), 24)
        conexiones = LinearLayout(this)
        poner(conexiones, 8)
        ordenes = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        poner(ordenes, 4)

        opciones = texto("", 14f, GRIS).apply {
            minHeight = dp(48)
            gravity = Gravity.CENTER_VERTICAL
            setOnClickListener { menuOpciones() }
        }
        poner(opciones, 8)

        editar = boton("Editar con CapCut", true) {
            if (Estado.fase == Fase.EN_MARCHA) PilotService.instancia?.detener()
            else if (videos.isEmpty()) avisar("Elige al menos un vídeo.")
            else empezar(Pedido.Nuevo(videos.toList(), encargo.text.toString().trim(), ajustes.subtitulos))
        }
        poner(editar, 12)

        poner(texto("Versión ${BuildConfig.VERSION_NAME} · Buscar actualizaciones", 14f, GRIS).apply {
            minHeight = dp(48)
            gravity = Gravity.CENTER
            setOnClickListener { buscarVersion() }
        }, 16)

        return ScrollView(this).apply { isFillViewport = true; addView(col) }
    }

    private fun crearSeccionActualizar() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(14), dp(14), dp(14))
        background = fondo(PANEL, 14)
        novedades = texto("", 15f, CLARO)
        addView(novedades)
        botonActualizar = boton("", true) { actualizarApp() }
        addView(botonActualizar, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
    }

    /** El proyecto que espera en CapCut: verlo, pedir cambios o exportarlo. */
    private fun crearSeccionProyecto() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(14), dp(14), dp(14))
        background = fondo(PANEL, 14)
        fun poner(v: View, arriba: Int) = addView(v, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(arriba) })
        tituloProyecto = titulo("")
        poner(tituloProyecto, 0)
        resumenProyecto = texto("", 14f, GRIS)
        poner(resumenProyecto, 4)
        poner(boton("Ver en CapCut", false, OSCURO) { verEnCapCut() }, 12)
        cambio = campo("Ej.: quita la primera frase y baja la música.", 2, OSCURO)
        poner(cambio, 8)
        poner(boton("Pedir este cambio", false, OSCURO) {
            val pedido = cambio.text.toString().trim()
            if (pedido.isEmpty()) avisar("Escribe qué quieres cambiar.") else empezar(Pedido.Cambio(pedido)) { cambio.text.clear() }
        }, 8)
        alternarSubtitulos = boton("", false, OSCURO) {
            val tiene = Proyecto.leer(this@MainActivity)?.subtitulos == true
            empezar(Pedido.Cambio(if (tiene) "Quita todos los subtítulos. Deja los títulos y lo demás igual." else "Pon subtítulos en todo lo que se diga. Deja lo demás igual."))
        }
        poner(alternarSubtitulos, 8)
        poner(boton("Exportar el vídeo", true) { empezar(Pedido.Exportar) }, 8)
    }

    private fun campo(pista: String, lineas: Int, color: Int) = EditText(this).apply {
        hint = pista
        setTextColor(CLARO)
        setHintTextColor(0xFF9299A8.toInt())
        textSize = 15f
        gravity = Gravity.TOP
        minLines = lineas
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        setPadding(dp(14), dp(12), dp(14), dp(12))
        background = fondo(color, 12)
    }

    private fun pintar() {
        val nueva = Actualizacion.disponible
        actualizar.visibility = if (nueva == null) View.GONE else View.VISIBLE
        if (nueva != null) {
            novedades.text = listOf("Hay una versión nueva: ${nueva.nombre}", nueva.novedades).filter { it.isNotBlank() }.joinToString("\n")
            botonActualizar.text = Actualizacion.progreso?.let { "Descargando… $it %" } ?: "Actualizar"
        }
        requisitos.removeAllViews()
        requisito(
            PilotService.paqueteCapCut(this) != null, "CapCut instalado",
            "Instálalo y ábrelo una vez para aceptar sus condiciones", accion = ::instalarCapCut,
        )
        requisito(servicioActivo(), "Servicio de accesibilidad", "Permite tocar la pantalla por ti", accion = ::explicarAccesibilidad)
        requisito(checkSelfPermission(permiso()) == PackageManager.PERMISSION_GRANTED, "Acceso a los vídeos", "Elige «Permitir todo». Sirve para comprobar la exportación") {
            requestPermissions(arrayOf(permiso()), PERMISO)
        }
        val bajando = Voz.progreso
        requisito(
            Voz.lista(this), "Entender lo que se dice", "Descarga única de ${Voz.MEGAS} MB. Sin ella solo distingo voz, música y silencios",
            if (bajando == null) "Descargar" else "$bajando %",
        ) { descargarVoz() }
        if (!ajustes.conPc) requisito(ajustes.clave != null, "Clave de API de Claude", "Se paga por uso, aparte de tu suscripción", accion = ::pedirClave)

        lista.text = if (videos.isEmpty()) "Ninguno todavía" else videos.withIndex().joinToString("\n") { (i, u) -> "${i + 1}. ${nombre(u)}" }
        val marcha = Estado.fase == Fase.EN_MARCHA
        pintarProyecto(marcha)
        pintarModos(marcha)
        opciones.text = if (ajustes.conPc) "Más opciones" else String.format(Locale.ROOT, "Máximo %.2f USD por vídeo · Más opciones", ajustes.gastoMaximo)

        editar.text = if (marcha) "Detener" else "Editar con CapCut"
        estado.visibility = if (Estado.fase == Fase.QUIETO) View.GONE else View.VISIBLE
        val prefijo = when (Estado.fase) {
            Fase.LISTO -> "Listo para revisar. "
            Fase.HECHO -> "Exportado. "
            Fase.FALLO -> "No se terminó. "
            else -> ""
        }
        estado.text = prefijo + Estado.mensaje +
            if (Estado.gastado > 0) String.format(Locale.ROOT, "\nGastado: %.2f USD", Estado.gastado) else ""
        ver.visibility = if (Estado.resultado != null) View.VISIBLE else View.GONE
        registro.visibility = if (Estado.fase == Fase.QUIETO || marcha) View.GONE else View.VISIBLE
    }

    private fun pintarProyecto(marcha: Boolean) {
        val p = Proyecto.leer(this)
        seccionProyecto.visibility = if (p == null || marcha) View.GONE else View.VISIBLE
        if (p == null) return
        tituloProyecto.text = if (p.completo) "Tu proyecto está en CapCut" else "Proyecto a medias en CapCut"
        resumenProyecto.text = p.resumen.ifBlank { "Pide que lo continúe, o qué cambiar." }
        alternarSubtitulos.text = if (p.subtitulos) "Quitar subtítulos" else "Poner subtítulos"
    }

    private fun pintarModos(marcha: Boolean) {
        subtitulos.removeAllViews()
        for (o in Subtitulos.entries) opcion(subtitulos, o.etiqueta, o.detalle, ajustes.subtitulos == o, marcha) { ajustes.subtitulos = o }
        planes.removeAllViews()
        for (p in Plan.entries) opcion(planes, p.etiqueta, p.detalle, ajustes.plan == p, marcha) { ajustes.plan = p }

        modos.removeAllViews()
        for (modo in Modo.entries) {
            opcion(modos, modo.etiqueta, modo.nombreModelo, ajustes.modo == modo, marcha) { ajustes.modo = modo }
        }
        conexiones.removeAllViews()
        opcion(conexiones, "Suscripción", "Con tu PC encendido", ajustes.conPc, marcha) { ajustes.conPc = true }
        opcion(conexiones, "Clave de API", "Solo el teléfono", !ajustes.conPc, marcha) { ajustes.conPc = false }

        ordenes.removeAllViews()
        if (!ajustes.conPc) return
        ordenes.addView(texto(
            "Usa el programa oficial Claude Code en tu PC, con tu cuenta. El PC y el teléfono deben estar en la misma Wi-Fi de confianza.", 14f, GRIS,
        ).apply { setPadding(0, dp(8), 0, dp(4)) })
        val ip = ServidorPc.direccion()
        if (ip == null) {
            ordenes.addView(texto("Conecta el teléfono a la Wi-Fi para enviar la conexión.", 14f, AMBAR))
            return
        }
        val enviada = ajustes.ipEnviada
        val antiguo = enviada != null && ajustes.guionEnviado != ServidorPc.huella(this)
        ordenes.addView(texto(
            when {
                enviada == null -> "Falta conectar el PC. Envíate la conexión y pégala en PowerShell, en el PC. Solo se hace una vez."
                antiguo -> "Esta versión mejora el programa del PC. Envíale otra vez la conexión y pégala en PowerShell."
                enviada == ip -> "Al tocar Editar, pedir un cambio o Exportar, el PC empieza solo."
                else -> "El teléfono tiene otra dirección. Si el PC no responde, vuelve a enviarle la conexión."
            },
            14f, if (enviada == ip && !antiguo) CLARO else AMBAR,
        ).apply { setPadding(0, dp(6), 0, dp(8)) })
        ordenes.addView(boton("Enviar al PC la conexión", false) { enviarConexion(ip) }, LinearLayout.LayoutParams(-1, -2))
    }

    private fun enviarConexion(ip: String) {
        val orden = ServidorPc.ordenConectar(this, ajustes, ip)
        ajustes.ipEnviada = ip
        ajustes.guionEnviado = ServidorPc.huella(this)
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, orden), "Enviar al PC la conexión"))
    }

    private fun opcion(fila: LinearLayout, nombre: String, detalle: String, elegida: Boolean, marcha: Boolean, accion: () -> Unit) {
        val caja = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            minimumHeight = dp(60)
            setPadding(dp(6), dp(8), dp(6), dp(8))
            background = fondo(if (elegida) AMBAR else PANEL, 12)
            isEnabled = !marcha
            isSelected = elegida
            contentDescription = "$nombre, $detalle"
            setOnClickListener { accion(); pintar() }
        }
        caja.addView(texto(nombre, 16f, if (elegida) OSCURO else CLARO).apply { gravity = Gravity.CENTER })
        caja.addView(texto(detalle, 12f, if (elegida) OSCURO else GRIS).apply { gravity = Gravity.CENTER })
        fila.addView(caja, LinearLayout.LayoutParams(0, -1, 1f).apply { if (fila.childCount > 0) marginStart = dp(8) })
    }

    private fun requisito(listo: Boolean, nombre: String, detalle: String, orden: String = "Activar", accion: () -> Unit) {
        val fila = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(52)
            setOnClickListener { accion() }
        }
        fila.addView(texto(if (listo) "✓" else "○", 18f, if (listo) VERDE else AMBAR), LinearLayout.LayoutParams(dp(30), -2))
        val textos = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        textos.addView(texto(nombre, 15f, CLARO))
        if (!listo) textos.addView(texto(detalle, 13f, GRIS))
        fila.addView(textos, LinearLayout.LayoutParams(0, -2, 1f))
        fila.addView(texto(if (listo) "Listo" else orden, 14f, if (listo) GRIS else AMBAR))
        fila.contentDescription = "$nombre: ${if (listo) "listo" else "pendiente. $detalle"}"
        requisitos.addView(fila)
    }

    private fun texto(t: String, tam: Float, color: Int) = TextView(this).apply { text = t; textSize = tam; setTextColor(color) }
    private fun titulo(t: String) = texto(t, 17f, CLARO).apply { typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    private fun fondo(color: Int, radio: Int) = GradientDrawable().apply { cornerRadius = dp(radio).toFloat(); setColor(color) }

    private fun boton(t: String, principal: Boolean, color: Int = PANEL, accion: () -> Unit) = Button(this).apply {
        text = t
        isAllCaps = false
        textSize = 16f
        stateListAnimator = null
        minHeight = dp(50)
        setTextColor(if (principal) OSCURO else CLARO)
        background = fondo(if (principal) AMBAR else color, 12)
        setOnClickListener { accion() }
    }

    // --- Acciones ---

    private fun empezar(pedido: Pedido, alEmpezar: () -> Unit = {}) {
        val falta = when {
            PilotService.paqueteCapCut(this) == null -> "Instala CapCut primero."
            !servicioActivo() -> "Activa el servicio de accesibilidad."
            checkSelfPermission(permiso()) != PackageManager.PERMISSION_GRANTED -> "Da acceso a los vídeos."
            !ajustes.conPc && ajustes.clave == null -> "Escribe tu clave de API."
            ajustes.conPc && ServidorPc.direccion() == null -> "Conecta el teléfono a la Wi-Fi."
            Actualizacion.progreso != null -> "Espera a que acabe la actualización."
            Voz.progreso != null -> "Espera a que acabe la descarga de voz."
            else -> null
        }
        val servicio = PilotService.instancia
        if (falta != null || servicio == null) {
            avisar(falta ?: "El servicio de accesibilidad se ha parado. Desactívalo y vuelve a activarlo.")
            return
        }
        ajustes.instrucciones = encargo.text.toString()
        if (getSharedPreferences("ajustes", MODE_PRIVATE).getBoolean("avisado", false)) lanzar(servicio, pedido, alEmpezar) else AlertDialog.Builder(this)
            .setTitle("Antes de empezar")
            .setMessage(
                "Mientras edita, no uses el teléfono; para pararlo, toca Detener.\n\n" +
                    "Se envían a Claude fotogramas de tus vídeos, la transcripción de lo que se dice y capturas de CapCut.\n\n" +
                    "Las condiciones de CapCut no permiten manejarlo con programas automáticos. Podrían limitar tu cuenta.",
            )
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Entendido, empezar") { _, _ ->
                getSharedPreferences("ajustes", MODE_PRIVATE).edit().putBoolean("avisado", true).apply()
                lanzar(servicio, pedido, alEmpezar)
            }
            .show()
    }

    private fun lanzar(servicio: PilotService, pedido: Pedido, alEmpezar: () -> Unit) {
        servicio.empezar(pedido, ajustes)
        alEmpezar()
        pintar()
    }

    private fun verEnCapCut() {
        val i = PilotService.paqueteCapCut(this)?.let { packageManager.getLaunchIntentForPackage(it) }
        if (i != null) startActivity(i) else avisar("Instala CapCut primero.")
    }

    private fun descargarVoz() {
        Voz.descargar(this) { fallo -> if (fallo != null) runOnUiThread { avisar(fallo) } }
    }

    /** El selector de Android, con la misma cuadrícula y álbumes que la galería. Si no está, abre la app de galería. */
    private fun elegir() {
        val opciones = ArrayList<Intent>()
        if (Build.VERSION.SDK_INT >= 33) opciones += Intent(MediaStore.ACTION_PICK_IMAGES).setType("video/*").putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, MAX_VIDEOS)
        // Android 11 y 12 lo reciben con las actualizaciones del sistema o de Google Play.
        else opciones += listOf(
            Intent("android.provider.action.PICK_IMAGES").setType("video/*").putExtra("android.provider.extra.PICK_IMAGES_MAX", MAX_VIDEOS),
            Intent("androidx.activity.result.contract.action.PICK_IMAGES").setType("video/*")
                .putExtra("androidx.activity.result.contract.extra.PICK_IMAGES_MAX", MAX_VIDEOS),
        )
        if (Build.VERSION.SDK_INT >= 35) opciones[0].putExtra(MediaStore.EXTRA_PICK_IMAGES_IN_ORDER, true)
        opciones += deGaleria()
        opciones += deArchivos()
        abrirSelector(opciones)
    }

    /** Google Fotos, la galería del fabricante o el explorador de archivos, a elección de la persona. */
    private fun elegirEnOtraApp() {
        val menu = Intent.createChooser(deGaleria(), "Elegir vídeos con").putExtra(Intent.EXTRA_INITIAL_INTENTS, arrayOf(deArchivos()))
        abrirSelector(listOf(menu))
    }

    private fun deGaleria() = Intent(Intent.ACTION_PICK).setDataAndType(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, "video/*")
        .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)

    private fun deArchivos() = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
        .setType("video/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)

    @Suppress("DEPRECATION")
    private fun abrirSelector(opciones: List<Intent>) {
        for (i in opciones) try {
            startActivityForResult(i, ELEGIR)
            return
        } catch (e: ActivityNotFoundException) {
            continue
        }
        avisar("No encontré ninguna app para elegir vídeos.")
    }

    private fun actualizarApp() {
        val v = Actualizacion.disponible ?: return
        if (Estado.fase == Fase.EN_MARCHA) return avisar("Espera a que acabe la edición.")
        // Sin este permiso, Android rechazaría la instalación después de descargarla.
        if (!packageManager.canRequestPackageInstalls()) {
            avisar("Permite que Piloto de edición instale apps y vuelve a tocar Actualizar.")
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", packageName, null)))
                return
            } catch (e: ActivityNotFoundException) {
                // Lo pedirá el instalador.
            }
        }
        Actualizacion.instalar(this, v) { fallo -> runOnUiThread { avisar(fallo) } }
    }

    private fun buscarVersion() {
        Actualizacion.buscar(this) { fallo ->
            runOnUiThread {
                when {
                    isFinishing || isDestroyed -> Unit
                    fallo is Actualizacion.SinAcceso -> pedirLlaveGithub(fallo.message!!)
                    fallo != null -> avisar("No pude buscar: ${fallo.message}")
                    Actualizacion.disponible == null -> avisar("Ya tienes la última versión.")
                    else -> avisar("Hay una versión nueva. Está arriba del todo.")
                }
            }
        }
    }

    private fun pedirLlaveGithub(motivo: String) {
        pedirSecreto(
            "Acceso a las versiones",
            "No pude mirar: $motivo. Hazlo público o crea en GitHub una llave con acceso solo a ese repositorio y permiso Contents de solo lectura.",
            "github_pat_…", "Crear llave", "https://github.com/settings/personal-access-tokens/new",
        ) { ajustes.llaveGithub = it; buscarVersion() }
    }

    private fun instalarCapCut() {
        if (PilotService.paqueteCapCut(this) != null) return
        abrir(Uri.parse("https://play.google.com/store/apps/details?id=com.lemon.lvoverseas"))
    }

    private fun explicarAccesibilidad() {
        if (servicioActivo()) return
        AlertDialog.Builder(this)
            .setTitle("Activar el servicio")
            .setMessage(
                "En la lista, entra en Piloto de edición y actívalo.\n\n" +
                    "Si Android dice «Ajuste restringido», abre la ficha de la app, toca los tres puntos, " +
                    "elige «Permitir ajustes restringidos» y vuelve aquí.",
            )
            .setPositiveButton("Abrir accesibilidad") { _, _ -> startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            .setNeutralButton("Ficha de la app") { _, _ ->
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
            }
            .show()
    }

    private fun pedirClave() = pedirSecreto(
        "Clave de API de Claude",
        "Créala en platform.claude.com. Se guarda cifrada en este teléfono y solo se envía a la API de Claude.",
        if (ajustes.clave == null) "sk-ant-…" else "Ya hay una guardada; escribe otra para cambiarla",
        "Crear clave", "https://platform.claude.com/settings/keys",
    ) { ajustes.clave = it }

    private fun pedirSecreto(titulo: String, explicacion: String, pista: String, crear: String, enlace: String, guardar: (String) -> Unit) {
        val campo = EditText(this).apply {
            hint = pista
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val caja = LinearLayout(this).apply { setPadding(dp(22), dp(8), dp(22), 0); addView(campo, LinearLayout.LayoutParams(-1, -2)) }
        AlertDialog.Builder(this)
            .setTitle(titulo)
            .setMessage(explicacion)
            .setView(caja)
            .setPositiveButton("Guardar") { _, _ ->
                campo.text.toString().trim().takeIf { it.isNotEmpty() }?.let(guardar)
                pintar()
            }
            .setNeutralButton(crear) { _, _ -> abrir(Uri.parse(enlace)) }
            .show().window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    private fun menuOpciones() {
        val menu = listOf<Pair<String, () -> Unit>>(
            (if (ajustes.conPc) "Cambiar la llave del PC" to ::cambiarLlave else "Cambiar gasto máximo" to ::pedirGasto),
            "Borrar las copias de la galería" to ::confirmarBorrado,
            "Olvidar lo aprendido de CapCut" to ::confirmarOlvido,
        )
        AlertDialog.Builder(this).setTitle("Opciones").setItems(menu.map { it.first }.toTypedArray()) { _, i ->
            menu[i].second()
        }.show()
    }

    private fun cambiarLlave() {
        AlertDialog.Builder(this).setTitle("¿Cambiar la llave?")
            .setMessage("El PC conectado dejará de tener acceso hasta que le envíes de nuevo la conexión.")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Cambiar") { _, _ -> ajustes.cambiarLlavePc(); pintar() }
            .show()
    }

    private fun pedirGasto() {
        val campo = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(ajustes.gastoMaximo.toString())
        }
        AlertDialog.Builder(this).setTitle("Gasto máximo por vídeo (USD)").setView(campo)
            .setPositiveButton("Guardar") { _, _ ->
                campo.text.toString().replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }?.let { ajustes.gastoMaximo = it }
                pintar()
            }.show()
    }

    private fun confirmarBorrado() {
        AlertDialog.Builder(this).setTitle("¿Borrar las copias?")
            .setMessage("Se borran las copias que esta app dejó en el álbum Piloto. Tus originales no se tocan, pero los proyectos de CapCut que usen esas copias pueden quedarse sin el vídeo.")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Borrar") { _, _ -> avisar("Copias borradas: ${Medios(this).borrarCopias()}") }
            .show()
    }

    private fun confirmarOlvido() {
        AlertDialog.Builder(this).setTitle("¿Olvidar lo aprendido?")
            .setMessage("La app recuerda cómo es tu CapCut y qué música usó, para acertar más y no repetirse. Si lo olvida, empieza de cero.")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Olvidar") { _, _ -> Memoria.borrar(this) }
            .show()
    }

    private fun abrirResultado() {
        val u = Estado.resultado ?: return
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(u, "video/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try { startActivity(i) } catch (e: ActivityNotFoundException) { avisar("No hay ninguna app para ver vídeos.") }
    }

    private fun compartirRegistro() {
        val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, Estado.registro().takeLast(100_000))
        startActivity(Intent.createChooser(i, "Compartir registro"))
    }

    private fun abrir(u: Uri) {
        try { startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (e: ActivityNotFoundException) { avisar("No hay navegador instalado.") }
    }

    private fun avisar(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()

    private fun permiso() =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_EXTERNAL_STORAGE

    private fun servicioActivo(): Boolean {
        val activos = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        val yo = ComponentName(this, PilotService::class.java)
        return activos.split(':').any { ComponentName.unflattenFromString(it) == yo }
    }

    private fun nombre(u: Uri): String = try {
        contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
            ?: u.lastPathSegment ?: "vídeo"
    } catch (e: SecurityException) {
        "vídeo (vuelve a elegirlo)"
    }

    /**
     * El selector de Android da una dirección temporal, sin el nombre del vídeo. Si está en el teléfono y hay permiso
     * para verlo, se usa el original; los que solo están en la nube siguen con la del selector.
     */
    private fun original(u: Uri): Uri {
        if (u.authority != MediaStore.AUTHORITY || "com.android.providers.media.photopicker" !in u.pathSegments) return u
        val id = u.lastPathSegment?.toLongOrNull() ?: return u
        val video = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
        val existe = try {
            contentResolver.query(video, arrayOf(MediaStore.Video.Media._ID), null, null, null)?.use { it.moveToFirst() } == true
        } catch (e: SecurityException) {
            false
        }
        return if (existe) video else u
    }

    private companion object {
        const val ELEGIR = 1
        const val PERMISO = 2
        const val MAX_VIDEOS = 10
        const val OSCURO = 0xFF14161B.toInt()
        const val CLARO = 0xFFF1EFEA.toInt()
        const val GRIS = 0xFFA9AFBC.toInt()
        const val AMBAR = 0xFFFFB454.toInt()
        const val VERDE = 0xFF7FD49B.toInt()
        const val PANEL = 0xFF242933.toInt()
    }
}
