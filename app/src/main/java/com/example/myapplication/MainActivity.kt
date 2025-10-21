package com.example.myapplication

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.textfield.TextInputEditText
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {
    
    private var vehicles: List<Vehicle> = emptyList()
    private var selectedVehicle: Vehicle? = null
    private var people: People? = null
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // Verificar autenticación
        if (!SessionManager.isLoggedIn(this)) {
            navigateToLogin()
            return
        }
        
        setContentView(R.layout.activity_main)
        
        Log.d("MainActivity", "onCreate: Setting up UI")
        
        // Inicializar cliente de Supabase primero
        val client = SessionManager.getSupabaseClient()
        Log.d("MainActivity", "Supabase client initialized")
        
        setupNavigation()
        setupToolbar()
        
        // Ocultar todos los elementos inicialmente
        findViewById<MaterialCardView>(R.id.asegurado_card).visibility = View.GONE
        findViewById<MaterialCardView>(R.id.btn_add_vehicle).visibility = View.GONE
        findViewById<MaterialCardView>(R.id.vehicle_selection_card).visibility = View.GONE
        findViewById<MaterialCardView>(R.id.btn_inspection).visibility = View.GONE
        
        loadPeopleAndVehicles()
    }
    
    override fun onResume() {
        super.onResume()
        Log.d("MainActivity", "onResume: Reloading people and vehicles")
        // Recargar datos cuando vuelve a esta actividad
        if (SessionManager.isLoggedIn(this)) {
            loadPeopleAndVehicles()
        }
    }
    
    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main_menu, menu)
        return true
    }
    
    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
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
                
                // Ejecutar cambios de UI en el hilo principal
                runOnUiThread {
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
                }
            } catch (e: Exception) {
                Log.e("MainActivity", "Error loading people and vehicles: ${e.message}", e)
                runOnUiThread {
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
                    val intent = Intent(this@MainActivity, AddPeopleActivity::class.java)
                    startActivity(intent)
                }
            }
        } catch (e: Exception) {
            Log.e("MainActivity", "Error showing asegurado card: ${e.message}", e)
        }
    }
    
    private fun showAddVehicleButton() {
        Log.d("MainActivity", "Showing add vehicle button")
        try {
            val addButton = findViewById<MaterialCardView>(R.id.btn_add_vehicle)
            val selectionCard = findViewById<MaterialCardView>(R.id.vehicle_selection_card)
            val inspectionButton = findViewById<MaterialCardView>(R.id.btn_inspection)
            
            Log.d("MainActivity", "Add button found: ${addButton != null}")
            Log.d("MainActivity", "Selection card found: ${selectionCard != null}")
            Log.d("MainActivity", "Inspection button found: ${inspectionButton != null}")
            
            addButton.visibility = View.VISIBLE
            selectionCard.visibility = View.GONE
            inspectionButton.visibility = View.GONE
            
            addButton.setOnClickListener {
                Log.d("MainActivity", "Add vehicle button clicked")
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
            
            Log.d("MainActivity", "Add button found: ${addButton != null}")
            Log.d("MainActivity", "Selection card found: ${selectionCard != null}")
            Log.d("MainActivity", "Inspection button found: ${inspectionButton != null}")
            
            addButton.visibility = View.GONE
            selectionCard.visibility = View.VISIBLE
            inspectionButton.visibility = View.VISIBLE
            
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
            if (selectedVehicle == null) {
                Toast.makeText(this, "Por favor selecciona un vehículo", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            
            // Clear all SharedPreferences data before starting inspection
            clearAllInspectionData()
            
            val intent = Intent(this@MainActivity, InspectionActivity::class.java)
            intent.putExtra("vehicle_id", selectedVehicle?.id)
            intent.putExtra("vehicle_patente", selectedVehicle?.displayPlate())
            startActivity(intent)
        }
    }
    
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
}