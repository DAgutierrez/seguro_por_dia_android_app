package com.example.myapplication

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
import kotlinx.coroutines.launch

class AddVehicleActivity : AppCompatActivity() {

    private lateinit var patenteEditText: TextInputEditText
    private lateinit var patenteLayout: TextInputLayout
    private lateinit var addButton: MaterialButton
    private lateinit var errorMessage: android.widget.TextView
    private lateinit var loadingProgressBar: android.widget.ProgressBar

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_add_vehicle)

        initializeViews()
        setupListeners()
    }

    private fun initializeViews() {
        patenteEditText = findViewById(R.id.patenteEditText)
        patenteLayout = findViewById(R.id.patenteLayout)
        addButton = findViewById(R.id.addButton)
        errorMessage = findViewById(R.id.errorMessage)
        loadingProgressBar = findViewById(R.id.loadingProgressBar)
    }

    private fun setupListeners() {
        addButton.setOnClickListener {
            performAddVehicle()
        }

        // Clear errors when user starts typing
        patenteEditText.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                patenteLayout.error = null
                hideErrorMessage()
            }
            override fun afterTextChanged(s: Editable?) {}
        })
    }

    private fun performAddVehicle() {
        val patente = patenteEditText.text.toString().trim().uppercase()

        if (!validateInput(patente)) {
            return
        }

        showLoading(true)
        hideErrorMessage()

        lifecycleScope.launch {
            val accessToken = SessionManager.getCurrentAccessToken()
            
            if (accessToken == null) {
                showLoading(false)
                showErrorMessage("No se pudo obtener el token de acceso. Por favor, inicia sesión nuevamente.")
                return@launch
            }

            val result = VehicleRepository.createVehicle(patente, accessToken)
            
            showLoading(false)

            if (result.isSuccess) {
                Toast.makeText(this@AddVehicleActivity, "¡Vehículo agregado exitosamente!", Toast.LENGTH_SHORT).show()
                finish()
            } else {
                val error = result.exceptionOrNull()?.message ?: "Error desconocido"
                showErrorMessage("Error al agregar vehículo: $error")
            }
        }
    }

    private fun validateInput(patente: String): Boolean {
        if (patente.isEmpty()) {
            patenteLayout.error = "La patente es requerida"
            return false
        }
        
        if (patente.length < 6) {
            patenteLayout.error = "La patente debe tener al menos 6 caracteres"
            return false
        }

        return true
    }

    private fun showLoading(show: Boolean) {
        loadingProgressBar.visibility = if (show) View.VISIBLE else View.GONE
        addButton.isEnabled = !show
        patenteEditText.isEnabled = !show
    }

    private fun showErrorMessage(message: String) {
        errorMessage.text = message
        errorMessage.visibility = View.VISIBLE
    }

    private fun hideErrorMessage() {
        errorMessage.visibility = View.GONE
    }
}

