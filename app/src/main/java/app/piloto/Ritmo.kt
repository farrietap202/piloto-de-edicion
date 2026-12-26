package app.piloto

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Pulso de un tramo de música: golpes por minuto y el segundo de cada golpe. */
class Ritmo(val ppm: Int, val golpes: List<Double>)

/** Cuánta energía nueva aparece cada centésima de segundo: ahí es donde empiezan las notas y los golpes. */
class Ataques {
    private val fuerza = Serie()
    private var pendiente = FloatArray(0)
    private var antes: FloatArray? = null
    private val re = FloatArray(VENTANA)
    private val im = FloatArray(VENTANA)

    fun meter(x: FloatArray) {
        val todo = pendiente + x
        var i = 0
        while (i + VENTANA <= todo.size) {
            fuerza.poner(novedad(todo, i))
            i += SALTO
        }
        pendiente = todo.copyOfRange(i, todo.size)
    }

    private fun novedad(x: FloatArray, desde: Int): Float {
        for (k in 0 until VENTANA) { re[k] = x[desde + k] * HANN[k]; im[k] = 0f }
        fourier(re, im)
        val bandas = FloatArray(BORDES.size - 1) { b ->
            var e = 0f
            for (k in BORDES[b] until BORDES[b + 1]) e += re[k] * re[k] + im[k] * im[k]
            ln(1e-4f + e)
        }
        val previo = antes
        antes = bandas
        if (previo == null) return 0f
        var s = 0f
        for (b in bandas.indices) s += max(0f, bandas[b] - previo[b])
        return s / bandas.size
    }

    /** Null si en ese tramo no hay un pulso claro. */
    fun ritmo(desde: Double, hasta: Double): Ritmo? {
        val primero = (desde * POR_SEGUNDO).toInt()
        val bruto = fuerza.trozo(primero, (hasta * POR_SEGUNDO).toInt())
        if (bruto.size < 6 * POR_SEGUNDO) return null
        val x = realzar(bruto)

        // El pulso es el retardo con el que la señal más se parece a sí misma, con preferencia por 120 ppm.
        val centro = x.average().toFloat()
        val z = FloatArray(x.size) { x[it] - centro }
        val cero = z.sumOf { (it * it).toDouble() }.takeIf { it > 0 } ?: return null
        var mejor = 0
        var nota = 0.0
        val parecido = DoubleArray(RETARDO_MAX * 2 + 2)
        for (r in RETARDO_MIN..min(RETARDO_MAX * 2 + 1, x.size / 2)) {
            var s = 0.0
            for (i in r until x.size) s += z[i] * z[i - r]
            parecido[r] = s / cero * x.size / (x.size - r)
        }
        for (r in RETARDO_MIN..RETARDO_MAX) {
            val octavas = ln(r / 50.0) / ln(2.0)
            val v = (parecido[r] + 0.5 * max(parecido[2 * r], parecido[2 * r + 1])) * exp(-0.5 * octavas * octavas / 0.81)
            if (v > nota) { nota = v; mejor = r }
        }
        if (mejor == 0 || parecido[mejor] < CLARIDAD) return null

        // Cadena de golpes separados más o menos un pulso que pasa por los ataques más fuertes.
        val total = DoubleArray(x.size)
        val anterior = IntArray(x.size) { -1 }
        for (i in x.indices) {
            var cima = 0.0
            for (j in max(0, i - 2 * mejor)..(i - mejor / 2)) {
                val d = ln((i - j).toDouble() / mejor)
                val v = total[j] - RIGIDEZ * d * d
                if (v > cima) { cima = v; anterior[i] = j }
            }
            total[i] = x[i] + cima
        }
        var i = (max(0, x.size - mejor) until x.size).maxBy { total[it] }
        val golpes = ArrayList<Double>()
        while (i >= 0) {
            golpes.add((primero + i) / POR_SEGUNDO.toDouble() + RETRASO)
            i = anterior[i]
        }
        golpes.reverse()
        if (golpes.size < 4) return null
        val separacion = (golpes.last() - golpes.first()) / (golpes.size - 1)
        return Ritmo((60 / separacion).roundToInt(), golpes)
    }

    /** Quita el nivel de fondo y normaliza, para que cuenten igual las partes suaves y las fuertes. */
    private fun realzar(x: FloatArray): FloatArray {
        val media = x.average().toFloat()
        val radio = POR_SEGUNDO / 2
        val acumulado = DoubleArray(x.size + 1)
        for (i in x.indices) acumulado[i + 1] = acumulado[i] + x[i]
        return FloatArray(x.size) { i ->
            val a = max(0, i - radio)
            val b = min(x.size, i + radio)
            val fondo = ((acumulado[b] - acumulado[a]) / (b - a)).toFloat()
            max(0f, x[i] - fondo) / (fondo + 0.1f * media + 1e-6f)
        }
    }

    companion object {
        private const val POR_SEGUNDO = 100
        private const val SALTO = FRECUENCIA / POR_SEGUNDO
        private const val VENTANA = 512
        private const val RETARDO_MIN = 30 // 200 ppm
        private const val RETARDO_MAX = 100 // 60 ppm
        private const val CLARIDAD = 0.2
        private const val RIGIDEZ = 100.0
        /** El ataque se nota cuando ya ocupa buena parte de la ventana. */
        private const val RETRASO = 0.02
        private val HANN = FloatArray(VENTANA) { (0.5 - 0.5 * cos(2 * PI * it / VENTANA)).toFloat() }
        /** Bandas más anchas cuanto más agudas, como el oído. */
        private val BORDES = intArrayOf(1, 2, 3, 4, 5, 6, 8, 10, 13, 16, 20, 25, 32, 40, 50, 64, 80, 100, 128, 160, 200, 256)

        /** Transformada rápida de Fourier; el tamaño tiene que ser potencia de dos. */
        internal fun fourier(re: FloatArray, im: FloatArray) {
            val n = re.size
            var j = 0
            for (i in 1 until n) {
                var bit = n shr 1
                while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
                j = j or bit
                if (i < j) {
                    re[i] = re[j].also { re[j] = re[i] }
                    im[i] = im[j].also { im[j] = im[i] }
                }
            }
            var largo = 2
            while (largo <= n) {
                val angulo = -2 * PI / largo
                for (k in 0 until largo / 2) {
                    val c = cos(angulo * k).toFloat()
                    val s = sin(angulo * k).toFloat()
                    var a = k
                    while (a < n) {
                        val b = a + largo / 2
                        val xr = re[b] * c - im[b] * s
                        val xi = re[b] * s + im[b] * c
                        re[b] = re[a] - xr; im[b] = im[a] - xi
                        re[a] += xr; im[a] += xi
                        a += largo
                    }
                }
                largo *= 2
            }
        }
    }
}
