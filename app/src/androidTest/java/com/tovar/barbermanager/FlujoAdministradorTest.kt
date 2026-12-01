package com.tovar.barbermanager

import android.content.Context
import android.view.View
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.closeSoftKeyboard
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tovar.barbermanager.data.ActivityLogger
import com.tovar.barbermanager.data.SessionManager
import com.tovar.barbermanager.data.local.AppDatabase
import com.tovar.barbermanager.ui.login.LoginActivity
import kotlinx.coroutines.runBlocking
import org.hamcrest.Matcher
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith

/** Envía al registro único (servidor) el inicio y el resultado de cada prueba de interfaz. */
class RegistroPruebaRule : TestWatcher() {
    private var inicio = 0L

    override fun starting(description: Description) {
        inicio = System.currentTimeMillis()
        enviar(description, "INFO", "Inició la prueba de interfaz")
    }

    override fun succeeded(description: Description) = enviar(description, "PASS", duracion())

    override fun failed(error: Throwable, description: Description) =
        enviar(description, "FAIL", "${error.message.orEmpty().take(120)} (${duracion()})")

    private fun duracion() = "${System.currentTimeMillis() - inicio} ms"

    private fun enviar(description: Description, resultado: String, detalle: String) = runBlocking {
        ActivityLogger.logAndWait(
            "PRUEBA_UI",
            "Prueba de interfaz: ${description.methodName.orEmpty().replace('_', ' ')}",
            resultado,
            detalle
        )
    }
}

/**
 * Prueba de interfaz en el emulador: inicia sesión como administrador, agrega una especialidad
 * y cierra sesión. Al terminar (pase o falle) la sesión siempre queda cerrada.
 * Requiere el servidor encendido para que las acciones queden en docs/logs/registro_completo.txt.
 */
@RunWith(AndroidJUnit4::class)
class FlujoAdministradorTest {

    @get:Rule(order = 0)
    val registro = RegistroPruebaRule()

    @get:Rule(order = 1)
    val actividad = ActivityScenarioRule(LoginActivity::class.java)

    private val contexto: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun admin_inicia_sesion_agrega_especialidad_y_cierra_sesion() {
        if (visible(withId(R.id.logout_button))) cerrarSesion()
        esperar(withId(R.id.login_button))

        onView(withId(R.id.email_input)).perform(replaceText(ADMIN_EMAIL), closeSoftKeyboard())
        onView(withId(R.id.password_input)).perform(replaceText(ADMIN_PASSWORD), closeSoftKeyboard())
        onView(withId(R.id.login_button)).perform(click())
        esperar(withId(R.id.logout_button))

        onView(withText(R.string.qa_specialties)).perform(scrollTo(), click())
        esperar(withId(R.id.add_specialty_fab))
        onView(withId(R.id.add_specialty_fab)).perform(click())

        val nombre = "Prueba UI " + (System.currentTimeMillis() % 100000)
        esperar(withId(R.id.name_input))
        onView(withId(R.id.name_input)).perform(replaceText(nombre))
        onView(withText(R.string.specialty_save)).perform(click())

        val guardada = esperarCondicion {
            runBlocking { AppDatabase.getInstance(contexto).specialtyDao().getAll() }
                .any { it.name == nombre }
        }
        assertTrue("La especialidad '$nombre' debe quedar guardada", guardada)

        onView(withId(R.id.back_button)).perform(click())
        esperar(withId(R.id.logout_button))
        cerrarSesion()
    }

    @After
    fun cerrarSesionAlTerminar() {
        if (visible(withId(R.id.logout_button))) runCatching { cerrarSesion() }
        val cerrada = visible(withId(R.id.login_button))
        runBlocking {
            ActivityLogger.logAndWait(
                "PRUEBA_UI",
                "Se cerró la sesión al terminar la prueba de interfaz",
                if (cerrada) "OK" else "ERROR"
            )
        }
        SessionManager(contexto).clear()
        assertTrue("La sesión debe quedar cerrada al terminar la prueba", cerrada)
    }

    private fun cerrarSesion() {
        onView(withId(R.id.logout_button)).perform(click())
        esperar(withId(android.R.id.button1), 5_000)
        onView(withId(android.R.id.button1)).perform(click())
        esperar(withId(R.id.login_button))
    }

    private fun visible(vista: Matcher<View>): Boolean = try {
        onView(vista).check(matches(isDisplayed()))
        true
    } catch (_: Throwable) {
        false
    }

    private fun esperar(vista: Matcher<View>, timeoutMs: Long = 20_000) {
        val limite = System.currentTimeMillis() + timeoutMs
        var ultimo: Throwable? = null
        while (System.currentTimeMillis() < limite) {
            try {
                onView(vista).check(matches(isDisplayed()))
                return
            } catch (error: Throwable) {
                ultimo = error
                Thread.sleep(250)
            }
        }
        throw AssertionError("No apareció la vista esperada en $timeoutMs ms", ultimo)
    }

    private fun esperarCondicion(timeoutMs: Long = 10_000, condicion: () -> Boolean): Boolean {
        val limite = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < limite) {
            if (condicion()) return true
            Thread.sleep(250)
        }
        return false
    }

    private companion object {
        const val ADMIN_EMAIL = "admin@barbermanager.mx"
        const val ADMIN_PASSWORD = "Admin123!"
    }
}
