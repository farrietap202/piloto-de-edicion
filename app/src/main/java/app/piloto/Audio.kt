package app.piloto

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Todo el análisis trabaja con audio mono a esta frecuencia. */
const val FRECUENCIA = 16000

/** Lista de números que crece sin guardar un objeto por cada uno. */
class Serie {
    private var datos = FloatArray(1024)
    var n = 0; private set
    fun poner(v: Float) {
        if (n == datos.size) datos = datos.copyOf(n * 2)
        datos[n++] = v
    }
    operator fun get(i: Int) = datos[i]
    fun trozo(desde: Int, hasta: Int): FloatArray = datos.copyOfRange(desde.coerceIn(0, n), hasta.coerceIn(0, n))
}

/** Pasa audio mono por trozos de una frecuencia a [FRECUENCIA], filtrando lo que no cabe. */
class Remuestreador(private val origen: Int) {
    private val paso = origen.toDouble() / FRECUENCIA
    private val corte = min(1.0, 1 / paso) * 0.95
    private val medio = ceil(16 * max(1.0, paso)).toInt()
    private val tabla = Array(FASES) { f ->
        FloatArray(2 * medio) { k ->
            val x = k - medio + 1 - f.toDouble() / FASES
            val seno = if (x == 0.0) corte else sin(PI * corte * x) / (PI * x)
            (seno * (0.5 + 0.5 * cos(PI * x / (medio + 1)))).toFloat()
        }
    }
    private var pendiente = FloatArray(medio) // Silencio previo para que la primera muestra tenga contexto.
    private var pos = medio.toDouble()

    fun pasar(entrada: FloatArray): FloatArray {
        if (origen == FRECUENCIA) return entrada
        val x = pendiente + entrada
        val salida = FloatArray(max(0, ((x.size - medio - pos) / paso).toInt() + 1))
        var n = 0
        while (pos + medio < x.size && n < salida.size) {
            val base = floor(pos).toInt()
            val coef = tabla[((pos - base) * FASES).toInt()]
            var s = 0f
            for (k in coef.indices) s += coef[k] * x[base - medio + 1 + k]
            salida[n++] = s
            pos += paso
        }
        val sobra = (floor(pos).toInt() - medio).coerceIn(0, x.size)
        pendiente = x.copyOfRange(sobra, x.size)
        pos -= sobra
        return salida.copyOf(n)
    }

    private companion object { const val FASES = 256 }
}

/** Volumen en dB de cada ventana de [VENTANA] segundos. */
class Volumen {
    val niveles = ArrayList<Double>()
    private var suma = 0.0
    private var cuenta = 0

    fun meter(x: FloatArray) {
        for (v in x) {
            suma += v * v
            if (++cuenta == POR_VENTANA) {
                niveles.add(20 * log10(sqrt(suma / cuenta) + 1e-6))
                suma = 0.0
                cuenta = 0
            }
        }
    }

    /** Volumen medio, en dB, de los segundos indicados. */
    fun medio(tramos: List<Pair<Double, Double>>): Double? {
        val v = tramos.flatMap { (a, b) ->
            niveles.subList((a / VENTANA).toInt().coerceIn(0, niveles.size), (b / VENTANA).toInt().coerceIn(0, niveles.size)).toList()
        }
        if (v.isEmpty()) return null
        return 10 * log10(v.sumOf { Math.pow(10.0, it / 10) } / v.size)
    }

    /** Segundos en los que el volumen destaca sobre lo normal del vídeo, los más fuertes primero. */
    fun picos(cuantos: Int): List<Double> {
        if (niveles.size < 20) return emptyList()
        val suave = niveles.indices.map { i -> niveles.subList(max(0, i - 2), min(niveles.size, i + 3)).average() }
        val normal = suave.sorted()[suave.size / 2]
        val elegidos = ArrayList<Int>()
        for (i in suave.indices.sortedByDescending { suave[it] }) {
            if (suave[i] < normal + 6 || elegidos.size == cuantos) break
            if (elegidos.none { kotlin.math.abs(it - i) * VENTANA < 3 }) elegidos.add(i)
        }
        return elegidos.map { it * VENTANA }
    }

    companion object {
        const val VENTANA = 0.1
        private const val POR_VENTANA = (FRECUENCIA * 0.1).toInt()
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
