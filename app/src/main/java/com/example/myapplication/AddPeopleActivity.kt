package com.example.myapplication

import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.launch

class AddPeopleActivity : AppCompatActivity() {

    private lateinit var rutEditText: TextInputEditText
    private lateinit var firstNameEditText: TextInputEditText
    private lateinit var lastNameEditText: TextInputEditText
    private lateinit var emailEditText: TextInputEditText
    private lateinit var phoneEditText: TextInputEditText
    private lateinit var birthDateEditText: TextInputEditText
    
    private lateinit var rutLayout: TextInputLayout
    private lateinit var firstNameLayout: TextInputLayout
    private lateinit var lastNameLayout: TextInputLayout
    private lateinit var emailLayout: TextInputLayout
    private lateinit var phoneLayout: TextInputLayout
    private lateinit var birthDateLayout: TextInputLayout
    
    private lateinit var saveButton: MaterialButton

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_add_people)

        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = "Completa tus Datos"

        initializeViews()
        setupListeners()
    }

    private fun initializeViews() {
        rutEditText = findViewById(R.id.rutEditText)
        firstNameEditText = findViewById(R.id.firstNameEditText)
        lastNameEditText = findViewById(R.id.lastNameEditText)
        emailEditText = findViewById(R.id.emailEditText)
        phoneEditText = findViewById(R.id.phoneEditText)
        birthDateEditText = findViewById(R.id.birthDateEditText)
        
        rutLayout = findViewById(R.id.rutLayout)
        firstNameLayout = findViewById(R.id.firstNameLayout)
        lastNameLayout = findViewById(R.id.lastNameLayout)
        emailLayout = findViewById(R.id.emailLayout)
        phoneLayout = findViewById(R.id.phoneLayout)
        birthDateLayout = findViewById(R.id.birthDateLayout)
        
        saveButton = findViewById(R.id.savePeopleButton)
    }

    private fun setupListeners() {
        saveButton.setOnClickListener {
            createPeople()
        }
        
        // Date picker for birth date
        birthDateEditText.setOnClickListener {
            showDatePicker()
        }
    }

    private fun createPeople() {
        val rut = rutEditText.text.toString().trim()
        val firstName = firstNameEditText.text.toString().trim()
        val lastName = lastNameEditText.text.toString().trim()
        val email = emailEditText.text.toString().trim()
        val phone = phoneEditText.text.toString().trim()
        val birthDate = birthDateEditText.text.toString().trim()

        if (!validateInputs(rut, firstName, lastName, email, phone)) {
            return
        }

        val userId = SessionManager.getCurrentUserId()
        if (userId == null) {
            Toast.makeText(this, "Error: No hay sesión activa", Toast.LENGTH_SHORT).show()
            Log.e("AddPeopleActivity", "No user ID found for creating people")
            return
        }

        val people = People(
            userId = userId,
            firstName = firstName,
            lastName = lastName,
            rut = rut,
            email = email.ifEmpty { null },
            phone = phone.ifEmpty { null },
            birthDate = birthDate.ifEmpty { null }
        )

        lifecycleScope.launch {
            val result = PeopleRepository.createPeople(people)

            if (result.isSuccess) {
                Toast.makeText(this@AddPeopleActivity, "Datos guardados exitosamente", Toast.LENGTH_SHORT).show()
                finish() // Go back to MainActivity
            } else {
                val error = result.exceptionOrNull()?.message ?: "Error desconocido"
                Toast.makeText(this@AddPeopleActivity, "Error al guardar datos: $error", Toast.LENGTH_LONG).show()
                Log.e("AddPeopleActivity", "Error creating people: $error")
            }
        }
    }

    private fun validateInputs(rut: String, firstName: String, lastName: String, email: String, phone: String): Boolean {
        var isValid = true

        if (rut.isEmpty()) {
            rutLayout.error = "El RUT es requerido"
            isValid = false
        } else if (!isValidRut(rut)) {
            rutLayout.error = "RUT inválido"
            isValid = false
        }

        if (firstName.isEmpty()) {
            firstNameLayout.error = "El nombre es requerido"
            isValid = false
        }

        if (lastName.isEmpty()) {
            lastNameLayout.error = "El apellido es requerido"
            isValid = false
        }

        if (email.isNotEmpty() && !android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            emailLayout.error = "Email inválido"
            isValid = false
        }

        return isValid
    }

    private fun isValidRut(rut: String): Boolean {
        // Simple RUT validation - you can enhance this
        val cleanRut = rut.replace(".", "").replace("-", "").uppercase()
        return cleanRut.length >= 8 && cleanRut.matches(Regex("\\d+[K0-9]"))
    }

    private fun showDatePicker() {
        val calendar = java.util.Calendar.getInstance()
        val year = calendar.get(java.util.Calendar.YEAR)
        val month = calendar.get(java.util.Calendar.MONTH)
        val day = calendar.get(java.util.Calendar.DAY_OF_MONTH)

        val datePickerDialog = android.app.DatePickerDialog(
            this,
            { _, selectedYear, selectedMonth, selectedDay ->
                val formattedDate = String.format("%04d-%02d-%02d", selectedYear, selectedMonth + 1, selectedDay)
                birthDateEditText.setText(formattedDate)
            },
            year, month, day
        )
        
        // Set max date to today
        datePickerDialog.datePicker.maxDate = calendar.timeInMillis
        datePickerDialog.show()
    }

    override fun onSupportNavigateUp(): Boolean {
        onBackPressedDispatcher.onBackPressed()
        return true
    }
}
