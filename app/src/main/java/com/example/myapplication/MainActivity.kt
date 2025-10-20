package com.example.myapplication

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.Menu
import android.view.MenuItem
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.card.MaterialCardView
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // Verificar autenticación
        if (!SessionManager.isLoggedIn(this)) {
            navigateToLogin()
            return
        }
        
        setContentView(R.layout.activity_main)
        
        setupNavigation()
        setupToolbar()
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
    
    private fun setupNavigation() {
        // Inspection Button (now a MaterialCardView)
        findViewById<MaterialCardView?>(R.id.btn_inspection)?.setOnClickListener {
            // Clear all SharedPreferences data before starting inspection
            clearAllInspectionData()
            
            val intent = Intent(this@MainActivity, InspectionActivity::class.java)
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