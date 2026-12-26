package app.piloto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

class AudioTest {
    private fun seno(hz: Double, segundos: Int, frecuencia: Int) =
        FloatArray(segundos * frecuencia) { sin(2 * PI * hz * it / frecuencia).toFloat() }

    private fun pasar(x: FloatArray, origen: Int, trozo: Int): FloatArray {
        val r = Remuestreador(origen)
        return x.toList().chunked(trozo).map { r.pasar(it.toFloatArray()) }.fold(FloatArray(0)) { a, b -> a + b }
    }

    @Test fun remuestrearConservaElTonoYElTiempo() {
        for (origen in listOf(48000, 44100, 22050, 8000)) {
            val y = pasar(seno(440.0, 2, origen), origen, 1024)
            assertTrue("$origen: ${y.size}", abs(y.size - 2 * FRECUENCIA) < 100)
            val ideal = seno(440.0, 2, FRECUENCIA)
            val error = sqrt((1000 until 30000).sumOf { ((y[it] - ideal[it]) * (y[it] - ideal[it])).toDouble() } / 29000)
            assertTrue("$origen: error $error", error < 0.02)
        }
    }

    @Test fun remuestrearQuitaLoQueNoCabe() {
        val y = pasar(seno(12000.0, 1, 48000), 48000, 4096)
        assertTrue(y.drop(500).dropLast(500).all { abs(it) < 0.02 })
    }

    private fun bateria(ppm: Double, segundos: Int, primero: Double, ruido: Double): FloatArray {
        val azar = Random(1)
        val x = FloatArray(segundos * FRECUENCIA) { (ruido * azar.nextGaussian()).toFloat() }
        var t = primero
        while (t < segundos) {
            val i = (t * FRECUENCIA).toInt()
            for (k in 0 until min(3000, x.size - i)) x[i + k] += (0.6 * exp(-k / 500.0) * sin(2 * PI * 70 * k / FRECUENCIA)).toFloat()
            t += 60 / ppm
        }
        return x
    }
    private fun min(a: Int, b: Int) = if (a < b) a else b

    @Test fun encuentraElPulso() {
        for (ppm in listOf(75.0, 95.0, 120.0, 128.0, 150.0)) {
            val a = Ataques()
            bateria(ppm, 20, 0.3, 0.01).toList().chunked(1000).forEach { a.meter(it.toFloatArray()) }
            val r = a.ritmo(0.0, 20.0)!!
            assertTrue("$ppm -> ${r.ppm}", abs(r.ppm - ppm) <= 2)
            val fallo = r.golpes.drop(1).dropLast(1).map { g -> val f = (g - 0.3) * ppm / 60; abs(f - Math.round(f)) * 60 / ppm }.average()
            assertTrue("$ppm: desvío $fallo", fallo < 0.03)
        }
    }

    @Test fun elRuidoNoTienePulso() {
        val a = Ataques()
        a.meter(bateria(1.0, 20, 100.0, 0.1))
        assertNull(a.ritmo(0.0, 20.0))
    }

    @Test fun juntaSilabasEnPalabras() {
        val p = Oido.juntar(arrayOf(" ", "H", "ola", " a", " todo", "s", ","), floatArrayOf(0f, .1f, .2f, .4f, .5f, .6f, .7f), 10.0)
        assertEquals(listOf("Hola", "a", "todos,"), p.map { it.texto })
        assertEquals(10.4, p[1].desde, 1e-6)
    }

    @Test fun agrupaSonidosSeguidos() {
        val s = Oido.agrupar(listOf(mapOf("Music" to .8f, "Speech" to .9f), mapOf("Music" to .5f), mapOf("Laughter" to .6f), mapOf("Music" to .4f)), 18.0)
        assertEquals("Music", s[0].nombre)
        assertEquals(listOf(0.0 to 10.0, 15.0 to 18.0), s[0].tramos)
        assertEquals(listOf("Music", "Laughter"), s.map { it.nombre })
    }

    @Test fun laMemoriaNoPierdeLaPosicion() {
        val m = Oido.Memoria(10)
        m.meter(FloatArray(25) { it.toFloat() })
        val (desde, x) = m.leer(17, 22)
        assertEquals(17L, desde)
        assertEquals(listOf(17f, 18f, 19f, 20f, 21f), x.toList())
        assertEquals(15L, m.leer(3, 22).first)
    }
}
