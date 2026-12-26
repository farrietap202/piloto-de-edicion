package app.piloto

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.view.Display
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Un elemento de la pantalla, en píxeles reales. */
class Elemento(val texto: String, val tipo: String, val marcas: String, val zona: Rect)

/** Una ventana visible con sus elementos. Las ventanas van de la de encima a la del fondo. */
class Ventana(val paquete: String, val elementos: List<Elemento>)

/** Las manos y los ojos: lee la pantalla de CapCut, toca, desliza y escribe. */
class PilotService : AccessibilityService() {
    private val principal = Handler(Looper.getMainLooper())
    @Volatile private var ultimoCambio = 0L
    @Volatile private var hilo: Thread? = null
    @Volatile private var conductor: Conductor? = null
    @Volatile private var parar = false
    private var panel: LinearLayout? = null
    private var textoPanel: TextView? = null
    private var ajustesPanel: WindowManager.LayoutParams? = null
    private val alCambiarEstado: () -> Unit = { textoPanel?.text = Estado.mensaje }

    lateinit var capcut: String private set

    override fun onServiceConnected() { instancia = this }

    override fun onUnbind(intent: Intent?): Boolean {
        detener()
        instancia = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instancia === this) instancia = null
        super.onDestroy()
    }

    override fun onInterrupt() = Unit

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.packageName != packageName) ultimoCambio = SystemClock.uptimeMillis()
    }

    // --- Trabajo ---

    fun empezar(pedido: Pedido, ajustes: Ajustes) {
        if (hilo?.isAlive == true) return
        capcut = paqueteCapCut(this) ?: return
        parar = false
        Estado.empezar()
        quitarPanel()
        try {
            mostrarPanel("Detener") { detener() }
        } catch (e: WindowManager.BadTokenException) {
            // Android puede dejar el servicio activado en Ajustes pero desconectado de verdad.
            instancia = null
            Estado.cambiar(Fase.FALLO, "El servicio de accesibilidad se ha parado. Desactívalo y vuelve a activarlo.")
            return
        }
        hilo = thread(name = "piloto") {
            try {
                val editor = Editor(this, pedido, ajustes.plan)
                val c = if (ajustes.conPc) ServidorPc(this, editor, ajustes) else Agente(this, editor, ajustes)
                conductor = c
                val hecho = c.trabajar()
                Estado.cambiar(if (hecho.video == null) Fase.LISTO else Fase.HECHO, hecho.resumen, hecho.video)
            } catch (e: InterruptedException) {
                Estado.cambiar(Fase.DETENIDO, "Detenido. El proyecto a medias sigue en CapCut.")
            } catch (e: FalloVisible) {
                Estado.cambiar(Fase.FALLO, e.message!!)
            } catch (e: Exception) {
                Estado.detalle(e.stackTraceToString())
                Estado.cambiar(Fase.FALLO, "Error inesperado: $e")
            } finally {
                conductor = null
                principal.post { quitarPanel() }
                // Con el proyecto listo, la persona se queda en CapCut para verlo.
                if (Estado.fase == Fase.LISTO) principal.post { mostrarPanel("Cambiar o exportar") { quitarPanel(); volverALaApp() } } else volverALaApp()
            }
        }
    }

    fun detener() {
        if (hilo?.isAlive != true) return
        parar = true
        Estado.anotar("Deteniendo")
        hilo?.interrupt()
        thread { conductor?.cortar() }
    }

    fun comprobar() {
        if (parar || Thread.interrupted()) throw InterruptedException()
    }

    fun dormir(ms: Long) {
        comprobar()
        Thread.sleep(ms)
    }

    private fun volverALaApp() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
    }

    fun abrirCapCut(enlace: String?) {
        val intent = if (enlace == null) {
            packageManager.getLaunchIntentForPackage(capcut)
        } else {
            Intent(Intent.ACTION_VIEW, Uri.parse(enlace)).setPackage(capcut)
        } ?: throw FalloVisible("No puedo abrir CapCut.")
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    // --- Lectura de pantalla ---

    /** App que está delante. Ignora el teclado, la barra del sistema y nuestro panel. */
    fun paqueteDelante(): String? = ventanas().firstNotNullOfOrNull { it.root?.packageName?.toString() }

    private fun ventanas(): List<AccessibilityWindowInfo> =
        windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }.sortedByDescending { it.layer }

    /** Solo se mira y se toca CapCut y los avisos del sistema para dar permisos o elegir vídeos. */
    fun permitido(paquete: String?) = paquete != null && (paquete == capcut || paquete in PERMITIDOS)

    fun leerVentanas(): List<Ventana> {
        val pantalla = tamanoPantalla().let { Rect(0, 0, it.x, it.y) }
        return ventanas().mapNotNull { v ->
            val raiz = v.root ?: return@mapNotNull null
            val paquete = raiz.packageName?.toString()
            if (!permitido(paquete)) return@mapNotNull null
            val elementos = ArrayList<Elemento>()
            recorrer(raiz, pantalla, elementos, 0)
            Ventana(paquete!!, elementos.distinctBy { Triple(it.texto, it.tipo, it.zona.flattenToString()) })
        }
    }

    private fun recorrer(n: AccessibilityNodeInfo, pantalla: Rect, salida: MutableList<Elemento>, nivel: Int) {
        if (!n.isVisibleToUser || nivel > 60 || salida.size >= MAX_ELEMENTOS) return
        val zona = Rect().also { n.getBoundsInScreen(it) }
        val texto = listOfNotNull(n.text, n.contentDescription, n.hintText?.let { "(pista: $it)" })
            .map { it.toString().trim() }.filter { it.isNotEmpty() }.distinct().joinToString(" · ")
        val util = texto.isNotEmpty() || n.isClickable || n.isEditable || n.isScrollable || n.isCheckable
        if (util && zona.intersect(pantalla) && zona.width() > 2 && zona.height() > 2) {
            val id = n.viewIdResourceName?.substringAfter('/')
            val nombre = texto.take(120).ifEmpty { id?.let { "#$it" } ?: "" }
            val marcas = buildList {
                if (n.isClickable) add("tocable")
                if (n.isEditable) add("editable")
                if (n.isScrollable) add("deslizable")
                if (n.isChecked) add("marcado")
                if (n.isSelected) add("seleccionado")
                if (!n.isEnabled) add("desactivado")
            }.joinToString(",")
            // Los contenedores sin nombre que ocupan media pantalla no aportan nada.
            val ruido = nombre.isEmpty() && zona.width() * zona.height().toLong() > pantalla.width() * pantalla.height() / 2L
            if (!ruido) salida.add(Elemento(nombre, n.className?.toString()?.substringAfterLast('.') ?: "", marcas, zona))
        }
        for (i in 0 until n.childCount) n.getChild(i)?.let { recorrer(it, pantalla, salida, nivel + 1) }
    }

    fun tamanoPantalla(): Point {
        val b = getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
        return Point(b.width(), b.height())
    }

    fun captura(): Bitmap? {
        repeat(4) {
            var imagen: Bitmap? = null
            val listo = CountDownLatch(1)
            sinPanel {
                takeScreenshot(Display.DEFAULT_DISPLAY, { it.run() }, object : TakeScreenshotCallback {
                    override fun onSuccess(r: ScreenshotResult) {
                        r.hardwareBuffer.use { b ->
                            imagen = Bitmap.wrapHardwareBuffer(b, r.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false)
                        }
                        listo.countDown()
                    }

                    override fun onFailure(codigo: Int) {
                        Estado.detalle("Captura fallida: $codigo")
                        listo.countDown()
                    }
                })
                listo.await(10, TimeUnit.SECONDS)
            }
            imagen?.let { return it }
            dormir(1100) // Android limita las capturas a una por segundo.
        }
        return null
    }

    /** Espera a que la pantalla deje de moverse, con un tope. */
    fun asentar(minimo: Long = 900, tope: Long = 4000) {
        val inicio = SystemClock.uptimeMillis()
        dormir(minimo)
        while (SystemClock.uptimeMillis() - inicio < tope && SystemClock.uptimeMillis() - ultimoCambio < 500) dormir(100)
    }

    // --- Acciones ---

    fun tocar(x: Float, y: Float, ms: Long) = gesto(ms, Path().apply { moveTo(x, y) })

    fun deslizar(x1: Float, y1: Float, x2: Float, y2: Float, ms: Long) =
        gesto(ms, Path().apply { moveTo(x1, y1); lineTo(x2, y2) })

    /** Dos dedos en horizontal alrededor de un punto, de una separación (desde el centro) a otra. */
    fun pellizcar(x: Float, y: Float, desde: Float, hasta: Float): Boolean {
        val derecha = tamanoPantalla().x - 1f
        fun dedo(signo: Int) = Path().apply {
            moveTo((x + signo * desde).coerceIn(0f, derecha), y)
            lineTo((x + signo * hasta).coerceIn(0f, derecha), y)
        }
        return gesto(600, dedo(-1), dedo(1))
    }

    private fun gesto(ms: Long, vararg dedos: Path): Boolean {
        comprobar()
        var bien = false
        sinPanel {
            val fin = CountDownLatch(1)
            val g = GestureDescription.Builder().apply {
                dedos.forEach { addStroke(GestureDescription.StrokeDescription(it, 0, ms)) }
            }.build()
            val aceptado = dispatchGesture(g, object : GestureResultCallback() {
                override fun onCompleted(d: GestureDescription?) { bien = true; fin.countDown() }
                override fun onCancelled(d: GestureDescription?) { fin.countDown() }
            }, null)
            if (aceptado) fin.await(ms + 10_000, TimeUnit.MILLISECONDS)
        }
        return bien
    }

    fun atras() = performGlobalAction(GLOBAL_ACTION_BACK)

    /** Sustituye el texto del campo que tiene el foco. */
    fun escribir(texto: String): Boolean {
        comprobar()
        val campo = campoActivo() ?: return false
        val datos = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, texto)
        }
        if (campo.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, datos)) return true
        val hecho = CountDownLatch(1)
        principal.post {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("texto", texto))
            hecho.countDown()
        }
        hecho.await(3, TimeUnit.SECONDS)
        return campo.performAction(AccessibilityNodeInfo.ACTION_PASTE)
    }

    private fun campoActivo(): AccessibilityNodeInfo? {
        val raices = ventanas().mapNotNull { it.root }.filter { permitido(it.packageName?.toString()) }
        raices.firstNotNullOfOrNull { r -> r.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable } }?.let { return it }
        return raices.flatMap { editables(it) }.singleOrNull()
    }

    private fun editables(n: AccessibilityNodeInfo): List<AccessibilityNodeInfo> {
        val hijos = (0 until n.childCount).mapNotNull { n.getChild(it) }.flatMap { editables(it) }
        return if (n.isEditable && n.isVisibleToUser) hijos + n else hijos
    }

    // --- Panel flotante: progreso mientras trabaja y aviso cuando el proyecto espera revisión ---

    private fun mostrarPanel(accion: String, alTocar: () -> Unit) {
        if (panel != null) return
        val d = resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val texto = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 12f
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = dp(190)
            text = if (Estado.fase == Fase.LISTO) "✕  Listo. Revísalo aquí" else Estado.mensaje
        }
        // El aviso de revisar tapa parte de CapCut: se cierra tocando el texto.
        if (Estado.fase == Fase.LISTO) texto.setOnClickListener { quitarPanel() }
        val boton = TextView(this).apply {
            text = accion
            setTextColor(0xFF14161B.toInt())
            textSize = 13f
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(0xFFFFB454.toInt()) }
            setOnClickListener { alTocar() }
        }
        val caja = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(6), dp(6), dp(6))
            background = GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setColor(0xEE20242D.toInt()) }
            addView(texto)
            addView(boton, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(10) })
        }
        val p = WindowManager.LayoutParams(
            -2, -2, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or (if (Estado.fase == Fase.EN_MARCHA) WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON else 0),
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; y = dp(36) }
        gestor().addView(caja, p)
        panel = caja
        textoPanel = texto
        ajustesPanel = p
        if (Estado.fase == Fase.EN_MARCHA) Estado.escuchar(alCambiarEstado)
    }

    /** La persona ya está en la app: el aviso de revisar sobra. */
    fun quitarAviso() { if (Estado.fase != Fase.EN_MARCHA) quitarPanel() }

    private fun quitarPanel() {
        Estado.dejar(alCambiarEstado)
        panel?.takeIf { it.isAttachedToWindow }?.let { gestor().removeViewImmediate(it) }
        panel = null
        textoPanel = null
    }

    /**
     * Quita el panel un instante para que no salga en las capturas ni reciba los toques destinados a CapCut.
     * Se quita del todo: volverlo transparente o intocable tarda un fotograma más y perdía toques.
     */
    private fun sinPanel(accion: () -> Unit) {
        enPrincipal { panel?.takeIf { it.isAttachedToWindow }?.let { gestor().removeViewImmediate(it) } }
        try {
            Thread.sleep(200)
            accion()
        } finally {
            enPrincipal { panel?.takeIf { !it.isAttachedToWindow }?.let { gestor().addView(it, ajustesPanel) } }
        }
    }

    private fun gestor() = getSystemService(WindowManager::class.java)

    private fun enPrincipal(accion: () -> Unit) {
        val hecho = CountDownLatch(1)
        principal.post { try { accion() } finally { hecho.countDown() } }
        hecho.await(3, TimeUnit.SECONDS)
    }

    companion object {
        @Volatile var instancia: PilotService? = null; private set
        private const val MAX_ELEMENTOS = 160
        private val PERMITIDOS = setOf(
            "com.google.android.permissioncontroller", "com.android.permissioncontroller",
            "com.google.android.providers.media.module", "com.android.providers.media.module",
        )

        fun paqueteCapCut(c: android.content.Context): String? =
            listOf("com.lemon.lvoverseas", "com.lemon.lv").firstOrNull { c.packageManager.getLaunchIntentForPackage(it) != null }
    }
}
