package app.piloto

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Preferencias. Las claves se guardan cifradas con una llave del Android Keystore. */
class Ajustes(context: Context) {
    private val prefs = context.getSharedPreferences("ajustes", Context.MODE_PRIVATE)

    var subtitulos: Subtitulos
        get() = Subtitulos.entries.firstOrNull { it.name == prefs.getString("subtitulos", null) } ?: Subtitulos.AUTO
        set(v) = prefs.edit().putString("subtitulos", v.name).apply()

    /** El plan de CapCut que dice tener la persona. Claude lo comprueba igualmente antes de usarlo. */
    var plan: Plan
        get() = Plan.entries.firstOrNull { it.name == prefs.getString("plan", null) }
            ?: if (prefs.getBoolean("pro", false)) Plan.PRO else Plan.GRATIS // "pro" es de la versión 0.3
        set(v) = prefs.edit().putString("plan", v.name).apply()

    var modo: Modo
        get() = Modo.entries.firstOrNull { it.name == prefs.getString("modo", null) } ?: Modo.MEDIO
        set(v) = prefs.edit().putString("modo", v.name).apply()

    /** true: Claude Code en el PC, con la suscripción. false: la API, desde el propio teléfono. */
    var conPc: Boolean
        get() = prefs.getBoolean("con_pc", true)
        set(v) = prefs.edit().putBoolean("con_pc", v).apply()

    /** Contraseña que el PC presenta para manejar este teléfono. */
    val llavePc: String
        get() = prefs.getString("llave_pc", null) ?: cambiarLlavePc()

    /** La dirección que tenía el teléfono cuando se envió la conexión al PC. */
    var ipEnviada: String?
        get() = prefs.getString("ip_enviada", null)
        set(v) = prefs.edit().putString("ip_enviada", v).apply()

    /** El guion que se envió al PC, para avisar cuando la app trae otro. */
    var guionEnviado: String?
        get() = prefs.getString("guion_enviado", null)
        set(v) = prefs.edit().putString("guion_enviado", v).apply()

    fun cambiarLlavePc(): String {
        val bytes = ByteArray(24).also { SecureRandom().nextBytes(it) }
        return bytes.joinToString("") { "%02x".format(it) }.also { prefs.edit().putString("llave_pc", it).remove("ip_enviada").apply() }
    }

    var gastoMaximo: Double
        get() = prefs.getString("gasto", null)?.toDoubleOrNull() ?: 5.0
        set(v) = prefs.edit().putString("gasto", v.toString()).apply()

    var instrucciones: String
        get() = prefs.getString("instrucciones", "")!!
        set(v) = prefs.edit().putString("instrucciones", v).apply()

    /** Clave de la API de Claude. */
    var clave: String?
        get() = descifrar("clave")
        set(v) = cifrar("clave", v)

    /** Llave de solo lectura del repositorio, si es privado. Sirve para buscar versiones nuevas. */
    var llaveGithub: String?
        get() = descifrar("llave_github")
        set(v) = cifrar("llave_github", v)

    private fun descifrar(nombre: String): String? {
        val guardada = prefs.getString(nombre, null) ?: return null
        return try {
            val datos = Base64.decode(guardada, Base64.NO_WRAP)
            val cifrador = Cipher.getInstance(CIFRADO)
            cifrador.init(Cipher.DECRYPT_MODE, llave(), GCMParameterSpec(128, datos, 0, IV))
            String(cifrador.doFinal(datos, IV, datos.size - IV), Charsets.UTF_8)
        } catch (e: Exception) {
            null // La llave del Keystore ya no existe: hay que volver a escribirla.
        }
    }

    private fun cifrar(nombre: String, v: String?) {
        if (v.isNullOrBlank()) {
            prefs.edit().remove(nombre).apply()
            return
        }
        val cifrador = Cipher.getInstance(CIFRADO)
        cifrador.init(Cipher.ENCRYPT_MODE, llave())
        val datos = cifrador.iv + cifrador.doFinal(v.toByteArray())
        prefs.edit().putString(nombre, Base64.encodeToString(datos, Base64.NO_WRAP)).apply()
    }

    private fun llave(): SecretKey {
        val almacen = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (almacen.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generador = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generador.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return generador.generateKey()
    }

    private companion object {
        const val ALIAS = "piloto_api"
        const val CIFRADO = "AES/GCM/NoPadding"
        const val IV = 12
    }
}

enum class Plan(val etiqueta: String, val detalle: String) {
    GRATIS("Gratis", "Sin pagar"),
    STANDARD("Standard", "Plan móvil"),
    PRO("Pro", "Todo"),
}

/** Modo de consumo: cada uno es un modelo de Claude. Precios de la API en USD por millón de tokens. */
enum class Modo(
    val etiqueta: String, val nombreModelo: String, val modelo: String, val alias: String, val esfuerzo: String,
    private val entrada: Double, private val salida: Double,
    private val escrituraCache: Double, private val lecturaCache: Double,
) {
    BAJO("Bajo", "Haiku 5.5", "claude-haiku-5-5", "haiku", "medium", 0.10, 0.50, 0.125, 0.01),
    MEDIO("Medio", "Sonnet 5.6", "claude-sonnet-5-6", "sonnet", "medium", 2.0, 10.0, 2.5, 0.10),
    ALTO("Alto", "Opus 5.6", "claude-opus-5-6", "opus", "high", 4.0, 20.0, 5.0, 0.20);

    fun coste(entradaTok: Long, salidaTok: Long, escritura: Long, lectura: Long): Double =
        (entradaTok * entrada + salidaTok * salida + escritura * escrituraCache + lectura * lecturaCache) / 1e6
}
