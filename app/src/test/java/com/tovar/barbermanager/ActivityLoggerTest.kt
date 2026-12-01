package com.tovar.barbermanager

import com.tovar.barbermanager.data.ActivityLogger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ActivityLoggerTest {

    private val admin = "admin@barbermanager.mx"

    @Test
    fun `un INSERT de Room se describe como una acción en español con el usuario`() {
        val sql = "INSERT OR ABORT INTO `specialties` (`id`,`name`) VALUES (nullif(?, 0),?)"
        assertEquals(
            "Se agregó una especialidad (usuario: admin@barbermanager.mx)",
            ActivityLogger.describirEscritura(sql, admin)
        )
    }

    @Test
    fun `un UPDATE y un DELETE se describen sin guardar valores`() {
        assertEquals(
            "Se actualizó una especialidad (usuario: admin@barbermanager.mx)",
            ActivityLogger.describirEscritura("UPDATE OR ABORT `specialties` SET `name` = ? WHERE `id` = ?", admin)
        )
        assertEquals(
            "Se eliminó un servicio (usuario: admin@barbermanager.mx)",
            ActivityLogger.describirEscritura("DELETE FROM `services` WHERE id = ?", admin)
        )
    }

    @Test
    fun `el articulo concuerda con el genero de la tabla`() {
        assertEquals(
            "Se agregó una cita (usuario: cliente@correo.com)",
            ActivityLogger.describirEscritura("INSERT INTO `appointments` (`id`) VALUES (?)", "cliente@correo.com")
        )
        assertEquals(
            "Se agregó un barbero (usuario: cliente@correo.com)",
            ActivityLogger.describirEscritura("INSERT INTO `barbers` (`id`) VALUES (?)", "cliente@correo.com")
        )
    }

    @Test
    fun `sin sesion iniciada el usuario es el sistema`() {
        assertEquals(
            "Se agregó un servicio (usuario: sistema)",
            ActivityLogger.describirEscritura("INSERT INTO `services` (`id`) VALUES (?)", null)
        )
        assertEquals("(usuario: sistema)", ActivityLogger.etiquetaUsuario("  "))
    }

    @Test
    fun `las lecturas y las tablas internas de Room no se registran`() {
        assertNull(ActivityLogger.describirEscritura("SELECT * FROM specialties", admin))
        assertNull(
            ActivityLogger.describirEscritura(
                "INSERT OR REPLACE INTO room_table_modification_log VALUES(?, ?)", admin
            )
        )
    }

    @Test
    fun `las pantallas se nombran en español`() {
        assertEquals("Especialidades", ActivityLogger.nombrePantalla("specialtiesFragment"))
        assertEquals("pantallaNueva", ActivityLogger.nombrePantalla("pantallaNueva"))
    }
}
