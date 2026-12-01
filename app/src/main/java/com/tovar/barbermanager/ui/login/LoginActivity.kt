package com.tovar.barbermanager.ui.login

import com.tovar.barbermanager.data.ActivityLogger
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.util.Patterns
import android.view.inputmethod.EditorInfo
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.tovar.barbermanager.R
import com.tovar.barbermanager.data.AuthRepository
import com.tovar.barbermanager.data.LoginResult
import com.tovar.barbermanager.data.PasswordRecovery
import com.tovar.barbermanager.data.PasswordResetPolicy
import com.tovar.barbermanager.data.RecoveryRequest
import com.tovar.barbermanager.data.RegisterResult
import com.tovar.barbermanager.data.ResetResult
import com.tovar.barbermanager.data.SessionManager
import com.tovar.barbermanager.data.local.AppDatabase
import com.tovar.barbermanager.databinding.ActivityLoginBinding
import com.tovar.barbermanager.databinding.DialogForgotPasswordBinding
import com.tovar.barbermanager.databinding.DialogRegisterBinding
import com.tovar.barbermanager.databinding.DialogResetPasswordBinding
import com.tovar.barbermanager.ui.home.HomeActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max

class LoginActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLoginBinding
    private lateinit var session: SessionManager
    private lateinit var authRepository: AuthRepository
    private lateinit var recovery: PasswordRecovery

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        session = SessionManager(this)
        session.restoreApiSession()

        // Solo se omite el login si se eligió "Recordarme" en una sesión autenticada.
        if (session.isLoggedIn) {
            openHome(session.userEmail)
            return
        }
        // Evita conservar un rol de una sesión anterior que no se quiso recordar.
        session.clear()

        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT))
        binding = ActivityLoginBinding.inflate(layoutInflater)
        setContentView(binding.root)
        authRepository = AuthRepository(AppDatabase.getInstance(applicationContext).userDao())
        recovery = PasswordRecovery(applicationContext, authRepository)

        applyInsets()
        setupListeners()
        initializeLocalAccounts()
    }

    private fun initializeLocalAccounts() {
        setLoading(true)
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { authRepository.ensureDefaultAdmin() }
            } catch (_: Exception) {
                showMessage(R.string.error_database)
            } finally {
                if (!isFinishing) setLoading(false)
            }
        }
    }

    private fun applyInsets() {
        val headerBaseTop = binding.loginHeader.paddingTop
        ViewCompat.setOnApplyWindowInsetsListener(binding.loginRoot) { root, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            binding.loginHeader.updatePadding(top = headerBaseTop + bars.top)
            root.updatePadding(
                left = bars.left,
                right = bars.right,
                bottom = max(bars.bottom, ime.bottom)
            )
            insets
        }
    }

    private fun setupListeners() {
        binding.emailInput.doAfterTextChanged { binding.emailLayout.error = null }
        binding.passwordInput.doAfterTextChanged { binding.passwordLayout.error = null }

        binding.passwordInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                attemptLogin()
                true
            } else {
                false
            }
        }

        binding.loginButton.setOnClickListener { attemptLogin() }
        binding.forgotLink.setOnClickListener { showForgotPasswordDialog() }
        binding.googleButton.setOnClickListener { showMessage(R.string.msg_google_soon) }
        binding.registerLink.setOnClickListener { showRegisterDialog() }
    }

    private fun attemptLogin() {
        val email = binding.emailInput.text?.toString()?.trim().orEmpty()
        val password = binding.passwordInput.text?.toString().orEmpty()

        binding.emailLayout.error = emailError(email)
        binding.passwordLayout.error = passwordError(password)
        when {
            binding.emailLayout.error != null -> {
                binding.emailInput.requestFocus()
                return
            }
            binding.passwordLayout.error != null -> {
                binding.passwordInput.requestFocus()
                return
            }
        }

        hideKeyboard()
        setLoading(true)
        lifecycleScope.launch {
            try {
                when (val result = withContext(Dispatchers.IO) {
                    authRepository.authenticate(email, password)
                }) {
                    is LoginResult.Success -> {
                        session.saveSession(result.user, binding.rememberCheck.isChecked, result.token)
                        ActivityLogger.log("SESION", "Inició sesión el usuario ${result.user.email}")
                        openHome(result.user.email)
                    }
                    LoginResult.InvalidCredentials -> {
                        ActivityLogger.log("SESION", "Intento fallido de inicio de sesión del usuario $email", "ERROR", "Credenciales inválidas")
                        setLoading(false)
                        showMessage(R.string.error_login_invalid)
                    }
                    LoginResult.InactiveAccount -> {
                        setLoading(false)
                        showMessage(R.string.error_account_inactive)
                    }
                }
            } catch (error: Exception) {
                setLoading(false)
                showMessage(error.message ?: getString(R.string.error_database))
            }
        }
    }

    private fun showRegisterDialog() {
        val dialogBinding = DialogRegisterBinding.inflate(layoutInflater)
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.register_title)
            .setMessage(R.string.register_message)
            .setView(dialogBinding.root)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.register_button, null)
            .create()

        dialogBinding.registerNameInput.doAfterTextChanged {
            dialogBinding.registerNameLayout.error = null
        }
        dialogBinding.registerEmailInput.doAfterTextChanged {
            dialogBinding.registerEmailLayout.error = null
        }
        dialogBinding.registerPasswordInput.doAfterTextChanged {
            dialogBinding.registerPasswordLayout.error = null
            dialogBinding.registerConfirmPasswordLayout.error = null
        }
        dialogBinding.registerConfirmPasswordInput.doAfterTextChanged {
            dialogBinding.registerConfirmPasswordLayout.error = null
        }

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val fullName = dialogBinding.registerNameInput.text?.toString()?.trim().orEmpty()
                val email = dialogBinding.registerEmailInput.text?.toString()?.trim().orEmpty()
                val password = dialogBinding.registerPasswordInput.text?.toString().orEmpty()
                val confirmation = dialogBinding.registerConfirmPasswordInput.text?.toString().orEmpty()

                dialogBinding.registerNameLayout.error = if (fullName.isBlank()) {
                    getString(R.string.error_register_name)
                } else null
                dialogBinding.registerEmailLayout.error = emailError(email)
                dialogBinding.registerPasswordLayout.error = passwordError(password)
                dialogBinding.registerConfirmPasswordLayout.error = when {
                    confirmation.isEmpty() -> getString(R.string.error_password_empty)
                    confirmation != password -> getString(R.string.error_password_mismatch)
                    else -> null
                }

                if (dialogBinding.registerNameLayout.error != null ||
                    dialogBinding.registerEmailLayout.error != null ||
                    dialogBinding.registerPasswordLayout.error != null ||
                    dialogBinding.registerConfirmPasswordLayout.error != null
                ) return@setOnClickListener

                dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
                lifecycleScope.launch {
                    val result = try {
                        withContext(Dispatchers.IO) {
                            authRepository.registerClient(fullName, email, password)
                        }
                    } catch (_: Exception) {
                        RegisterResult.Failed()
                    }

                    if (isFinishing) return@launch
                    when (result) {
                        RegisterResult.Created -> {
                            dialog.dismiss()
                            binding.emailInput.setText(email.lowercase())
                            binding.passwordInput.setText("")
                            showMessage(R.string.register_success)
                        }
                        RegisterResult.EmailAlreadyExists -> {
                            dialogBinding.registerEmailLayout.error = getString(R.string.error_email_exists)
                            dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true
                        }
                        is RegisterResult.Failed -> {
                            showMessage(result.message ?: getString(R.string.error_database))
                            dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true
                        }
                    }
                }
            }
        }
        dialog.show()
    }

    private fun showForgotPasswordDialog() {
        val dialogBinding = DialogForgotPasswordBinding.inflate(layoutInflater)
        dialogBinding.forgotEmailInput.setText(binding.emailInput.text)
        dialogBinding.forgotEmailInput.doAfterTextChanged {
            dialogBinding.forgotEmailLayout.error = null
        }

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.forgot_title)
            .setMessage(R.string.forgot_message)
            .setView(dialogBinding.root)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.forgot_send, null)
            .create()

        dialog.setOnShowListener {
            val positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            positive.setOnClickListener {
                val email = dialogBinding.forgotEmailInput.text?.toString()?.trim().orEmpty()
                val error = emailError(email)
                if (error != null) {
                    dialogBinding.forgotEmailLayout.error = error
                    return@setOnClickListener
                }
                positive.isEnabled = false
                lifecycleScope.launch {
                    val result = try {
                        withContext(Dispatchers.IO) { recovery.request(email) }
                    } catch (error: Exception) {
                        RecoveryRequest.Failed(error.message ?: getString(R.string.error_database))
                    }
                    if (isFinishing) return@launch
                    positive.isEnabled = true
                    when (result) {
                        RecoveryRequest.SentByServer -> {
                            dialog.dismiss()
                            showResetPasswordDialog(email, null)
                        }
                        is RecoveryRequest.SentLocally -> {
                            dialog.dismiss()
                            showResetPasswordDialog(email, result.code)
                        }
                        RecoveryRequest.AccountNotFound ->
                            dialogBinding.forgotEmailLayout.error =
                                getString(R.string.recovery_account_not_found)
                        is RecoveryRequest.Failed -> showMessage(result.message)
                    }
                }
            }
        }
        dialog.show()
    }

    /** Segundo paso de RF01.03: código recibido + contraseña nueva. */
    private fun showResetPasswordDialog(email: String, fallbackCode: String?) {
        val dialogBinding = DialogResetPasswordBinding.inflate(layoutInflater)
        dialogBinding.resetFallbackText.isVisible = fallbackCode != null
        if (fallbackCode != null) {
            dialogBinding.resetFallbackText.text =
                getString(R.string.recovery_fallback_code, fallbackCode)
        }
        dialogBinding.resetCodeInput.doAfterTextChanged { dialogBinding.resetCodeLayout.error = null }
        dialogBinding.resetPasswordInput.doAfterTextChanged {
            dialogBinding.resetPasswordLayout.error = null
            dialogBinding.resetConfirmLayout.error = null
        }
        dialogBinding.resetConfirmInput.doAfterTextChanged { dialogBinding.resetConfirmLayout.error = null }

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.recovery_reset_title)
            .setMessage(getString(R.string.recovery_reset_message, email))
            .setView(dialogBinding.root)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.recovery_reset_button, null)
            .create()

        dialog.setOnShowListener {
            val positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            positive.setOnClickListener {
                val code = dialogBinding.resetCodeInput.text?.toString()?.trim().orEmpty()
                val password = dialogBinding.resetPasswordInput.text?.toString().orEmpty()
                val confirmation = dialogBinding.resetConfirmInput.text?.toString().orEmpty()

                dialogBinding.resetCodeLayout.error =
                    if (PasswordResetPolicy.isWellFormed(code)) null
                    else getString(R.string.recovery_code_invalid)
                dialogBinding.resetPasswordLayout.error = passwordError(password)
                dialogBinding.resetConfirmLayout.error = when {
                    confirmation.isEmpty() -> getString(R.string.error_password_empty)
                    confirmation != password -> getString(R.string.error_password_mismatch)
                    else -> null
                }
                if (dialogBinding.resetCodeLayout.error != null ||
                    dialogBinding.resetPasswordLayout.error != null ||
                    dialogBinding.resetConfirmLayout.error != null
                ) return@setOnClickListener

                positive.isEnabled = false
                lifecycleScope.launch {
                    val result = try {
                        withContext(Dispatchers.IO) { recovery.reset(email, code, password) }
                    } catch (error: Exception) {
                        ResetResult.Failed(error.message ?: getString(R.string.error_database))
                    }
                    if (isFinishing) return@launch
                    when (result) {
                        ResetResult.Success -> {
                            dialog.dismiss()
                            binding.emailInput.setText(email.lowercase())
                            binding.passwordInput.setText("")
                            showMessage(R.string.recovery_success)
                        }
                        ResetResult.InvalidCode -> {
                            dialogBinding.resetCodeLayout.error = getString(R.string.recovery_code_wrong)
                            positive.isEnabled = true
                        }
                        ResetResult.Expired -> {
                            dialog.dismiss()
                            showMessage(R.string.recovery_code_expired)
                        }
                        ResetResult.TooManyAttempts -> {
                            dialog.dismiss()
                            showMessage(R.string.recovery_too_many)
                        }
                        is ResetResult.Failed -> {
                            showMessage(result.message)
                            positive.isEnabled = true
                        }
                    }
                }
            }
        }
        dialog.show()
    }

    private fun emailError(email: String): String? = when {
        email.isEmpty() -> getString(R.string.error_email_empty)
        !Patterns.EMAIL_ADDRESS.matcher(email).matches() -> getString(R.string.error_email_invalid)
        else -> null
    }

    private fun passwordError(password: String): String? = when {
        password.isEmpty() -> getString(R.string.error_password_empty)
        password.length < MIN_PASSWORD_LENGTH ->
            getString(R.string.error_password_short, MIN_PASSWORD_LENGTH)
        else -> null
    }

    private fun setLoading(loading: Boolean) {
        binding.loginButton.isEnabled = !loading
        binding.loginButton.text = if (loading) "" else getString(R.string.login_button)
        binding.loginProgress.isVisible = loading
        binding.emailLayout.isEnabled = !loading
        binding.passwordLayout.isEnabled = !loading
        binding.googleButton.isEnabled = !loading
        binding.forgotLink.isEnabled = !loading
        binding.registerLink.isEnabled = !loading
    }

    private fun showMessage(messageRes: Int) {
        Snackbar.make(binding.root, messageRes, Snackbar.LENGTH_LONG).show()
    }

    private fun showMessage(message: String) {
        Snackbar.make(binding.root, message, Snackbar.LENGTH_LONG).show()
    }

    private fun hideKeyboard() {
        WindowCompat.getInsetsController(window, binding.root)
            .hide(WindowInsetsCompat.Type.ime())
    }

    private fun openHome(email: String?) {
        val intent = Intent(this, HomeActivity::class.java)
            .putExtra(HomeActivity.EXTRA_EMAIL, email)
        startActivity(intent)
        finish()
    }

    private companion object {
        const val MIN_PASSWORD_LENGTH = 6
    }
}
