package com.example.myapplication

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import io.github.jan.supabase.gotrue.auth
import kotlinx.coroutines.launch

class LoginActivity : AppCompatActivity() {

    private lateinit var emailEditText: TextInputEditText
    private lateinit var passwordEditText: TextInputEditText
    private lateinit var emailLayout: TextInputLayout
    private lateinit var passwordLayout: TextInputLayout
    private lateinit var loginButton: MaterialButton
    private lateinit var signUpButton: MaterialButton
    private lateinit var errorMessage: android.widget.TextView
    private lateinit var loadingProgressBar: android.widget.ProgressBar

    private var isSignUpMode = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // Verificar si ya está logueado
        if (SessionManager.isLoggedIn(this)) {
            navigateToMain()
            return
        }
        
        setContentView(R.layout.activity_login)

        initializeViews()
        setupListeners()
    }

    private fun initializeViews() {
        emailEditText = findViewById(R.id.emailEditText)
        passwordEditText = findViewById(R.id.passwordEditText)
        emailLayout = findViewById(R.id.emailLayout)
        passwordLayout = findViewById(R.id.passwordLayout)
        loginButton = findViewById(R.id.loginButton)
        signUpButton = findViewById(R.id.signUpButton)
        errorMessage = findViewById(R.id.errorMessage)
        loadingProgressBar = findViewById(R.id.loadingProgressBar)
    }

    private fun setupListeners() {
        loginButton.setOnClickListener {
            if (isSignUpMode) {
                performSignUp()
            } else {
                performLogin()
            }
        }

        signUpButton.setOnClickListener {
            toggleMode()
        }

        // Clear errors when user starts typing
        emailEditText.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                emailLayout.error = null
                hideErrorMessage()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        passwordEditText.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                passwordLayout.error = null
                hideErrorMessage()
            }
            override fun afterTextChanged(s: Editable?) {}
        })
    }

    private fun toggleMode() {
        isSignUpMode = !isSignUpMode
        
        if (isSignUpMode) {
            loginButton.text = "Crear Cuenta"
            signUpButton.text = "¿Ya tienes cuenta? Iniciar Sesión"
        } else {
            loginButton.text = "Iniciar Sesión"
            signUpButton.text = "Crear Cuenta"
        }
        
        clearInputs()
        hideErrorMessage()
    }

    private fun clearInputs() {
        emailEditText.text?.clear()
        passwordEditText.text?.clear()
        emailLayout.error = null
        passwordLayout.error = null
    }

    private fun performLogin() {
        val email = emailEditText.text.toString().trim()
        val password = passwordEditText.text.toString().trim()

        if (!validateInputs(email, password)) {
            return
        }

        showLoading(true)
        hideErrorMessage()

        lifecycleScope.launch {
            val result = SessionManager.login(email, password)
            
            showLoading(false)

            if (result.isSuccess) {
                // Guardar sesión
                val client = SessionManager.getSupabaseClient()
                val session = client.auth.currentSessionOrNull()
                if (session != null) {
                    SessionManager.saveSession(
                        this@LoginActivity,
                        email,
                        session.accessToken
                    )
                }
                
                Toast.makeText(this@LoginActivity, "¡Bienvenido!", Toast.LENGTH_SHORT).show()
                navigateToMain()
            } else {
                val error = result.exceptionOrNull()?.message ?: "Error desconocido"
                showErrorMessage("Error al iniciar sesión: $error")
            }
        }
    }

    private fun performSignUp() {
        val email = emailEditText.text.toString().trim()
        val password = passwordEditText.text.toString().trim()

        if (!validateInputs(email, password)) {
            return
        }

        showLoading(true)
        hideErrorMessage()

        lifecycleScope.launch {
            val result = SessionManager.signUp(email, password)
            
            showLoading(false)

            if (result.isSuccess) {
                Toast.makeText(
                    this@LoginActivity,
                    "¡Cuenta creada exitosamente! Ahora puedes iniciar sesión.",
                    Toast.LENGTH_LONG
                ).show()
                toggleMode() // Cambiar a modo login
            } else {
                val error = result.exceptionOrNull()?.message ?: "Error desconocido"
                showErrorMessage("Error al crear cuenta: $error")
            }
        }
    }

    private fun validateInputs(email: String, password: String): Boolean {
        var isValid = true

        if (email.isEmpty()) {
            emailLayout.error = "El correo es requerido"
            isValid = false
        } else if (!android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            emailLayout.error = "Correo inválido"
            isValid = false
        }

        if (password.isEmpty()) {
            passwordLayout.error = "La contraseña es requerida"
            isValid = false
        } else if (password.length < 6) {
            passwordLayout.error = "La contraseña debe tener al menos 6 caracteres"
            isValid = false
        }

        return isValid
    }

    private fun showLoading(show: Boolean) {
        loadingProgressBar.visibility = if (show) View.VISIBLE else View.GONE
        loginButton.isEnabled = !show
        signUpButton.isEnabled = !show
        emailEditText.isEnabled = !show
        passwordEditText.isEnabled = !show
    }

    private fun showErrorMessage(message: String) {
        errorMessage.text = message
        errorMessage.visibility = View.VISIBLE
    }

    private fun hideErrorMessage() {
        errorMessage.visibility = View.GONE
    }

    private fun navigateToMain() {
        val intent = Intent(this, MainActivity::class.java)
        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        startActivity(intent)
        finish()
    }
}

