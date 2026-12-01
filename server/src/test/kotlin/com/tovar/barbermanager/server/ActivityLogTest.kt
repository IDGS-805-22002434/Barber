package com.tovar.barbermanager.server

import java.io.File
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ActivityLogTest {

    @Test
    fun `limpiar quita el separador y los saltos de linea`() {
        assertEquals("a/b c d", ActivityLog.limpiar("a|b\nc\rd"))
    }

    @Test
    fun `la linea tiene seis campos con marca de tiempo UTC`() {
        val linea = ActivityLog.formatearLinea(
            Instant.parse("2026-11-26T20:46:40.939Z"),
            "servidor", "API", "GET /api/servicios", "OK", "HTTP 200, 3.0 ms"
        )
        assertEquals("2026-11-26T20:46:40.939Z|servidor|API|GET /api/servicios|OK|HTTP 200, 3.0 ms", linea)
        assertEquals(6, linea.split("|").size)
    }

    @Test
    fun `registrar agrega una linea al archivo configurado`() {
        val temporal = File.createTempFile("registro", ".txt")
        temporal.deleteOnExit()
        val anterior = ActivityLog.archivoActual()
        try {
            ActivityLog.usarArchivo(temporal)
            ActivityLog.registrar("app", "SESION", "login admin@barbermanager.mx", "OK", "")
            val lineas = temporal.readLines()
            assertEquals(1, lineas.size)
            assertTrue(lineas[0].contains("|app|SESION|login admin@barbermanager.mx|OK|"))
        } finally {
            ActivityLog.usarArchivo(anterior)
        }
    }

    @Test
    fun `las rutas con id se describen como acciones en espanol`() {
        val textos = DescripcionPeticiones.describir("PATCH", "/api/citas/17/estado")
        assertEquals("Se cambió el estado de una cita", textos.exito)
        assertEquals("No se pudo cambiar el estado de la cita", textos.fallo)
        assertEquals(
            "Se consultó la disponibilidad de un barbero",
            DescripcionPeticiones.describir("GET", "/api/barberos/3/disponibilidad").exito
        )
    }

    @Test
    fun `una ruta desconocida usa un texto generico en espanol`() {
        assertEquals(
            "Se atendió una petición GET /api/otra",
            DescripcionPeticiones.describir("GET", "/api/otra").exito
        )
    }

    @Test
    fun `el evento incluye al usuario y la accion concreta cuando existe`() {
        val textos = DescripcionPeticiones.describir("POST", "/api/citas")
        assertEquals(
            "Se agregó la cita #5 de Corte con Luis para el 2026-12-01 a las 10:00 (usuario: cliente@correo.com)",
            DescripcionPeticiones.evento(
                textos, true, "Se agregó la cita #5 de Corte con Luis para el 2026-12-01 a las 10:00", "cliente@correo.com"
            )
        )
        assertEquals(
            "No se pudo agregar la cita (usuario: cliente@correo.com)",
            DescripcionPeticiones.evento(textos, false, "ignorada", "cliente@correo.com")
        )
        assertEquals("Se agregó una cita", DescripcionPeticiones.evento(textos, true, null, null))
    }
}
