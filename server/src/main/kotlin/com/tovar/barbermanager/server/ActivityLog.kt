package com.tovar.barbermanager.server

import io.ktor.http.HttpMethod
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.hooks.ResponseSent
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.util.AttributeKey
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Registro único de actividad del sistema (docs/logs/registro_completo.txt).
 * Formato: timestamp|módulo|componente|evento|resultado|detalle
 * Lo escribe el servidor con cada petición HTTP (descrita como acción en español, con el usuario)
 * y con los eventos que envía la app (sesión, pantallas, altas/cambios/bajas y pruebas de interfaz).
 */
object ActivityLog {
    const val NOMBRE_ARCHIVO = "registro_completo.txt"

    private val formatoHora = DateTimeFormatter
        .ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'")
        .withZone(ZoneOffset.UTC)
    private val lock = Any()

    @Volatile
    private var archivo: File = resolverArchivo()

    fun usarArchivo(destino: File) {
        archivo = destino
    }

    fun archivoActual(): File = archivo

    /** Quita el separador y los saltos de línea para que cada evento sea una sola línea de 6 campos. */
    fun limpiar(valor: String, max: Int = 200): String =
        valor.replace('|', '/').replace('\r', ' ').replace('\n', ' ').trim().take(max)

    fun formatearLinea(
        ahora: Instant,
        modulo: String,
        componente: String,
        evento: String,
        resultado: String,
        detalle: String
    ): String = listOf(
        formatoHora.format(ahora),
        limpiar(modulo, 30),
        limpiar(componente, 40),
        limpiar(evento),
        limpiar(resultado, 10),
        limpiar(detalle)
    ).joinToString("|")

    fun registrar(
        modulo: String,
        componente: String,
        evento: String,
        resultado: String = "OK",
        detalle: String = ""
    ) {
        val linea = formatearLinea(Instant.now(), modulo, componente, evento, resultado, detalle)
        try {
            synchronized(lock) {
                archivo.parentFile?.mkdirs()
                archivo.appendText(linea + "\n", Charsets.UTF_8)
            }
        } catch (error: Exception) {
            System.err.println("No se pudo escribir el registro: ${error.message}")
        }
    }

    private fun resolverArchivo(): File {
        System.getenv("LOG_FILE")?.takeIf { it.isNotBlank() }?.let { return File(it) }
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            val logs = File(dir, "docs/logs")
            if (logs.isDirectory) return File(logs, NOMBRE_ARCHIVO)
            dir = dir.parentFile
        }
        return File(NOMBRE_ARCHIVO)
    }
}

private val InicioPeticion = AttributeKey<Long>("registro.inicio")
private val UsuarioPeticion = AttributeKey<String>("registro.usuario")
private val AccionPeticion = AttributeKey<String>("registro.accion")
private val MotivoError = AttributeKey<String>("registro.motivo")

/** Indica qué usuario (correo) hizo la petición, para que el registro diga "(usuario: ...)". */
fun ApplicationCall.identificarUsuario(correo: String) = attributes.put(UsuarioPeticion, correo)

/** Describe en español lo que hizo la petición cuando salió bien (por ejemplo "Se agregó la cita #5 ..."). */
fun ApplicationCall.registrarAccion(texto: String) = attributes.put(AccionPeticion, texto)

/** Guarda el motivo del rechazo para que aparezca en el detalle del registro. */
fun ApplicationCall.registrarMotivo(texto: String) = attributes.put(MotivoError, texto)

/** Textos en español de cada ruta: lo que pasó si salió bien y lo que pasó si falló. */
object DescripcionPeticiones {
    class Textos(val exito: String, val fallo: String)

    private val numero = Regex("/\\d+(?=/|$)")

    /** Cambia los ids numéricos por {id} para comparar rutas. */
    fun normalizar(ruta: String): String = numero.replace(ruta, "/{id}")

    private val conocidas: Map<String, Textos> = mapOf(
        "POST /api/auth/registro" to Textos("Se registró una cuenta nueva", "No se pudo registrar la cuenta"),
        "POST /api/auth/login" to Textos("Inició sesión un usuario", "Intento fallido de inicio de sesión"),
        "POST /api/auth/recuperar" to Textos("Se solicitó un código para recuperar la contraseña", "No se pudo solicitar el código de recuperación"),
        "POST /api/auth/restablecer" to Textos("Se restableció la contraseña con un código de recuperación", "No se pudo restablecer la contraseña"),
        "POST /api/dispositivos" to Textos("Se registró un dispositivo para recibir notificaciones", "No se pudo registrar el dispositivo"),
        "POST /api/dispositivos/baja" to Textos("Se dio de baja un dispositivo de notificaciones", "No se pudo dar de baja el dispositivo"),
        "GET /api/notificaciones" to Textos("Se consultaron las notificaciones", "No se pudieron consultar las notificaciones"),
        "GET /api/servicios" to Textos("Se consultó el catálogo de servicios", "No se pudo consultar el catálogo de servicios"),
        "GET /api/barberos" to Textos("Se consultó la lista de barberos", "No se pudo consultar la lista de barberos"),
        "GET /api/barberos/{id}/disponibilidad" to Textos("Se consultó la disponibilidad de un barbero", "No se pudo consultar la disponibilidad del barbero"),
        "GET /api/citas" to Textos("Se consultaron las citas", "No se pudieron consultar las citas"),
        "POST /api/citas" to Textos("Se agregó una cita", "No se pudo agregar la cita"),
        "PATCH /api/citas/{id}/estado" to Textos("Se cambió el estado de una cita", "No se pudo cambiar el estado de la cita"),
        "PATCH /api/citas/{id}/reprogramar" to Textos("Se reprogramó una cita", "No se pudo reprogramar la cita"),
        "GET /api/usuarios/perfil" to Textos("Se consultó el perfil", "No se pudo consultar el perfil"),
        "PATCH /api/usuarios/perfil" to Textos("Se actualizó el perfil", "No se pudo actualizar el perfil"),
        "PATCH /api/usuarios/perfil/contrasena" to Textos("Se cambió la contraseña", "No se pudo cambiar la contraseña"),
        "GET /api/usuarios/perfil/historial" to Textos("Se consultó el historial de servicios", "No se pudo consultar el historial de servicios")
    )

    fun describir(metodo: String, ruta: String): Textos =
        conocidas["$metodo ${normalizar(ruta)}"]
            ?: Textos("Se atendió una petición $metodo $ruta", "Falló una petición $metodo $ruta")

    /** Frase final del evento: la acción (o su fallo) más "(usuario: correo)" cuando se sabe quién fue. */
    fun evento(textos: Textos, exito: Boolean, accion: String?, usuario: String?): String {
        val base = if (exito) (accion ?: textos.exito) else textos.fallo
        return if (usuario.isNullOrBlank()) base else "$base (usuario: $usuario)"
    }
}

/** Registra cada petición HTTP como una acción en español; nunca guarda cuerpos ni contraseñas. */
val RegistroActividad = createApplicationPlugin(name = "RegistroActividad") {
    onCall { call -> call.attributes.put(InicioPeticion, System.nanoTime()) }
    on(ResponseSent) { call ->
        val ruta = call.request.path()
        val metodo = call.request.httpMethod
        if (ruta == "/api/registro" || metodo == HttpMethod.Options) return@on
        val inicio = call.attributes.getOrNull(InicioPeticion)
        val ms = if (inicio == null) 0.0 else (System.nanoTime() - inicio) / 1_000_000.0
        val codigo = call.response.status()?.value ?: 200
        val exito = codigo < 400
        val textos = DescripcionPeticiones.describir(metodo.value, ruta)
        val tecnico = String.format(Locale.ROOT, "HTTP %d, %.1f ms", codigo, ms)
        val motivo = if (exito) null else call.attributes.getOrNull(MotivoError)
        ActivityLog.registrar(
            modulo = "servidor",
            componente = "API",
            evento = DescripcionPeticiones.evento(
                textos, exito,
                call.attributes.getOrNull(AccionPeticion),
                call.attributes.getOrNull(UsuarioPeticion)
            ),
            resultado = if (exito) "OK" else "ERROR",
            detalle = if (motivo == null) tecnico else "$motivo ($tecnico)"
        )
    }
}
