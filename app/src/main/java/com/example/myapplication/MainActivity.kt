package com.example.myapplication

import android.animation.ObjectAnimator
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.textfield.TextInputEditText
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale

class MainActivity : AppCompatActivity() {
    
    private var vehicles: List<Vehicle> = emptyList()
    private var selectedVehicle: Vehicle? = null
    private var people: People? = null
    private var quote: Quote? = null
    
    private lateinit var loadingContainer: LinearLayout
    private lateinit var mainContentContainer: LinearLayout
    
    // Flag para controlar cuándo refrescar datos
    private var needsRefresh = false
    
    // Flag para indicar si el loader se mostró desde el botón de inspección
    private var isLoadingInspection = false
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // Verificar autenticación
        if (!SessionManager.isLoggedIn(this)) {
            navigateToLogin()
            return
        }
        
        setContentView(R.layout.activity_main)
        
        Log.d("MainActivity", "onCreate: Setting up UI")
        
        // Initialize loading containers
        loadingContainer = findViewById(R.id.loading_container)
        mainContentContainer = findViewById(R.id.main_content_container)
        
        // Show loading screen initially
        showLoadingScreen()
        
        // Inicializar cliente de Supabase primero
        val client = SessionManager.getSupabaseClient()
        Log.d("MainActivity", "Supabase client initialized")
        
        setupNavigation()
        setupToolbar()
        
        // Ocultar todos los elementos inicialmente
        findViewById<MaterialCardView>(R.id.asegurado_card).visibility = View.GONE
        findViewById<MaterialCardView>(R.id.btn_add_vehicle).visibility = View.GONE
        findViewById<MaterialCardView>(R.id.vehicle_selection_card).visibility = View.GONE
        findViewById<MaterialCardView>(R.id.quote_card).visibility = View.GONE
        findViewById<MaterialCardView>(R.id.btn_inspection).visibility = View.GONE
        
        loadPeopleAndVehicles()
    }
    
    override fun onResume() {
        super.onResume()
        Log.d("MainActivity", "onResume: needsRefresh = $needsRefresh")
        
        // Asegurarse de que el loader esté oculto cuando se regresa a esta actividad
        // si se estaba mostrando desde el botón de inspección
        if (isLoadingInspection) {
            Log.d("MainActivity", "onResume: Was loading inspection, hiding loader")
            isLoadingInspection = false
            try {
                if (::loadingContainer.isInitialized && ::mainContentContainer.isInitialized) {
                    hideLoadingScreen()
                }
            } catch (e: Exception) {
                Log.e("MainActivity", "Error hiding stuck loader in onResume: ${e.message}")
            }
        }
        
        // Solo recargar datos si es necesario
        if (needsRefresh && SessionManager.isLoggedIn(this)) {
            Log.d("MainActivity", "onResume: Refreshing data as needed")
            needsRefresh = false // Reset flag
            loadPeopleAndVehicles()
        }
    }
    
    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main_menu, menu)
        return true
    }
    
    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_refresh -> {
                refreshData()
                true
            }
            R.id.action_logout -> {
                performLogout()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }
    
    private fun setupToolbar() {
        setSupportActionBar(findViewById(R.id.toolbar))
        supportActionBar?.apply {
            title = "Seguro por el Día"
            subtitle = SessionManager.getUserEmail(this@MainActivity)
        }
    }
    
    private fun performLogout() {
        lifecycleScope.launch {
            val result = SessionManager.logout()
            
            if (result.isSuccess) {
                SessionManager.clearSession(this@MainActivity)
                Toast.makeText(this@MainActivity, "Sesión cerrada", Toast.LENGTH_SHORT).show()
                navigateToLogin()
            } else {
                Toast.makeText(
                    this@MainActivity,
                    "Error al cerrar sesión",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }
    
    /**
     * Marca que los datos necesitan ser refrescados cuando se regrese a esta actividad
     */
    fun markNeedsRefresh() {
        Log.d("MainActivity", "Marking that data needs refresh")
        needsRefresh = true
    }
    
    /**
     * Refresca los datos inmediatamente
     */
    fun refreshData() {
        Log.d("MainActivity", "Refreshing data immediately")
        if (SessionManager.isLoggedIn(this)) {
            loadPeopleAndVehicles()
        }
    }
    
    /**
     * Navega a la pantalla de login
     */
    private fun navigateToLogin() {
        val intent = Intent(this, LoginActivity::class.java)
        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        startActivity(intent)
        finish()
    }
    
    private fun loadPeopleAndVehicles() {
        lifecycleScope.launch {
            try {
                Log.d("MainActivity", "Loading people and vehicles...")
                
                // Esperar un poco para que el cliente se inicialice completamente
                kotlinx.coroutines.delay(500)
                
                val userId = SessionManager.getCurrentUserId()
                
                if (userId == null) {
                    Log.e("MainActivity", "No user ID found - User not logged in")
                    // Si no hay user ID, redirigir al login
                    runOnUiThread {
                        Toast.makeText(this@MainActivity, "Sesión expirada. Por favor inicia sesión nuevamente.", Toast.LENGTH_LONG).show()
                        navigateToLogin()
                    }
                    return@launch
                }
                
                Log.d("MainActivity", "User ID: $userId")
                
                // Cargar datos del asegurado
                people = PeopleRepository.getPeopleByUserId(userId)
                Log.d("MainActivity", "People loaded: ${people != null}")
                
                // Cargar vehículos
                vehicles = VehicleRepository.getVehiclesByUserId(userId)
                Log.d("MainActivity", "Vehicles loaded: ${vehicles.size}")
                
                // Cargar cotización
                quote = QuoteRepository.getLastQuote()
                Log.d("MainActivity", "Quote loaded: ${quote != null}")
                if (quote != null) {
                    Log.d("MainActivity", "Quote value CLP: ${quote?.offerValueClp}")
                }
                
                // Ejecutar cambios de UI en el hilo principal
                runOnUiThread {
                    // Hide loading screen and show main content
                    hideLoadingScreen()
                    
                    // Mostrar card del asegurado
                    showAseguradoCard()
                    
                    // Mostrar vehículos
                    if (vehicles.isEmpty()) {
                        Log.d("MainActivity", "No vehicles found, showing add button")
                        showAddVehicleButton()
                    } else {
                        Log.d("MainActivity", "Vehicles found, showing selector")
                        showVehicleSelector()
                    }
                    
                    // Mostrar cotización
                    showQuoteCard()
                }
            } catch (e: Exception) {
                Log.e("MainActivity", "Error loading people and vehicles: ${e.message}", e)
                runOnUiThread {
                    hideLoadingScreen()
                    Toast.makeText(this@MainActivity, "Error al cargar datos: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }
    
    private fun showAseguradoCard() {
        Log.d("MainActivity", "Showing asegurado card")
        try {
            val aseguradoCard = findViewById<MaterialCardView>(R.id.asegurado_card)
            val rutDisplay = findViewById<TextInputEditText>(R.id.rutDisplay)
            val completeDataButton = findViewById<MaterialButton>(R.id.completeDataButton)
            
            Log.d("MainActivity", "Asegurado card found: ${aseguradoCard != null}")
            Log.d("MainActivity", "RUT display found: ${rutDisplay != null}")
            Log.d("MainActivity", "Complete data button found: ${completeDataButton != null}")
            
            aseguradoCard.visibility = View.VISIBLE
            
            if (people != null) {
                // Hay datos del asegurado, mostrar RUT
                Log.d("MainActivity", "People data found, showing RUT: ${people?.rut}")
                rutDisplay.setText(people?.rut ?: "")
                completeDataButton.visibility = View.GONE
            } else {
                // No hay datos del asegurado, mostrar botón para completar
                Log.d("MainActivity", "No people data found, showing complete data button")
                rutDisplay.setText("")
                completeDataButton.visibility = View.VISIBLE
                
                completeDataButton.setOnClickListener {
                    Log.d("MainActivity", "Complete data button clicked")
                    markNeedsRefresh() // Marcar que necesitamos refrescar cuando regresemos
                    val intent = Intent(this@MainActivity, AddPeopleActivity::class.java)
                    startActivity(intent)
                }
            }
        } catch (e: Exception) {
            Log.e("MainActivity", "Error showing asegurado card: ${e.message}", e)
        }
    }
    
    private fun showQuoteCard() {
        Log.d("MainActivity", "Showing quote card")
        try {
            val quoteCard = findViewById<MaterialCardView>(R.id.quote_card)
            val quoteDisplay = findViewById<TextInputEditText>(R.id.quote_display)
            
            Log.d("MainActivity", "Quote card found: ${quoteCard != null}")
            Log.d("MainActivity", "Quote display found: ${quoteDisplay != null}")
            
            quoteCard.visibility = View.VISIBLE
            
            if (quote != null && !quote?.offerValueClp.isNullOrEmpty()) {
                // Hay cotización disponible, mostrar valor formateado
                val formattedValue = formatChileanPeso(quote?.offerValueClp ?: "")
                Log.d("MainActivity", "Quote data found, showing value: ${quote?.offerValueClp} -> $formattedValue")
                quoteDisplay.setText(formattedValue)
            } else {
                // No hay cotización disponible
                Log.d("MainActivity", "No quote data found - quote: $quote, offerValueClp: ${quote?.offerValueClp}")
                quoteDisplay.setText("Sin cotización disponible")
            }
        } catch (e: Exception) {
            Log.e("MainActivity", "Error showing quote card: ${e.message}", e)
        }
    }
    
    private fun showAddVehicleButton() {
        Log.d("MainActivity", "Showing add vehicle button")
        try {
            val addButton = findViewById<MaterialCardView>(R.id.btn_add_vehicle)
            val selectionCard = findViewById<MaterialCardView>(R.id.vehicle_selection_card)
            val inspectionButton = findViewById<MaterialCardView>(R.id.btn_inspection)
            val quoteCard = findViewById<MaterialCardView>(R.id.quote_card)
            
            Log.d("MainActivity", "Add button found: ${addButton != null}")
            Log.d("MainActivity", "Selection card found: ${selectionCard != null}")
            Log.d("MainActivity", "Inspection button found: ${inspectionButton != null}")
            Log.d("MainActivity", "Quote card found: ${quoteCard != null}")
            
            addButton.visibility = View.VISIBLE
            selectionCard.visibility = View.GONE
            inspectionButton.visibility = View.GONE
            quoteCard.visibility = View.GONE
            
            addButton.setOnClickListener {
                Log.d("MainActivity", "Add vehicle button clicked")
                markNeedsRefresh() // Marcar que necesitamos refrescar cuando regresemos
                val intent = Intent(this@MainActivity, AddVehicleActivity::class.java)
                startActivity(intent)
            }
        } catch (e: Exception) {
            Log.e("MainActivity", "Error showing add button: ${e.message}", e)
        }
    }
    
    private fun showVehicleSelector() {
        Log.d("MainActivity", "Showing vehicle selector with ${vehicles.size} vehicles")
        try {
            val addButton = findViewById<MaterialCardView>(R.id.btn_add_vehicle)
            val selectionCard = findViewById<MaterialCardView>(R.id.vehicle_selection_card)
            val inspectionButton = findViewById<MaterialCardView>(R.id.btn_inspection)
            val quoteCard = findViewById<MaterialCardView>(R.id.quote_card)
            
            Log.d("MainActivity", "Add button found: ${addButton != null}")
            Log.d("MainActivity", "Selection card found: ${selectionCard != null}")
            Log.d("MainActivity", "Inspection button found: ${inspectionButton != null}")
            Log.d("MainActivity", "Quote card found: ${quoteCard != null}")
            
            addButton.visibility = View.GONE
            selectionCard.visibility = View.VISIBLE
            inspectionButton.visibility = View.VISIBLE
            quoteCard.visibility = View.VISIBLE
            
            val vehicleSpinner = findViewById<TextInputEditText>(R.id.vehicle_spinner)
            Log.d("MainActivity", "Vehicle spinner found: ${vehicleSpinner != null}")
            
            // Crear lista de patentes
            val vehiclePatentes = vehicles.map { it.displayPlate() }
            Log.d("MainActivity", "Vehicle patentes: $vehiclePatentes")
            
            // Seleccionar el primer vehículo por defecto
            selectedVehicle = vehicles.firstOrNull()
            vehicleSpinner.setText(selectedVehicle?.displayPlate() ?: "")
            Log.d("MainActivity", "Selected vehicle: ${selectedVehicle?.displayPlate()}")
            
            // Configurar click para mostrar selector
            vehicleSpinner.setOnClickListener {
                showVehicleSelectionDialog()
            }
        } catch (e: Exception) {
            Log.e("MainActivity", "Error showing vehicle selector: ${e.message}", e)
        }
    }
    
    private fun showVehicleSelectionDialog() {
        val vehiclePatentes = vehicles.map { it.displayPlate() }.toTypedArray()
        
        AlertDialog.Builder(this)
            .setTitle("Selecciona un vehículo")
            .setItems(vehiclePatentes) { _, which ->
                selectedVehicle = vehicles[which]
                findViewById<TextInputEditText>(R.id.vehicle_spinner).setText(selectedVehicle?.displayPlate())
            }
            .show()
    }
    
    private fun setupNavigation() {
        // Inspection Button (now a MaterialCardView)
        findViewById<MaterialCardView?>(R.id.btn_inspection)?.setOnClickListener {
            startInspectionProcess()
        }
    }
    
    private fun startInspectionProcess() {
        // Validar requisitos antes de iniciar inspección
        val validationResult = validateInspectionRequirements()
        if (!validationResult.isValid) {
            Toast.makeText(this, validationResult.errorMessage, Toast.LENGTH_LONG).show()
            return
        }
        
        // Marcar que estamos mostrando el loader desde el botón de inspección
        isLoadingInspection = true
        
        // Mostrar loader
        showLoadingScreen()
        
        // Store the coroutine to be able to cancel it
        var inspectionJob: kotlinx.coroutines.Job? = null
        
        inspectionJob = lifecycleScope.launch {
            try {
                Log.d("MainActivity", "Creating inspection for quote: ${quote?.id}")
                
                // Llamar a la API para crear la inspección
                val result = InspectionRepository.createInspection(quote!!.id!!)
                
                if (result.isSuccess) {
                    Log.d("MainActivity", "Inspection created successfully")
                    val inspection = result.getOrNull()?.inspection
                    Log.d("MainActivity", "Inspection ID: ${inspection?.id}")
                    
                    // Clear all SharedPreferences data before starting inspection
                    clearAllInspectionData()
                    
                    // Navegar a la actividad de inspección
                    val intent = Intent(this@MainActivity, InspectionActivity::class.java)
                    intent.putExtra("vehicle_id", selectedVehicle?.id)
                    intent.putExtra("vehicle_patente", selectedVehicle?.displayPlate())
                    intent.putExtra("inspection_id", inspection?.id)
                    
                    // Ocultar loader antes de navegar
                    hideLoadingScreen()
                    
                    // Dar tiempo para que la animación termine
                    kotlinx.coroutines.delay(300)
                    
                    startActivity(intent)
                } else {
                    Log.e("MainActivity", "Error creating inspection: ${result.exceptionOrNull()?.message}")
                    hideLoadingScreen()
                    val errorMessage = result.exceptionOrNull()?.message ?: "Error desconocido al crear la inspección"
                    Toast.makeText(this@MainActivity, "Error: $errorMessage", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                Log.e("MainActivity", "Error in inspection process: ${e.message}", e)
                hideLoadingScreen()
                Toast.makeText(this@MainActivity, "Error: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }
    
    private fun validateInspectionRequirements(): ValidationResult {
        // Verificar que hay datos del asegurado
        if (people == null) {
            return ValidationResult(false, "Debes completar tus datos personales antes de iniciar la inspección")
        }
        
        // Verificar que hay un vehículo seleccionado
        if (selectedVehicle == null) {
            return ValidationResult(false, "Debes seleccionar un vehículo antes de iniciar la inspección")
        }
        
        // Verificar que hay una cotización
        if (quote == null || quote?.id == null) {
            return ValidationResult(false, "Debes tener una cotización válida antes de iniciar la inspección")
        }
        
        return ValidationResult(true, "")
    }
    
    data class ValidationResult(
        val isValid: Boolean,
        val errorMessage: String
    )
    
    private fun clearAllInspectionData() {
        try {
            val sharedPref = getSharedPreferences("inspection_data", android.content.Context.MODE_PRIVATE)
            val editor = sharedPref.edit()
            editor.clear()
            editor.apply()
            Log.d("MainActivity", "All inspection data cleared from SharedPreferences")
        } catch (e: Exception) {
            Log.e("MainActivity", "Error clearing inspection data: ${e.message}")
        }
    }
    
    private fun showLoadingScreen() {
        Log.d("MainActivity", "Showing loading screen")
        loadingContainer.visibility = View.VISIBLE
        mainContentContainer.visibility = View.GONE
        
        // Add a subtle animation to the loading screen
        loadingContainer.alpha = 0f
        loadingContainer.animate()
            .alpha(1f)
            .setDuration(300)
            .setInterpolator(AccelerateDecelerateInterpolator())
            .start()
    }
    
    private fun hideLoadingScreen() {
        Log.d("MainActivity", "Hiding loading screen")
        
        // Animate the transition from loading to main content
        loadingContainer.animate()
            .alpha(0f)
            .setDuration(300)
            .setInterpolator(AccelerateDecelerateInterpolator())
            .withEndAction {
                loadingContainer.visibility = View.GONE
                mainContentContainer.visibility = View.VISIBLE
                
                // Fade in the main content
                mainContentContainer.alpha = 0f
                mainContentContainer.animate()
                    .alpha(1f)
                    .setDuration(300)
                    .setInterpolator(AccelerateDecelerateInterpolator())
                    .start()
            }
            .start()
    }
    
    private fun formatChileanPeso(value: String): String {
        return try {
            // Remover cualquier caracter no numérico excepto puntos y comas
            val cleanValue = value.replace("[^0-9.,]".toRegex(), "")
            
            // Convertir a número
            val number = when {
                cleanValue.contains(",") && cleanValue.contains(".") -> {
                    // Formato con miles y decimales: 1.234.567,89
                    cleanValue.replace(".", "").replace(",", ".").toDoubleOrNull()
                }
                cleanValue.contains(",") -> {
                    // Solo decimales con coma: 1234567,89
                    cleanValue.replace(",", ".").toDoubleOrNull()
                }
                cleanValue.contains(".") -> {
                    // Podría ser decimales o miles, asumimos que es decimal si tiene pocos dígitos después del punto
                    val parts = cleanValue.split(".")
                    if (parts.size == 2 && parts[1].length <= 2) {
                        cleanValue.toDoubleOrNull()
                    } else {
                        // Es separador de miles
                        cleanValue.replace(".", "").toDoubleOrNull()
                    }
                }
                else -> {
                    // Solo números enteros
                    cleanValue.toDoubleOrNull()
                }
            }
            
            if (number != null) {
                // Formatear como peso chileno
                val formatter = NumberFormat.getCurrencyInstance(Locale("es", "CL"))
                formatter.format(number)
            } else {
                // Si no se puede parsear, devolver el valor original
                value
            }
        } catch (e: Exception) {
            Log.e("MainActivity", "Error formatting peso: ${e.message}")
            value
        }
    }
}