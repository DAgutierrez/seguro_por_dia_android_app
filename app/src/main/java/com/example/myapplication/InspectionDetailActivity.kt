package com.example.myapplication

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import com.example.myapplication.BuildConfig
import java.io.InterruptedIOException
import java.net.SocketTimeoutException

class InspectionDetailActivity : AppCompatActivity() {
    
    private lateinit var imageView: ImageView
    private lateinit var estadoTextView: TextView
    private lateinit var comentariosTextView: TextView
    private lateinit var damagesListContainer: android.widget.LinearLayout
    private lateinit var damagesCard: com.google.android.material.card.MaterialCardView
    private lateinit var retakePhotoButton: MaterialButton
    private lateinit var loadingIndicator: ProgressBar
    private lateinit var contentContainer: android.widget.LinearLayout
    private var inspectionData: InspectionData? = null
    
    private fun getStatusDisplayAttributes(status: String): Pair<String, Int> {
        val lower = status.lowercase()
        return when {
            lower == "aprobada" -> "Estado: Aprobada" to 0xFF4CAF50.toInt()
            lower == "rechazada" -> "Estado: Con observaciones" to 0xFF1976D2.toInt()
            lower.startsWith("error") -> "Estado: Error" to 0xFFF44336.toInt()
            else -> "Estado: ${status.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }}" to 0xFFFF9800.toInt()
        }
    }

    private fun applyStatusDisplay(status: String) {
        val (label, color) = getStatusDisplayAttributes(status)
        estadoTextView.text = label
        estadoTextView.setTextColor(color)
    }

    /**
     * Extracts HTTP status code from error message.
     * Error message format: "POST failed: ${resp.code} - $respBody"
     * Returns null if code cannot be extracted.
     */
    private fun extractStatusCodeFromError(errorMessage: String): Int? {
        return try {
            // Pattern: "POST failed: 500 - ..." or "POST failed: 400 - ..."
            val regex = Regex("POST failed:\\s*(\\d+)")
            val match = regex.find(errorMessage)
            match?.groupValues?.get(1)?.toIntOrNull()
        } catch (e: Exception) {
            Log.w("InspectionDetailActivity", "Failed to extract status code from error: $errorMessage")
            null
        }
    }

    private fun handleTerminalPrecheckError(
        slot: String,
        inspectionViewId: Int,
        inspectionViewImageId: Int,
        uploadedPublicUrl: String?,
        statusLabel: String,
        detailMessage: String
    ) {
        val normalizedStatus = statusLabel.ifBlank { "Error" }

        if (!uploadedPublicUrl.isNullOrEmpty()) {
            val inspectionDataObj = InspectionData(
                imageUrl = uploadedPublicUrl,
                estadoInspeccion = normalizedStatus,
                comentariosInspeccion = detailMessage,
                inspectionViewId = inspectionViewId,
                timestamp = System.currentTimeMillis(),
                slot = slot,
                inspectionViewImageId = inspectionViewImageId
            )
            saveInspectionDataToSharedPrefs(inspectionDataObj)
        } else {
            val sharedPref = getSharedPreferences("inspection_data", android.content.Context.MODE_PRIVATE)
            sharedPref.edit()
                .putString("${slot}_estadoInspeccion", normalizedStatus)
                .putString("${slot}_comentariosInspeccion", detailMessage)
                .apply()
        }

        notifyInspectionActivitySlotUpdate(slot, normalizedStatus)

        runOnUiThread {
            applyStatusDisplay(normalizedStatus)
            comentariosTextView.text = detailMessage
            comentariosTextView.setTextColor(0xFFF44336.toInt())
            retakePhotoButton.visibility = android.view.View.VISIBLE
            setupRetakeButton()
        }

        clearProgressFromSharedPrefs(slot)
        clearProcessingStateFromSharedPrefs(slot)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_inspection_detail)
        
        // Setup toolbar
        val toolbar = findViewById<com.google.android.material.appbar.MaterialToolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        toolbar.setNavigationOnClickListener {
            finish()
        }
        
        // Initialize views
        imageView = findViewById(R.id.inspection_image)
        estadoTextView = findViewById(R.id.estado_inspeccion)
        comentariosTextView = findViewById(R.id.comentarios_inspeccion)
        retakePhotoButton = findViewById(R.id.retake_photo_button)
        damagesListContainer = findViewById(R.id.damages_list_container)
        damagesCard = findViewById(R.id.damages_card)
        loadingIndicator = findViewById(R.id.loading_indicator)
        contentContainer = findViewById(R.id.content_container)

        showLoading(true)

        // Hide damages section by default until data is fetched
        damagesCard.visibility = android.view.View.GONE
        
        // Get inspection data from intent
        inspectionData = intent.getSerializableExtra("inspectionData") as? InspectionData
        val isProcessing = intent.getBooleanExtra("isProcessing", false)
        val storagePath = intent.getStringExtra("storagePath")
        val uploadedPublicUrl = intent.getStringExtra("uploadedPublicUrl")
        val retryImageUrl = intent.getStringExtra("retryImageUrl")
        
        // Check if this is a retry with the same image
        if (!retryImageUrl.isNullOrEmpty()) {
            val slot = intent.getStringExtra("slot")
            val inspectionViewId = intent.getIntExtra("inspectionViewId", -1)
            val inspectionViewImageId = intent.getIntExtra("inspectionViewImageId", -1)
            
            if (slot != null && inspectionViewId > 0) {
                restartPrechecksWithSameImage(slot, retryImageUrl, inspectionViewId, inspectionViewImageId)
                return
            }
        }
        
        if (inspectionData != null) {
            // If processing, keep processing flow
            if (isProcessing) {
                loadInspectionDataProcessing(inspectionData!!, storagePath, uploadedPublicUrl)
            } else {
                // Always load detail from DB for cleanliness
                val slot = inspectionData!!.slot
                val inspectionViewImageId = intent.getIntExtra("inspectionViewImageId", inspectionData!!.inspectionViewImageId)
                if (inspectionViewImageId > 0) {
                    Log.d("InspectionDetailActivity", "Loading detail from DB for slot=$slot, id=$inspectionViewImageId")
                    loadInspectionDataFromDatabase(inspectionViewImageId, slot)
                    loadDamages(inspectionViewImageId)
                } else {
                    Log.d("InspectionDetailActivity", "No inspectionViewImageId available, falling back to state handlers")
                    if (hasProcessingInProgress(slot)) {
                        restoreProcessingState(slot)
                    } else {
                        loadEmptyState()
                    }
                }
                setupRetakeButton()
            }
        } else {
            // Try to load from database if not in SharedPreferences
            val slot = intent.getStringExtra("slot")
            Log.d("InspectionDetailActivity", slot.toString())
            val inspectionViewImageId = intent.getIntExtra("inspectionViewImageId", -1)
            
            if (slot != null) {
                // Try to load from database first
                Log.d("InspectionDetailActivity", "InspectionDetailActivity"+ inspectionViewImageId.toString())
                if (inspectionViewImageId > 0) {
                    Log.d("InspectionDetailActivity", "Load Damages 2")
                    loadInspectionDataFromDatabase(inspectionViewImageId, slot)
                    loadDamages(inspectionViewImageId)
                } else if (hasProcessingInProgress(slot)) {
                    // There's processing in progress, restore the processing state
                    restoreProcessingState(slot)
                } else {
                    loadEmptyState()
                }
            } else {
                loadEmptyState()
            }
        }
    }

    private fun showLoading(isLoading: Boolean) {
        if (isLoading) {
            loadingIndicator.visibility = android.view.View.VISIBLE
            contentContainer.visibility = android.view.View.INVISIBLE
        } else {
            loadingIndicator.visibility = android.view.View.GONE
            contentContainer.visibility = android.view.View.VISIBLE
        }
    }

    private fun loadDamages(inspectionViewImageId: Int) {
        lifecycleScope.launch {
            try {
                val result = InspectionRepository.getInspectionViewImageDamages(inspectionViewImageId)
                if (result.isSuccess) {
                    val damages = result.getOrNull().orEmpty()
                    damagesListContainer.removeAllViews()
                    if (damages.isNotEmpty()) {
                        damages.forEach { d ->
                            val itemLayout = android.widget.LinearLayout(this@InspectionDetailActivity).apply {
                                orientation = android.widget.LinearLayout.VERTICAL
                                setPadding(0, 12, 0, 12)
                            }

                            fun addRow(title: String, value: String) {
                                val row = android.widget.LinearLayout(this@InspectionDetailActivity).apply {
                                    orientation = android.widget.LinearLayout.HORIZONTAL
                                }
                                val titleView = android.widget.TextView(this@InspectionDetailActivity).apply {
                                    text = title
                                    setTextColor(resources.getColor(R.color.text_primary, theme))
                                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                                }
                                val valueView = android.widget.TextView(this@InspectionDetailActivity).apply {
                                    text = value
                                    setTextColor(resources.getColor(R.color.text_secondary, theme))
                                    setPadding(12, 0, 0, 0)
                                }
                                row.addView(titleView)
                                row.addView(valueView)
                                itemLayout.addView(row)
                            }

                            val part = d.part?.takeIf { it.isNotBlank() } ?: "Desconocida"
                            val desc = d.description?.takeIf { it.isNotBlank() } ?: "Sin descripción"
                            val sev = d.severity?.takeIf { it.isNotBlank() } ?: "N/D"

                            addRow("Parte: ", part)
                            addRow("Descripción: ", desc)
                            addRow("Severidad: ", sev)

                            val divider = android.view.View(this@InspectionDetailActivity).apply {
                                setBackgroundColor(0xFFE0E0E0.toInt())
                                layoutParams = android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, 1).apply {
                                    topMargin = 12
                                }
                            }

                            damagesListContainer.addView(itemLayout)
                            damagesListContainer.addView(divider)
                        }
                        damagesCard.visibility = android.view.View.VISIBLE
                    } else {
                        damagesCard.visibility = android.view.View.GONE
                    }
                } else {
                    android.util.Log.e("InspectionDetailActivity", "Failed to fetch damages: ${result.exceptionOrNull()?.message}")
                    damagesCard.visibility = android.view.View.GONE
                }
            } catch (e: Exception) {
                android.util.Log.e("InspectionDetailActivity", "Error loading damages: ${e.message}", e)
                damagesCard.visibility = android.view.View.GONE
            }
        }
    }
    
    private fun loadEmptyState() {
        try {
            // Set title
            supportActionBar?.title = "Capturar Inspección"
            
            // Show empty state image
            imageView.setImageResource(R.drawable.ic_camera_placeholder)
            
            // Show empty state text
            estadoTextView.text = "Sin inspección"
            estadoTextView.setTextColor(0xFF757575.toInt())
            comentariosTextView.text = "Toca el botón para capturar una foto y comenzar la inspección"
            comentariosTextView.setTextColor(0xFF757575.toInt())
            
            // Show capture button instead of retake button
            retakePhotoButton.text = "📷 Capturar Foto"
            retakePhotoButton.visibility = android.view.View.VISIBLE
            retakePhotoButton.setOnClickListener {
                launchCameraFromEmptyState()
            }
            
            Log.d("InspectionDetailActivity", "Loaded empty state")
            showLoading(false)
            
        } catch (e: Exception) {
            Log.e("InspectionDetailActivity", "Error loading empty state: ${e.message}")
        }
    }
    
    private fun launchCameraFromEmptyState() {
        try {
            val slot = intent.getStringExtra("slot") ?: return
            val inspectionViewId = intent.getIntExtra("inspectionViewId", -1)
            val inspectionViewImageId = intent.getIntExtra("inspectionViewImageId", -1)
            val inspectionViewDescription = intent.getStringExtra("inspectionViewDescription") ?: "Captura de inspección"
            val cameraPosition = intent.getStringExtra("cameraPosition")
            
            // Clear ALL data for this slot to start completely fresh
            clearAllDataForSlot(slot)
            
            // Notify InspectionActivity to clear slot data as well
            val resultIntent = Intent().apply {
                putExtra("action", "clear_slot_data")
                putExtra("slot", slot)
            }
            setResult(android.app.Activity.RESULT_OK, resultIntent)
            
            // Launch camera to capture photo
            val cameraIntent = Intent(this, LoadingActivity::class.java)
            cameraIntent.putExtra("captureMode", true)
            cameraIntent.putExtra("slot", slot)
            cameraIntent.putExtra("inspectionViewId", inspectionViewId)
            cameraIntent.putExtra("inspectionViewImageId", inspectionViewImageId)
            cameraIntent.putExtra("inspectionViewDescription", inspectionViewDescription)
            cameraIntent.putExtra("cameraPosition", cameraPosition)
            
            Log.d("InspectionDetailActivity", "Launching camera from empty state for slot=$slot, inspectionViewImageId=$inspectionViewImageId")
            startActivityForResult(cameraIntent, 3000) // Use specific requestCode for empty state capture
        } catch (e: Exception) {
            Log.e("InspectionDetailActivity", "Error launching camera from empty state: ${e.message}")
        }
    }
    
    private fun loadInspectionDataProcessing(inspectionData: InspectionData, storagePath: String?, uploadedPublicUrl: String?) {
        try {
            // Set title
            supportActionBar?.title = "Procesando Inspección"
            
            // Load image
            Glide.with(this)
                .load(inspectionData.imageUrl)
                .diskCacheStrategy(DiskCacheStrategy.NONE)
                .skipMemoryCache(true)
                .error(R.drawable.ic_camera_placeholder)
                .placeholder(R.drawable.ic_camera_placeholder)
                .into(imageView)
            
            // Show processing status
            // estadoTextView.text = "Procesando..."
            // estadoTextView.setTextColor(0xFF1976D2.toInt())
            comentariosTextView.text = "Ejecutando validaciones en background..."
            comentariosTextView.setTextColor(0xFF1976D2.toInt())
            
            // Hide retake button during processing
            retakePhotoButton.visibility = android.view.View.GONE
            
            // Start polling for completion
            if (storagePath != null && uploadedPublicUrl != null) {
               // startPollingForCompletion(inspectionData.slot, storagePath, uploadedPublicUrl, inspectionData.inspectionViewId)
            }
            
            showLoading(false)
            Log.d("InspectionDetailActivity", "Loaded processing inspection data for slot: ${inspectionData.slot}")
            
        } catch (e: Exception) {
            Log.e("InspectionDetailActivity", "Error loading processing inspection data: ${e.message}")
        }
    }
    
    private fun loadInspectionData(inspectionData: InspectionData) {
        try {
            // Set title
            supportActionBar?.title = "Detalle de Inspección"
            
            // Load image
            Glide.with(this)
                .load(inspectionData.imageUrl)
                .diskCacheStrategy(DiskCacheStrategy.NONE)
                .skipMemoryCache(true)
                .error(R.drawable.ic_camera_placeholder)
                .placeholder(R.drawable.ic_camera_placeholder)
                .listener(object : com.bumptech.glide.request.RequestListener<android.graphics.drawable.Drawable> {
                    override fun onLoadFailed(
                        e: com.bumptech.glide.load.engine.GlideException?,
                        model: Any?,
                        target: com.bumptech.glide.request.target.Target<android.graphics.drawable.Drawable>,
                        isFirstResource: Boolean
                    ): Boolean {
                        Log.e("InspectionDetailActivity", "Failed to load image: ${inspectionData.imageUrl}, error: ${e?.message}")
                        showLoading(false)
                        return false
                    }

                    override fun onResourceReady(
                        resource: android.graphics.drawable.Drawable,
                        model: Any,
                        target: com.bumptech.glide.request.target.Target<android.graphics.drawable.Drawable>,
                        dataSource: com.bumptech.glide.load.DataSource,
                        isFirstResource: Boolean
                    ): Boolean {
                        Log.d("InspectionDetailActivity", "Image loaded successfully: ${inspectionData.imageUrl}")
                        showLoading(false)
                        return false
                    }
                })
                .into(imageView)
            
            // Set estado
            applyStatusDisplay(inspectionData.estadoInspeccion)
            
            // Set comentarios
            comentariosTextView.text = "Comentarios:\n${inspectionData.comentariosInspeccion}"
            
            Log.d("InspectionDetailActivity", "Loaded inspection data for slot: ${inspectionData.slot}")
            
        } catch (e: Exception) {
            Log.e("InspectionDetailActivity", "Error loading inspection data: ${e.message}")
        }
    }
    
    private fun startPollingForCompletion(slot: String, storagePath: String, uploadedPublicUrl: String, inspectionViewId: Int) {
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        var attempts = 0
        val maxAttempts = 120 // 60 seconds max
        
        val runnable = object : Runnable {
            override fun run() {
                attempts++
                
                try {
                    val sharedPref = getSharedPreferences("inspection_data", android.content.Context.MODE_PRIVATE)
                    
                    // First check for progress updates
                    val progressKey = "${slot}_progress"
                    val progressMessage = sharedPref.getString(progressKey, "")
                    
                    // Debug: show all available keys
                    val allPrefKeys = sharedPref.all.keys
                    val progressKeys = allPrefKeys.filter { it.contains("_progress") }
                    Log.d("InspectionDetailActivity", "Polling attempt $attempts: reading key '$progressKey', found: '$progressMessage'")
                    Log.d("InspectionDetailActivity", "Available progress keys: $progressKeys")
                    Log.d("InspectionDetailActivity", "All SharedPreferences keys: $allPrefKeys")
                    
                    runOnUiThread {
                        if (progressMessage != null && progressMessage.isNotEmpty()) {
                            // Show specific precheck progress
                            comentariosTextView.text = progressMessage
                            Log.d("InspectionDetailActivity", "Updated progress: $progressMessage")
                        } else {
                            // Show generic progress with timer
                            val progressMsg = "Ejecutando validaciones en background... (${attempts}s)"
                            comentariosTextView.text = progressMsg
                            Log.d("InspectionDetailActivity", "No progress message found, showing generic: $progressMsg")
                        }
                    }
                    
                    // Then check if inspection data is now available
                    val estadoInspeccion = sharedPref.getString("${slot}_estadoInspeccion", "")
                    val comentariosInspeccion = sharedPref.getString("${slot}_comentariosInspeccion", "")
                    
                    if (estadoInspeccion != null && estadoInspeccion.isNotEmpty() && 
                        comentariosInspeccion != null && comentariosInspeccion.isNotEmpty() &&
                        estadoInspeccion != "Procesando...") {
                                
                                // Processing completed!
                                runOnUiThread {
                                    supportActionBar?.title = "Detalle de Inspección"
                                applyStatusDisplay(estadoInspeccion)
                                comentariosTextView.text = comentariosInspeccion
                                comentariosTextView.setTextColor(0xFF212121.toInt())
                                    
                                    // Show retake button
                                    retakePhotoButton.visibility = android.view.View.VISIBLE
                                    setupRetakeButton()
                                    
                                    // Clean up progress data
                                    sharedPref.edit().remove(progressKey).apply()
                                    
                                    Log.d("InspectionDetailActivity", "Processing completed for slot: $slot, estado: $estadoInspeccion")
                                }
                                return
                            }
                    
                    // Continue polling if not max attempts reached
                    if (attempts < maxAttempts) {
                        handler.postDelayed(this, 500) // Check every 500ms for more responsive updates
                    } else {
                        runOnUiThread {
                            estadoTextView.text = "Error: Tiempo agotado"
                            estadoTextView.setTextColor(0xFFF44336.toInt())
                            comentariosTextView.text = "Las validaciones tardaron demasiado tiempo. Intenta nuevamente."
                            retakePhotoButton.visibility = android.view.View.VISIBLE
                            setupRetakeButton()
                            
                            // Clean up progress data
                            sharedPref.edit().remove(progressKey).apply()
                        }
                        Log.w("InspectionDetailActivity", "Polling timeout for slot: $slot")
                    }
                    
                } catch (e: Exception) {
                    Log.e("InspectionDetailActivity", "Error in polling: ${e.message}")
                    if (attempts < maxAttempts) {
                        handler.postDelayed(this, 1000)
                    }
                }
            }
        }
        
        // Start polling immediately
        handler.post(runnable)
    }
    
    private fun startPollingForProgress(slot: String) {
        Log.d("InspectionDetailActivity", "startPollingForProgress called for slot: $slot")
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        var attempts = 0
        val maxAttempts = 60 // 60 seconds max
        
        val runnable = object : Runnable {
            override fun run() {
                attempts++
                
                try {
                    val sharedPref = getSharedPreferences("inspection_data", android.content.Context.MODE_PRIVATE)
                    
                    // Check for progress updates
                    val progressKey = "${slot}_progress"
                    val progressMessage = sharedPref.getString(progressKey, "")
                    
                    Log.d("InspectionDetailActivity", "Polling attempt $attempts: reading key '$progressKey', found: '$progressMessage'")
                    
                    runOnUiThread {
                        if (progressMessage != null && progressMessage.isNotEmpty()) {
                            // Show specific precheck progress
                            comentariosTextView.text = progressMessage
                            Log.d("InspectionDetailActivity", "Updated progress: $progressMessage")
                        } else {
                            // Show generic progress with timer
                            val progressMsg = "Ejecutando validaciones en background... (${attempts}s)"
                            comentariosTextView.text = progressMsg
                            Log.d("InspectionDetailActivity", "No progress message found, showing generic: $progressMsg")
                        }
                    }
                    
                    // Check if inspection data is now available
                    val estadoInspeccion = sharedPref.getString("${slot}_estadoInspeccion", "")
                    val comentariosInspeccion = sharedPref.getString("${slot}_comentariosInspeccion", "")
                    
                    if (estadoInspeccion != null && estadoInspeccion.isNotEmpty() && 
                        comentariosInspeccion != null && comentariosInspeccion.isNotEmpty() &&
                        estadoInspeccion != "Procesando...") {
                                
                                // Processing completed!
                                runOnUiThread {
                                    supportActionBar?.title = "Detalle de Inspección"
                                    applyStatusDisplay(estadoInspeccion)
                                    comentariosTextView.text = comentariosInspeccion
                                    comentariosTextView.setTextColor(0xFF212121.toInt())
                                    
                                    // Show retake button
                                    retakePhotoButton.visibility = android.view.View.VISIBLE
                                    setupRetakeButton()
                                    
                                    // Clean up progress data
                                    sharedPref.edit().remove(progressKey).apply()
                                    
                                    Log.d("InspectionDetailActivity", "Processing completed for slot: $slot, estado: $estadoInspeccion")
                                }
                                return
                            }
                    
                    // Continue polling if not max attempts reached
                    if (attempts < maxAttempts) {
                        handler.postDelayed(this, 500) // Check every 500ms for more responsive updates
                    } else {
                        runOnUiThread {
                            estadoTextView.text = "Error: Tiempo agotado"
                            estadoTextView.setTextColor(0xFFF44336.toInt())
                            comentariosTextView.text = "Las validaciones tardaron demasiado tiempo. Intenta nuevamente."
                            retakePhotoButton.visibility = android.view.View.VISIBLE
                            setupRetakeButton()
                            
                            // Clean up progress data
                            sharedPref.edit().remove(progressKey).apply()
                        }
                        Log.w("InspectionDetailActivity", "Polling timeout for slot: $slot")
                    }
                    
                } catch (e: Exception) {
                    Log.e("InspectionDetailActivity", "Error in polling: ${e.message}")
                    if (attempts < maxAttempts) {
                        handler.postDelayed(this, 1000)
                    }
                }
            }
        }
        
        // Start polling immediately
        handler.post(runnable)
    }

    private fun startPrechecksInBackground(slot: String, storagePath: String, uploadedPublicUrl: String, inspectionViewId: Int) {
        // Get inspectionViewImageId from intent
        val inspectionViewImageId = intent.getIntExtra("inspectionViewImageId", -1)
        
        kotlinx.coroutines.GlobalScope.launch {
            try {
                Log.d("InspectionDetailActivity", "Starting prechecks in background for slot: $slot, inspectionViewImageId: $inspectionViewImageId")
                
                val prechecks = com.example.myapplication.SupabaseClientProvider.getPrechecksForInspectionView(inspectionViewId)
                Log.d("InspectionDetailActivity", "Found ${prechecks.size} prechecks for inspectionViewId=$inspectionViewId")
                
                if (prechecks.isEmpty()) {
                    runOnUiThread {
                        applyStatusDisplay("Aprobada")
                        comentariosTextView.text = "Sin validaciones requeridas"
                        comentariosTextView.setTextColor(0xFF212121.toInt())
                        retakePhotoButton.visibility = android.view.View.VISIBLE
                        setupRetakeButton()
                    }
                    clearProgressFromSharedPrefs(slot)
                    clearProcessingStateFromSharedPrefs(slot)
                    notifyInspectionActivitySlotUpdate(slot, "Aprobada")
                    return@launch
                }

                // Sort prechecks by order column
                val sortedPrechecks = prechecks.sortedBy { it.order }
                Log.d("InspectionDetailActivity", "Sorted prechecks by order: $sortedPrechecks")
                
                var inspectionDataHandled = false
                
                for (i in sortedPrechecks.indices) {
                    val p = sortedPrechecks[i]
                    val isLastPrecheck = (i == sortedPrechecks.size - 1)
                    
                    runOnUiThread {
                        val stepMsg = "Validando paso ${i + 1} de ${sortedPrechecks.size} (Order: ${p.order})"
                        val detailMsg = "Validando ${p.name}"
                        
                        comentariosTextView.text = detailMsg
                        
                        // Save progress to SharedPreferences for persistence
                        saveProgressToSharedPrefs(slot, detailMsg)
                        
                        Log.d("InspectionDetailActivity", "Updated progress for slot $slot: $stepMsg, detail: $detailMsg")
                    }
                    
                    val bodyJson = org.json.JSONObject().apply {
                        put("imageUrl", storagePath)
                        put("responseValue", p.responseValue)
                        put("inspection_view_image_id", inspectionViewImageId)
                    }.toString()
                    
                    var responseText: String? = null
                    var primaryApiSucceeded = false
                    
                    // Try primary API first (with 3 retries internally)
                    try {
                        Log.d("InspectionDetailActivity", "=== Starting precheck for ${p.name} ===")
                        Log.d("InspectionDetailActivity", "Primary API URL: ${p.url}")
                        Log.d("InspectionDetailActivity", "Fallback API URL: ${p.retryApiUrl}")
                        responseText = com.example.myapplication.SupabaseClientProvider.postJson(p.url, bodyJson)
                        
                        // Verify that we got a valid response (not null and not empty)
                        if (responseText != null && responseText.isNotEmpty()) {
                            primaryApiSucceeded = true
                            Log.d("InspectionDetailActivity", "✓ Primary API succeeded - response length: ${responseText.length}, preview: ${responseText.take(100)}")
                            Log.d("InspectionDetailActivity", "✓ Will NOT use fallback API since primary succeeded")
                        } else {
                            Log.w("InspectionDetailActivity", "⚠ Primary API returned empty response")
                            // Treat empty response as failure, but check if it's a 500 before using fallback
                        }
                    } catch (e: Exception) {
                        // Extract HTTP status code from exception message if available
                        // Format: "POST failed: ${resp.code} - $respBody"
                        val errorMessage = e.message ?: ""
                        val statusCode = extractStatusCodeFromError(errorMessage)
                        
                        // Check if this is a timeout exception
                        val isTimeout = e is SocketTimeoutException || 
                                       e is InterruptedIOException ||
                                       errorMessage.contains("timeout", ignoreCase = true) ||
                                       errorMessage.contains("timed out", ignoreCase = true)
                        
                        if (isTimeout) {
                            Log.w("InspectionDetailActivity", "Primary API timed out after 90 seconds: ${e.javaClass.simpleName}")
                        } else {
                            Log.e("InspectionDetailActivity", "Primary API failed: $errorMessage (${e.javaClass.simpleName})")
                        }
                        Log.d("InspectionDetailActivity", "Extracted status code: $statusCode")
                        
                        // Only use fallback API if:
                        // 1. The error is a 500 (server error), OR
                        // 2. It's a timeout (server/network issue), OR
                        // 3. We cannot determine the status code (treat as potential server issue)
                        // But NOT for client errors (400-499) which indicate bad request/data
                        val shouldUseFallback = when {
                            statusCode == 500 -> {
                                Log.d("InspectionDetailActivity", "Primary API returned 500, will use fallback")
                                true
                            }
                            isTimeout -> {
                                Log.d("InspectionDetailActivity", "Primary API timed out after 90s, will use fallback")
                                true
                            }
                            statusCode in 400..499 -> {
                                Log.d("InspectionDetailActivity", "Primary API returned client error ($statusCode), will NOT use fallback")
                                true
                            }
                            statusCode == null -> {
                                // Can't determine status code - could be network error or other issue
                                // Only use fallback if it's available, but log it
                                Log.w("InspectionDetailActivity", "Could not determine status code (${e.javaClass.simpleName}), will use fallback as last resort")
                                true // Use fallback as last resort
                            }
                            else -> {
                                Log.d("InspectionDetailActivity", "Primary API returned status $statusCode, will NOT use fallback")
                                true
                            }
                        }
                        
                        if (shouldUseFallback && !p.retryApiUrl.isNullOrEmpty()) {
                            try {
                                Log.d("InspectionDetailActivity", "Trying fallback API: ${p.retryApiUrl}")
                                responseText = com.example.myapplication.SupabaseClientProvider.postJson(p.retryApiUrl, bodyJson)
                                if (responseText != null && responseText.isNotEmpty()) {
                                    primaryApiSucceeded = true
                                    Log.d("InspectionDetailActivity", "Fallback API succeeded")
                                } else {
                                    Log.w("InspectionDetailActivity", "Fallback API returned empty response")
                                }
                            } catch (fallbackException: Exception) {
                                Log.e("InspectionDetailActivity", "Fallback API also failed: ${fallbackException.message}")
                                runOnUiThread {
                                    android.widget.Toast.makeText(
                                        this@InspectionDetailActivity,
                                        "Sobrecarga del servidor",
                                        android.widget.Toast.LENGTH_LONG
                                    ).show()
                                }
                                val detailMessage = "Sobrecarga del servidor en '${p.name}' (API principal y fallback)"
                                handleTerminalPrecheckError(
                                    slot = slot,
                                    inspectionViewId = inspectionViewId,
                                    inspectionViewImageId = inspectionViewImageId,
                                    uploadedPublicUrl = uploadedPublicUrl,
                                    statusLabel = "Error precheck - servidor",
                                    detailMessage = detailMessage
                                )
                                return@launch
                            }
                        } else if (!shouldUseFallback) {
                            // Not a 500 error or client error - don't use fallback, treat as terminal error
                            val errorType = when {
                                statusCode in 400..499 -> "Error del cliente"
                                statusCode in 500..599 -> "Error del servidor"
                                else -> "Error desconocido"
                            }
                            val statusLabel = if (statusCode != null) {
                                "Error precheck - código $statusCode"
                            } else {
                                "Error precheck - desconocido"
                            }
                            val detailMessage = if (statusCode != null) {
                                "$errorType (código $statusCode) al validar '${p.name}': ${errorMessage.take(200)}"
                            } else {
                                "Error al validar '${p.name}': ${errorMessage.take(200)}"
                            }
                            Log.e("InspectionDetailActivity", "Primary API failed with non-retryable error: $detailMessage")
                            handleTerminalPrecheckError(
                                slot = slot,
                                inspectionViewId = inspectionViewId,
                                inspectionViewImageId = inspectionViewImageId,
                                uploadedPublicUrl = uploadedPublicUrl,
                                statusLabel = statusLabel,
                                detailMessage = detailMessage
                            )
                            return@launch
                        } else {
                            // No fallback API available
                            Log.e("InspectionDetailActivity", "Primary API failed but no fallback API available")
                            runOnUiThread {
                                android.widget.Toast.makeText(
                                    this@InspectionDetailActivity,
                                    "Sobrecarga del servidor",
                                    android.widget.Toast.LENGTH_LONG
                                ).show()
                            }
                            val detailMessage = "Sobrecarga del servidor en '${p.name}' (sin API alternativa)"
                            handleTerminalPrecheckError(
                                slot = slot,
                                inspectionViewId = inspectionViewId,
                                inspectionViewImageId = inspectionViewImageId,
                                uploadedPublicUrl = uploadedPublicUrl,
                                statusLabel = "Error precheck - servidor",
                                detailMessage = detailMessage
                            )
                            return@launch
                        }
                    }
                    
                    // Verify we have a valid response
                    if (!primaryApiSucceeded || responseText == null || responseText.isEmpty()) {
                        Log.e("InspectionDetailActivity", "No valid response after primary/fallback API calls. primaryApiSucceeded=$primaryApiSucceeded, responseText is null=${responseText == null}, isEmpty=${responseText?.isEmpty()}")
                        val detailMessage = "Respuesta vacía al validar '${p.name}'"
                        handleTerminalPrecheckError(
                            slot = slot,
                            inspectionViewId = inspectionViewId,
                            inspectionViewImageId = inspectionViewImageId,
                            uploadedPublicUrl = uploadedPublicUrl,
                            statusLabel = "Error precheck - respuesta vacía",
                            detailMessage = detailMessage
                        )
                        return@launch
                    }
                    
                    val success = try {
                        val responseJson = org.json.JSONObject(responseText)
                        responseJson.getBoolean("success")
                    } catch (e: Exception) {
                        Log.e("InspectionDetailActivity", "Error parsing response JSON: ${e.message}")
                        false
                    }
                    
                    // Check if this is the last precheck and has inspection data
                    var inspectionData: org.json.JSONObject? = null
                    if (isLastPrecheck && success) {
                        try {
                            val responseJson = org.json.JSONObject(responseText)
                            if (responseJson.has("estado_inspeccion") && responseJson.has("comentarios_inspeccion")) {
                                inspectionData = responseJson
                                Log.d("InspectionDetailActivity", "Inspection data found: ${inspectionData.toString()}")
                            }
                        } catch (e: Exception) {
                            Log.e("InspectionDetailActivity", "Error parsing inspection data: ${e.message}")
                        }
                    }


                    // En caso que no pase la validacion y no sea la ultima validacion
                    if (!success && !isLastPrecheck) {
                        runOnUiThread {
                            // Save failed precheck result as inspection data (don't delete image)
                            val failedInspectionData = InspectionData(
                                imageUrl = uploadedPublicUrl,
                                estadoInspeccion = "Rechazada",
                                comentariosInspeccion = p.errorMessage,
                                inspectionViewId = inspectionViewId,
                                timestamp = System.currentTimeMillis(),
                                slot = slot,
                                inspectionViewImageId = inspectionViewImageId
                            )
                            saveInspectionDataToSharedPrefs(failedInspectionData)
                            
                            // Update the inspection view image with status and comments
                            Log.d("InspectionDetailActivity", "Precheck failed - About to update inspection view image: inspectionViewImageId=$inspectionViewImageId, status=Rechazada")
                            if (inspectionViewImageId != -1) {
                                kotlinx.coroutines.GlobalScope.launch {
                                    Log.d("InspectionDetailActivity", "Calling updateInspectionViewImageStatus (failed precheck) with inspectionViewImageId=$inspectionViewImageId, status=Rechazada, comments=${p.errorMessage}")
                                    val result = InspectionRepository.updateInspectionViewImageStatus(
                                        inspectionViewImageId = inspectionViewImageId,
                                        status = "Rechazada",
                                        comments = p.errorMessage
                                    )
                                    if (result.isSuccess) {
                                        Log.d("InspectionDetailActivity", "Updated inspection view image status to Rechazada")
                                    } else {
                                        Log.e("InspectionDetailActivity", "Error updating inspection view image status: ${result.exceptionOrNull()?.message}")
                                    }
                                }
                            } else {
                                Log.w("InspectionDetailActivity", "Cannot update inspection view image (precheck failed): inspectionViewImageId is -1")
                            }
                            
                            // Notify InspectionActivity to update slot status
                            notifyInspectionActivitySlotUpdate(slot, "Rechazada")
                            
                            applyStatusDisplay("Rechazada")
                            comentariosTextView.text = p.errorMessage
                            comentariosTextView.setTextColor(0xFF212121.toInt())
                            retakePhotoButton.visibility = android.view.View.VISIBLE
                            setupRetakeButton()

                            
                            

                            clearProgressFromSharedPrefs(slot)
                            clearProcessingStateFromSharedPrefs(slot)
                            
                            Log.d("InspectionDetailActivity", "Precheck failed for slot: $slot, saving as rejected inspection data")
                        }
                        return@launch
                    }
                    
                    // Handle inspection data if present (last precheck with data)
                    if (isLastPrecheck && inspectionData != null) {
                        Log.d("InspectionDetailActivity", "isLastPrecheck and have inspectionData")
                    
                        inspectionDataHandled = true
                        runOnUiThread {
                            try {
                                val estadoInspeccion = inspectionData.getString("estado_inspeccion")
                                val comentariosInspeccion = inspectionData.getString("comentarios_inspeccion")
                                
                                // Save inspection data locally
                                val inspectionDataObj = InspectionData(
                                    imageUrl = uploadedPublicUrl,
                                    estadoInspeccion = estadoInspeccion,
                                    comentariosInspeccion = comentariosInspeccion,
                                    inspectionViewId = inspectionViewId,
                                    timestamp = System.currentTimeMillis(),
                                    slot = slot,
                                    inspectionViewImageId = inspectionViewImageId
                                )
                                saveInspectionDataToSharedPrefs(inspectionDataObj)
                                
                                // Update the inspection view image with status and comments
                                Log.d("InspectionDetailActivity", "About to update inspection view image: inspectionViewImageId=$inspectionViewImageId, status=$estadoInspeccion")
                                Log.d("InspectionDetailActivity", "Checking inspectionViewImageId: $inspectionViewImageId (is -1? ${inspectionViewImageId == -1})")
                                if (inspectionViewImageId != -1) {
                                    Log.d("InspectionDetailActivity", "InspectionViewImageId is valid, launching coroutine to update status")
                                    kotlinx.coroutines.GlobalScope.launch {
                                        try {
                                            Log.d("InspectionDetailActivity", "Inside coroutine - Calling updateInspectionViewImageStatus with inspectionViewImageId=$inspectionViewImageId, status=$estadoInspeccion, comments=$comentariosInspeccion")
                                            val result = InspectionRepository.updateInspectionViewImageStatus(
                                                inspectionViewImageId = inspectionViewImageId,
                                                status = estadoInspeccion,
                                                comments = comentariosInspeccion
                                            )
                                            if (result.isSuccess) {
                                                Log.d("InspectionDetailActivity", "SUCCESS: Updated inspection view image with status: $estadoInspeccion")
                                            } else {
                                                Log.e("InspectionDetailActivity", "FAILED: Error updating inspection view image status: ${result.exceptionOrNull()?.message}")
                                            }
                                        } catch (e: Exception) {
                                            Log.e("InspectionDetailActivity", "EXCEPTION in updateInspectionViewImageStatus coroutine: ${e.message}", e)
                                        }
                                    }
                                    Log.d("InspectionDetailActivity", "Coroutine launched for status update")
                                } else {
                                    Log.w("InspectionDetailActivity", "CANNOT UPDATE: inspectionViewImageId is -1")
                                }
                                
                                // Notify InspectionActivity to update slot status
                                notifyInspectionActivitySlotUpdate(slot, estadoInspeccion)
                                
                                // Update UI with inspection status
                                supportActionBar?.title = "Detalle de Inspección"
                                applyStatusDisplay(estadoInspeccion)
                                comentariosTextView.text = comentariosInspeccion
                                comentariosTextView.setTextColor(0xFF212121.toInt())

                                if (inspectionViewImageId > 0) {
                                    loadDamages(inspectionViewImageId)
                                }
                                
                                // Show retake button
                                retakePhotoButton.visibility = android.view.View.VISIBLE
                                setupRetakeButton()
                                
                                // Clear progress since inspection is completed
                                clearProgressFromSharedPrefs(slot)
                                clearProcessingStateFromSharedPrefs(slot)
                                
                                Log.d("InspectionDetailActivity", "Inspection data handled for slot: $slot, estado: $estadoInspeccion")
                            } catch (e: Exception) {
                                Log.e("InspectionDetailActivity", "Error handling inspection data: ${e.message}")
                            }
                        }
                        return@launch
                    }
                }
                
                // Only execute normal success flow if no inspection data was handled
                if (!inspectionDataHandled) {

                    Log.d("InspectionDetailActivity", "No inspection data handled → normal success flow for slot=$slot")
                    
                    // runOnUiThread {
                    //     // Save inspection data locally with "Aprobada" status
                    //     val inspectionDataObj = InspectionData(
                    //         imageUrl = uploadedPublicUrl,
                    //         estadoInspeccion = "Aprobada",
                    //         comentariosInspeccion = "Validado exitosamente",
                    //         inspectionViewId = inspectionViewId,
                    //         timestamp = System.currentTimeMillis(),
                    //         slot = slot,
                    //         inspectionViewImageId = inspectionViewImageId
                    //     )
                    //     saveInspectionDataToSharedPrefs(inspectionDataObj)
                        
                    //     // Update the inspection view image with status and comments
                    //     Log.d("InspectionDetailActivity", "No inspection data - About to update inspection view image: inspectionViewImageId=$inspectionViewImageId, status=Aprobada")
                    //     if (inspectionViewImageId != -1) {
                    //         kotlinx.coroutines.GlobalScope.launch {
                    //             Log.d("InspectionDetailActivity", "Calling updateInspectionViewImageStatus (normal success) with inspectionViewImageId=$inspectionViewImageId, status=Aprobada, comments=Validado exitosamente")
                    //             val result = InspectionRepository.updateInspectionViewImageStatus(
                    //                 inspectionViewImageId = inspectionViewImageId,
                    //                 status = "Aprobada",
                    //                 comments = "Validado exitosamente"
                    //             )
                    //             if (result.isSuccess) {
                    //                 Log.d("InspectionDetailActivity", "Updated inspection view image status to Aprobada")
                    //             } else {
                    //                 Log.e("InspectionDetailActivity", "Error updating inspection view image status: ${result.exceptionOrNull()?.message}")
                    //             }
                    //         }
                    //     } else {
                    //         Log.w("InspectionDetailActivity", "Cannot update inspection view image (normal success): inspectionViewImageId is -1")
                    //     }
                        
                    //     applyStatusDisplay("Aprobada")
                    //     comentariosTextView.text = "Validado exitosamente"
                    //     comentariosTextView.setTextColor(0xFF212121.toInt())
                    //     retakePhotoButton.visibility = android.view.View.VISIBLE
                    //     setupRetakeButton()
                        
                    //     // Clear progress since inspection is completed
                    //     clearProgressFromSharedPrefs(slot)
                    //     clearProcessingStateFromSharedPrefs(slot)
                        
                    //     // Notify InspectionActivity to update slot status
                    //     notifyInspectionActivitySlotUpdate(slot, "Aprobada")
                        
                    //     Log.d("InspectionDetailActivity", "No inspection data handled → normal success flow for slot=$slot")
                    // }
                }
                
            } catch (e: Exception) {
                Log.e("InspectionDetailActivity", "Precheck error: ${e.message}", e)
                val detailMessage = "Error general en prechecks: ${e.message ?: "sin mensaje"}"
                handleTerminalPrecheckError(
                    slot = slot,
                    inspectionViewId = inspectionViewId,
                    inspectionViewImageId = inspectionViewImageId,
                    uploadedPublicUrl = uploadedPublicUrl,
                    statusLabel = "Error precheck - general",
                    detailMessage = detailMessage
                )
            }
        }
    }
    
    private fun saveInspectionDataToSharedPrefs(inspectionData: InspectionData) {
        try {
            val sharedPref = getSharedPreferences("inspection_data", android.content.Context.MODE_PRIVATE)
            val editor = sharedPref.edit()
            val baseKey = inspectionData.slot
            
            // Save all inspection data fields
            editor.putString("${baseKey}_imageUrl", inspectionData.imageUrl)
            editor.putString("${baseKey}_estadoInspeccion", inspectionData.estadoInspeccion)
            editor.putString("${baseKey}_comentariosInspeccion", inspectionData.comentariosInspeccion)
            editor.putInt("${baseKey}_inspectionViewId", inspectionData.inspectionViewId)
            
            editor.apply()
            Log.d("InspectionDetailActivity", "Saved inspection data for slot: ${inspectionData.slot}")
        } catch (e: Exception) {
            Log.e("InspectionDetailActivity", "Error saving inspection data: ${e.message}")
        }
    }

    

    private fun setupRetakeButton() {
        retakePhotoButton.setOnClickListener {
            try {
                // Get slot information from multiple sources
                val slot = inspectionData?.slot ?: intent.getStringExtra("slot")
                val inspectionViewId = inspectionData?.inspectionViewId ?: intent.getIntExtra("inspectionViewId", -1)
                val inspectionViewImageId = intent.getIntExtra("inspectionViewImageId", -1)
                
                if (slot != null && inspectionViewId > 0) {
                    Log.d("InspectionDetailActivity", "Setting up retake button for slot: $slot, inspectionViewId: $inspectionViewId, inspectionViewImageId: $inspectionViewImageId")
                    
                    // Clear ALL data for this slot to start completely fresh
                    clearAllDataForSlot(slot)
                    
                    // Notify InspectionActivity to clear slot data as well
                    val resultIntent = Intent().apply {
                        putExtra("action", "clear_slot_data")
                        putExtra("slot", slot)
                    }
                    setResult(android.app.Activity.RESULT_OK, resultIntent)
                    
                    // Launch camera to retake photo
                    val cameraIntent = Intent(this, LoadingActivity::class.java)
                    cameraIntent.putExtra("captureMode", true)
                    cameraIntent.putExtra("slot", slot)
                    cameraIntent.putExtra("inspectionViewId", inspectionViewId)
                    cameraIntent.putExtra("inspectionViewImageId", inspectionViewImageId)
                    cameraIntent.putExtra("inspectionViewDescription", "Re-captura de inspección")
                    cameraIntent.putExtra("cameraPosition", null as String?) // Will be fetched from InspectionView
                    
                    Log.d("InspectionDetailActivity", "Launching retake capture for slot=$slot")
                    startActivityForResult(cameraIntent, 3000) // Use specific requestCode for retake from detail view
                } else {
                    Log.e("InspectionDetailActivity", "Cannot setup retake button: slot=$slot, inspectionViewId=$inspectionViewId")
                    android.widget.Toast.makeText(this, "Error: No se puede obtener información del slot", android.widget.Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Log.e("InspectionDetailActivity", "Error in setupRetakeButton: ${e.message}")
                android.widget.Toast.makeText(this, "Error al configurar botón de retake: ${e.message}", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }
    
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        
        if (requestCode == 3000 || requestCode == 3001) {
            Log.d("InspectionDetailActivity", "Received result from camera: resultCode=$resultCode")
            Log.d("InspectionDetailActivity", "Data extras: ${data?.extras}")
            
            if (resultCode == android.app.Activity.RESULT_OK && data != null) {
                val uploadedUrl = data.getStringExtra("uploadedUrl")
                val storagePath = data.getStringExtra("storagePath")
                val slot = data.getStringExtra("slot")
                val inspectionViewId = data.getIntExtra("inspectionViewId", -1)
                
                if (uploadedUrl != null && storagePath != null && slot != null) {
                    // Save processing state and start prechecks in the background
                    saveProcessingStateToSharedPrefs(slot, uploadedUrl, inspectionViewId)
                    
                    // Start prechecks in background
                    startPrechecksInBackground(slot, storagePath, uploadedUrl, inspectionViewId)
                    
                    // Return to InspectionActivity (slots view) immediately
                    // The prechecks will run in the background and update the slot when complete
                    val resultIntent = Intent().apply {
                        putExtra("action", "photo_uploaded")
                        putExtra("slot", slot)
                    }
                    setResult(android.app.Activity.RESULT_OK, resultIntent)
                    finish()
                } else {
                    Log.e("InspectionDetailActivity", "Missing data in camera result")
                    finish()
                }
            } else {
                Log.d("InspectionDetailActivity", "Camera result not OK or no data, finishing")
                finish()
            }
        }
    }
    
    private fun switchToProcessingState(uploadedUrl: String, storagePath: String, slot: String, inspectionViewId: Int) {
        try {
            // Save processing state to SharedPreferences
            saveProcessingStateToSharedPrefs(slot, uploadedUrl, inspectionViewId)
            
            // Update title
            supportActionBar?.title = "Procesando Inspección"
            
            // Load the captured image
            Glide.with(this)
                .load(uploadedUrl)
                .diskCacheStrategy(DiskCacheStrategy.NONE)
                .skipMemoryCache(true)
                .error(R.drawable.ic_camera_placeholder)
                .placeholder(R.drawable.ic_camera_placeholder)
                .into(imageView)
            
            // Show processing status
            estadoTextView.text = "Procesando..."
            estadoTextView.setTextColor(0xFF1976D2.toInt())
            
            // Try to load saved progress first
            val savedProgress = loadProgressFromSharedPrefs(slot)
            if (savedProgress != null && savedProgress.isNotEmpty()) {
                comentariosTextView.text = savedProgress
                Log.d("InspectionDetailActivity", "Loaded saved progress for slot $slot: $savedProgress")
            } else {
                comentariosTextView.text = "Ejecutando validaciones en background..."
            }
            comentariosTextView.setTextColor(0xFF1976D2.toInt())
            
            // Hide capture button during processing
            retakePhotoButton.visibility = android.view.View.GONE
            
            // Prechecks will be started directly from onActivityResult
            
            showLoading(false)
            Log.d("InspectionDetailActivity", "Switched to processing state for slot: $slot")
            
        } catch (e: Exception) {
            Log.e("InspectionDetailActivity", "Error switching to processing state: ${e.message}")
        }
    }
    
    private fun deleteInspectionDataForSlot(slot: String) {
        try {
            val sharedPref = getSharedPreferences("inspection_data", android.content.Context.MODE_PRIVATE)
            val allKeys = sharedPref.all.keys
            val slotKeys = allKeys.filter { it.startsWith("${slot}_") }
            
            val editor = sharedPref.edit()
            slotKeys.forEach { key ->
                editor.remove(key)
            }
            editor.apply()
            
            Log.d("InspectionDetailActivity", "Deleted inspection data for slot: $slot")
        } catch (e: Exception) {
            Log.e("InspectionDetailActivity", "Error deleting inspection data: ${e.message}")
        }
    }
    
    private fun saveProgressToSharedPrefs(slot: String, progressMessage: String) {
        try {
            val sharedPref = getSharedPreferences("inspection_data", android.content.Context.MODE_PRIVATE)
            val editor = sharedPref.edit()
            val key = "${slot}_progress"
            
            Log.d("InspectionDetailActivity", "Saving progress - slot: '$slot', key: '$key', message: '$progressMessage'")
            
            editor.putString(key, progressMessage)
            val success = editor.commit() // Use commit() for immediate writing
            
            Log.d("InspectionDetailActivity", "Progress saved for slot $slot: $progressMessage, success: $success")
        } catch (e: Exception) {
            Log.e("InspectionDetailActivity", "Error saving progress: ${e.message}")
        }
    }
    
    private fun loadProgressFromSharedPrefs(slot: String): String? {
        try {
            val sharedPref = getSharedPreferences("inspection_data", android.content.Context.MODE_PRIVATE)
            val key = "${slot}_progress"
            val progressMessage = sharedPref.getString(key, "")
            
            Log.d("InspectionDetailActivity", "Loading progress for slot '$slot', key: '$key', found: '$progressMessage'")
            
            return if (progressMessage != null && progressMessage.isNotEmpty()) {
                progressMessage
            } else {
                null
            }
        } catch (e: Exception) {
            Log.e("InspectionDetailActivity", "Error loading progress: ${e.message}")
            return null
        }
    }
    
    private fun clearProgressFromSharedPrefs(slot: String) {
        try {
            val sharedPref = getSharedPreferences("inspection_data", android.content.Context.MODE_PRIVATE)
            val editor = sharedPref.edit()
            val key = "${slot}_progress"
            
            Log.d("InspectionDetailActivity", "Clearing progress for slot '$slot', key: '$key'")
            
            editor.remove(key)
            editor.apply()
            
            Log.d("InspectionDetailActivity", "Progress cleared for slot: $slot")
        } catch (e: Exception) {
            Log.e("InspectionDetailActivity", "Error clearing progress: ${e.message}")
        }
    }
    
    private fun clearProcessingStateFromSharedPrefs(slot: String) {
        try {
            val sharedPref = getSharedPreferences("inspection_data", android.content.Context.MODE_PRIVATE)
            val editor = sharedPref.edit()
            val key = "${slot}_processing"
            
            Log.d("InspectionDetailActivity", "Clearing processing state for slot '$slot', key: '$key'")
            
            editor.remove(key)
            editor.remove("${key}_uploadedUrl")
            editor.remove("${key}_inspectionViewId")
            editor.apply()
            
            Log.d("InspectionDetailActivity", "Processing state cleared for slot: $slot")
        } catch (e: Exception) {
            Log.e("InspectionDetailActivity", "Error clearing processing state: ${e.message}")
        }
    }
    
    private fun clearAllDataForSlot(slot: String) {
        try {
            val sharedPref = getSharedPreferences("inspection_data", android.content.Context.MODE_PRIVATE)
            val editor = sharedPref.edit()
            val allKeys = sharedPref.all.keys
            
            Log.d("InspectionDetailActivity", "Clearing ALL data for slot: '$slot'")
            Log.d("InspectionDetailActivity", "All keys before cleaning: $allKeys")
            
            // Find all keys that belong to this slot
            val slotKeys = allKeys.filter { it.startsWith("${slot}_") }
            
            Log.d("InspectionDetailActivity", "Keys to remove for slot '$slot': $slotKeys")
            
            // Remove all keys related to this slot
            slotKeys.forEach { key ->
                editor.remove(key)
                Log.d("InspectionDetailActivity", "Removing key: $key")
            }
            
            val success = editor.commit() // Use commit() for immediate writing
            
            Log.d("InspectionDetailActivity", "All data cleared for slot '$slot', success: $success")
            
            // Verify cleanup
            val remainingKeys = sharedPref.all.keys
            val remainingSlotKeys = remainingKeys.filter { it.startsWith("${slot}_") }
            
            if (remainingSlotKeys.isEmpty()) {
                Log.d("InspectionDetailActivity", "✅ Cleanup successful: No keys remaining for slot '$slot'")
            } else {
                Log.w("InspectionDetailActivity", "⚠️ Cleanup incomplete: Remaining keys for slot '$slot': $remainingSlotKeys")
            }
            
        } catch (e: Exception) {
            Log.e("InspectionDetailActivity", "Error clearing all data for slot '$slot': ${e.message}")
        }
    }
    
    private fun notifyInspectionActivitySlotUpdate(slot: String, estadoInspeccion: String) {
        try {
            Log.d("InspectionDetailActivity", "Notifying InspectionActivity of slot update: $slot -> $estadoInspeccion")
            
            val resultIntent = Intent().apply {
                putExtra("action", "update_slot_status")
                putExtra("slot", slot)
                putExtra("estadoInspeccion", estadoInspeccion)
            }
            setResult(android.app.Activity.RESULT_OK, resultIntent)
            
        } catch (e: Exception) {
            Log.e("InspectionDetailActivity", "Error notifying InspectionActivity: ${e.message}")
        }
    }
    
    private fun saveProcessingStateToSharedPrefs(slot: String, uploadedUrl: String, inspectionViewId: Int) {
        try {
            val sharedPref = getSharedPreferences("inspection_data", android.content.Context.MODE_PRIVATE)
            val editor = sharedPref.edit()
            val key = "${slot}_processing"
            
            Log.d("InspectionDetailActivity", "Saving processing state for slot '$slot', key: '$key'")
            
            // Save as boolean for processing state
            editor.putBoolean(key, true)
            // Save additional data in separate keys
            editor.putString("${key}_uploadedUrl", uploadedUrl)
            editor.putInt("${key}_inspectionViewId", inspectionViewId)
            editor.apply()
            
            Log.d("InspectionDetailActivity", "Processing state saved for slot: $slot")
        } catch (e: Exception) {
            Log.e("InspectionDetailActivity", "Error saving processing state: ${e.message}")
        }
    }
    
    private fun hasProcessingInProgress(slot: String): Boolean {
        try {
            val sharedPref = getSharedPreferences("inspection_data", android.content.Context.MODE_PRIVATE)
            
            // Check if there's a processing state saved
            val processingKey = "${slot}_processing"
            val isProcessing = sharedPref.getBoolean(processingKey, false)
            
            // Check if there's saved progress
            val progressKey = "${slot}_progress"
            val progressMessage = sharedPref.getString(progressKey, "")
            
            val hasProgress = progressMessage != null && progressMessage.isNotEmpty()
            
            Log.d("InspectionDetailActivity", "Checking processing status for slot '$slot': isProcessing=$isProcessing, hasProgress=$hasProgress")
            
            return isProcessing || hasProgress
        } catch (e: Exception) {
            Log.e("InspectionDetailActivity", "Error checking processing status: ${e.message}")
            return false
        }
    }
    
    private fun restoreProcessingState(slot: String) {
        try {
            Log.d("InspectionDetailActivity", "Restoring processing state for slot: $slot")
            
            val sharedPref = getSharedPreferences("inspection_data", android.content.Context.MODE_PRIVATE)
            
            // First try to get from processing state
            val processingKey = "${slot}_processing"
            val uploadedUrl = sharedPref.getString("${processingKey}_uploadedUrl", "")
            val inspectionViewId = sharedPref.getInt("${processingKey}_inspectionViewId", 0)
            
            if (uploadedUrl != null && uploadedUrl.isNotEmpty()) {
                // Load the image
                Glide.with(this)
                    .load(uploadedUrl)
                    .diskCacheStrategy(DiskCacheStrategy.NONE)
                    .skipMemoryCache(true)
                    .error(R.drawable.ic_camera_placeholder)
                    .placeholder(R.drawable.ic_camera_placeholder)
                    .into(imageView)
                
                // Set processing state
                supportActionBar?.title = "Procesando Inspección"
                estadoTextView.text = "Procesando..."
                estadoTextView.setTextColor(0xFF1976D2.toInt())
                
                // Load saved progress
                val savedProgress = loadProgressFromSharedPrefs(slot)
                if (savedProgress != null && savedProgress.isNotEmpty()) {
                    comentariosTextView.text = savedProgress
                    Log.d("InspectionDetailActivity", "Restored saved progress: $savedProgress")
                } else {
                    comentariosTextView.text = "Ejecutando validaciones en background..."
                }
                comentariosTextView.setTextColor(0xFF1976D2.toInt())
                
                // Hide retake button during processing
                retakePhotoButton.visibility = android.view.View.GONE
                
                // Start polling for progress updates since we're in processing state
                Log.d("InspectionDetailActivity", "Starting polling for restored processing state for slot: $slot")
               // startPollingForProgress(slot)
                
                Log.d("InspectionDetailActivity", "Processing state restored for slot: $slot")
                showLoading(false)
                return
            }
            
            Log.d("InspectionDetailActivity", "No processing state found for slot: $slot")
            
        } catch (e: Exception) {
            Log.e("InspectionDetailActivity", "Error restoring processing state: ${e.message}")
            loadEmptyState()
        }
    }
    
    private fun loadInspectionDataFromDatabase(inspectionViewImageId: Int, slot: String) {
        lifecycleScope.launch {
            try {
                Log.d("InspectionDetailActivity", "Loading inspection data from database for inspectionViewImageId: $inspectionViewImageId, slot: $slot")
                showLoading(true)
                
                // Fetch the inspection view image from database
                val url = "${BuildConfig.SUPABASE_URL.trimEnd('/')}/rest/v1/inspection-view-images?id=eq.$inspectionViewImageId"
                
                val accessToken = SessionManager.getCurrentAccessToken()
                if (accessToken.isNullOrEmpty()) {
                    Log.e("InspectionDetailActivity", "No access token available")
                    loadEmptyState()
                    return@launch
                }
                
                val request = okhttp3.Request.Builder()
                    .url(url)
                    .addHeader("Authorization", "Bearer $accessToken")
                    .addHeader("apikey", BuildConfig.SUPABASE_ANON_KEY)
                    .addHeader("Accept", "application/json")
                    .get()
                    .build()
                
                val httpClient = okhttp3.OkHttpClient()
                val (code, responseBody, wasSuccessful) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    httpClient.newCall(request).execute().use { resp ->
                        Triple(resp.code, resp.body?.string(), resp.isSuccessful)
                    }
                }
                
                if (wasSuccessful) {
                    val body = responseBody ?: ""
                    Log.d("InspectionDetailActivity", "Response from database (code=$code): ${body.take(500)}")
                    val trimmed = body.trim()
                    if (trimmed.isEmpty() || trimmed == "[]") {
                        Log.d("InspectionDetailActivity", "No records found for inspectionViewImageId=$inspectionViewImageId")
                    } else if (trimmed.startsWith("[")) {
                        try {
                            val jsonArray = org.json.JSONArray(trimmed)
                            if (jsonArray.length() > 0) {
                                val slotData = jsonArray.getJSONObject(0)
                                val imageUrl = slotData.optString("image_url", "")
                                val status = slotData.optString("status", "")
                                val comments = slotData.optString("comments", "")
                                val inspectionViewId = slotData.optInt("inspection_view_id", 0)
                                
                                Log.d("InspectionDetailActivity", "Loaded from DB - imageUrl: $imageUrl, status: $status, comments: $comments")
                                
                                if (imageUrl.isNotEmpty() && status.isNotEmpty()) {
                                    val inspectionDataObj = InspectionData(
                                        imageUrl = imageUrl,
                                        estadoInspeccion = status,
                                        comentariosInspeccion = comments,
                                        inspectionViewId = inspectionViewId,
                                        timestamp = System.currentTimeMillis(),
                                        slot = slot,
                                        inspectionViewImageId = inspectionViewImageId
                                    )
                                    runOnUiThread {
                                        loadInspectionData(inspectionDataObj)
                                        setupRetakeButton()
                                    }
                                    return@launch
                                }
                            }
                        } catch (pe: Exception) {
                            Log.e("InspectionDetailActivity", "Parse error for DB response: ${pe.message}")
                        }
                    } else {
                        Log.w("InspectionDetailActivity", "Unexpected DB response format: ${trimmed.take(200)}")
                    }
                } else {
                    Log.e("InspectionDetailActivity", "Error fetching from database: $code - ${responseBody ?: "(no body)"}")
                }
                
                // If we didn't load from database, fall back to empty state or processing state
                runOnUiThread {
                    if (hasProcessingInProgress(slot)) {
                        restoreProcessingState(slot)
                    } else {
                        loadEmptyState()
                    }
                    showLoading(false)
                }
                
            } catch (e: Exception) {
                Log.e("InspectionDetailActivity", "Error loading from database: ${e.message}", e)
                runOnUiThread {
                    if (hasProcessingInProgress(slot)) {
                        restoreProcessingState(slot)
                    } else {
                        loadEmptyState()
                    }
                    showLoading(false)
                }
            }
        }
    }
    
    private fun restartPrechecksWithSameImage(slot: String, imageUrl: String, inspectionViewId: Int, inspectionViewImageId: Int) {
        try {
            Log.d("InspectionDetailActivity", "Restarting prechecks with same image for slot: $slot")
            
            // Convert storage path to full URL for displaying the image
            val fullImageUrl = if (imageUrl.startsWith("http")) {
                imageUrl
            } else {
                BuildConfig.SUPABASE_URL.trimEnd('/') + "/storage/v1/object/public/inspection-images/$imageUrl"
            }
            
            Log.d("InspectionDetailActivity", "Using storage path: $imageUrl")
            Log.d("InspectionDetailActivity", "Full URL for display: $fullImageUrl")
            
            // Set title
            supportActionBar?.title = "Reintentando Inspección"
            
            // Load the same image using full URL
            Glide.with(this)
                .load(fullImageUrl)
                .diskCacheStrategy(DiskCacheStrategy.NONE)
                .skipMemoryCache(true)
                .error(R.drawable.ic_camera_placeholder)
                .placeholder(R.drawable.ic_camera_placeholder)
                .into(imageView)
            
            // Show processing status
            estadoTextView.text = "Reintentando..."
            estadoTextView.setTextColor(0xFF1976D2.toInt())
            comentariosTextView.text = "Ejecutando validaciones en background..."
            comentariosTextView.setTextColor(0xFF1976D2.toInt())
            
            // Hide retake button during processing
            retakePhotoButton.visibility = android.view.View.GONE
            
            // Save processing state with full URL
            saveProcessingStateToSharedPrefs(slot, fullImageUrl, inspectionViewId)
            
            // Start prechecks in background with storage path (not full URL)
            // startPrechecksInBackground expects: (slot, storagePath, uploadedPublicUrl, inspectionViewId)
            startPrechecksInBackground(slot, imageUrl, fullImageUrl, inspectionViewId)
            
            Log.d("InspectionDetailActivity", "Started prechecks retry for slot: $slot with storage path: $imageUrl")
            
        } catch (e: Exception) {
            Log.e("InspectionDetailActivity", "Error restarting prechecks: ${e.message}", e)
        }
    }
}
