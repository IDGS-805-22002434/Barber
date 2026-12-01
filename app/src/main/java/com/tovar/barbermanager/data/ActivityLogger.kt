package com.tovar.barbermanager.data

import com.tovar.barbermanager.data.remote.ApiClient
import com.tovar.barbermanager.data.remote.RegistroLogRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Envía los eventos de la app al servidor, que los escribe en el registro único
 * (docs/logs/registro_completo.txt). Es "disparar y olvidar": si no hay servidor la app
 * sigue funcionando igual. Nunca se envían contraseñas ni datos personales de la BD.
 */
object ActivityLogger {

    private class Evento(
        val componente: String,
        val evento: String,
        val resultado: String,
        val detalle: String,
        val listo: CompletableDeferred<Unit>? = null
    )

    private val cola = Channel<Evento>(Channel.UNLIMITED)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        // Un solo consumidor: los eventos llegan al servidor en el mismo orden en que ocurrieron.
        scope.launch {
            for (item in cola) {
                enviar(item)
                item.listo?.complete(Unit)
            }
        }
    }

    fun log(componente: String, evento: String, resultado: String = "OK", detalle: String = "") {
        cola.trySend(Evento(componente, evento, resultado, detalle))
    }

    /** Igual que [log], pero espera a que el servidor lo reciba (lo usan las pruebas de interfaz). */
    suspend fun logAndWait(componente: String, evento: String, resultado: String = "OK", detalle: String = "") {
        val listo = CompletableDeferred<Unit>()
        cola.trySend(Evento(componente, evento, resultado, detalle, listo))
        withTimeoutOrNull(8_000) { listo.await() }
    }

    private suspend fun enviar(item: Evento) {
        try {
            ApiClient.call {
                ApiClient.service().registrarLog(
                    RegistroLogRequest(item.componente, item.evento, item.resultado, item.detalle)
                )
            }
        } catch (_: Exception) {
            // Sin conexión con el servidor no se registra; la app no debe fallar por eso.
        }
    }

    private val insertRegex = Regex("""^\s*INSERT\b.*?\bINTO\s+[`"]?(\w+)""", RegexOption.IGNORE_CASE)
    private val updateRegex = Regex("""^\s*UPDATE\b(?:\s+OR\s+\w+)?\s+[`"]?(\w+)""", RegexOption.IGNORE_CASE)
    private val deleteRegex = Regex("""^\s*DELETE\s+FROM\s+[`"]?(\w+)""", RegexOption.IGNORE_CASE)

    /** Nombre en español de lo que guarda cada tabla y su género, para decir "un servicio" / "una cita". */
    private class Entidad(val nombre: String, val femenino: Boolean) {
        val articulo: String get() = if (femenino) "una" else "un"
    }

    private val entidades = mapOf(
        "appointments" to Entidad("cita", true),
        "appointment_changes" to Entidad("cambio de cita", false),
        "appointment_history" to Entidad("registro del historial de citas", false),
        "app_notifications" to Entidad("notificación", true),
        "barbers" to Entidad("barbero", false),
        "barber_blocked_slots" to Entidad("horario bloqueado de un barbero", false),
        "barber_schedules" to Entidad("horario de un barbero", false),
        "barber_specialties" to Entidad("especialidad asignada a un barbero", true),
        "blocked_slots" to Entidad("horario bloqueado", false),
        "coupons" to Entidad("cupón", false),
        "coupon_redemptions" to Entidad("canje de cupón", false),
        "device_registrations" to Entidad("dispositivo registrado", false),
        "promotions" to Entidad("promoción", true),
        "services" to Entidad("servicio", false),
        "specialties" to Entidad("especialidad", true),
        "users" to Entidad("cuenta de usuario", true)
    )

    /**
     * Resume una sentencia SQL de escritura como una acción en español, por ejemplo
     * "Se agregó una especialidad (usuario: admin@barbermanager.mx)".
     * Devuelve null para lecturas y para tablas internas de Room/SQLite. No guarda valores.
     */
    fun describirEscritura(sql: String, usuario: String?): String? {
        val (operacion, tabla) = insertRegex.find(sql)?.let { "INSERT" to it.groupValues[1] }
            ?: updateRegex.find(sql)?.let { "UPDATE" to it.groupValues[1] }
            ?: deleteRegex.find(sql)?.let { "DELETE" to it.groupValues[1] }
            ?: return null
        val interna = tabla.startsWith("room_", ignoreCase = true) ||
            tabla.startsWith("sqlite_", ignoreCase = true) ||
            tabla.startsWith("android_", ignoreCase = true)
        if (interna) return null
        val entidad = entidades[tabla.lowercase()] ?: Entidad(tabla.replace('_', ' '), false)
        val verbo = when (operacion) {
            "INSERT" -> "agregó"
            "UPDATE" -> "actualizó"
            else -> "eliminó"
        }
        return "Se $verbo ${entidad.articulo} ${entidad.nombre} ${etiquetaUsuario(usuario)}"
    }

    /** "(usuario: correo)"; si nadie ha iniciado sesión (datos iniciales, por ejemplo) dice "sistema". */
    fun etiquetaUsuario(usuario: String?): String =
        "(usuario: ${usuario?.takeIf { it.isNotBlank() } ?: "sistema"})"

    private val pantallas = mapOf(
        "homeFragment" to "Inicio",
        "servicesFragment" to "Servicios",
        "serviceFormFragment" to "Formulario de servicio",
        "barbersFragment" to "Barberos",
        "barberFormFragment" to "Formulario de barbero",
        "scheduleFragment" to "Horario del barbero",
        "schedulesFragment" to "Horarios",
        "appointmentsFragment" to "Citas",
        "bookingFragment" to "Agendar cita",
        "receiptFragment" to "Comprobante de la cita",
        "specialtiesFragment" to "Especialidades",
        "promotionsFragment" to "Promociones",
        "promotionFormFragment" to "Formulario de promoción",
        "couponUsageFragment" to "Uso de cupones",
        "notificationsFragment" to "Notificaciones",
        "profileFragment" to "Perfil"
    )

    /** Nombre en español de una pantalla a partir del id de su destino de navegación. */
    fun nombrePantalla(destino: String): String = pantallas[destino] ?: destino
}
