package com.example.myapplication

import android.app.Activity
import android.content.Context.MODE_PRIVATE
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.target.Target
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.load.DataSource
import android.graphics.drawable.Drawable
import android.widget.Toast
import kotlinx.coroutines.delay
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout

// Simple data class for inspection data
data class InspectionData(
    val imageUrl: String,
    val estadoInspeccion: String,
    val comentariosInspeccion: String,
    val inspectionViewId: Int,
    val timestamp: Long,
    val slot: String,
    val inspectionViewImageId: Int = -1
) : java.io.Serializable

class InspectionActivity : AppCompatActivity(), CoroutineScope by CoroutineScope(Dispatchers.Main) {
    private var inspectionViews = listOf<InspectionView>()
    private var inspectionSlots = listOf<InspectionViewImage>()
    private var inspectionId: Int? = null
    private val requestCodeBySlot = mutableMapOf<String, Int>()
    private val previews = hashMapOf<String, ImageView>()
    private val pendingPreviewLoads = mutableListOf<Pair<String, String>>() // slot to baseUrl
    private val latestPreviewUrlBySlot = hashMapOf<String, String>() // persisted across rotation
    private val inspectionViewImageIdBySlot = hashMapOf<String, Int>() // Store inspection_view_image.id by slot
    private val slotImageUrlBySlot = hashMapOf<String, String>() // Store image_url from inspection-view-images by slot
    private var polizaUrl: String? = null // Store poliza URL from asegurar-ahora API response
    
    // UI elements for precheck progress
    private val slotProgressOverlays = hashMapOf<String, android.view.View>()
    private val slotStatusTexts = hashMapOf<String, TextView>()
    private val slotStatusNormalTexts = hashMapOf<String, TextView>()
    private val slotCameraIcons = hashMapOf<String, android.view.View>()
    
    // Polling for progress updates
    private var progressPollingHandler: android.os.Handler? = null
    private var progressPollingRunnable: Runnable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_inspection)

        // Get inspection_id from intent
        inspectionId = intent.getIntExtra("inspection_id", -1)
        Log.d("InspectionActivity", "Inspection ID received: $inspectionId")

        // Setup toolbar
        val toolbar = findViewById<com.google.android.material.appbar.MaterialToolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        toolbar.setNavigationOnClickListener {
            finish()
        }

        // Restore persisted preview URLs if any
        savedInstanceState?.let { state ->
            val keys = state.getStringArrayList("preview_keys")
            val urls = state.getStringArrayList("preview_urls")
            if (keys != null && urls != null && keys.size == urls.size) {
                latestPreviewUrlBySlot.clear()
                for (i in keys.indices) {
                    latestPreviewUrlBySlot[keys[i]] = urls[i]
                }
                Log.d("InspectionActivity", "Restored ${latestPreviewUrlBySlot.size} preview URLs from state")
            }
        }

        loadInspectionViews()
        
        // Check for any processing in progress when returning from detail view
        checkForProcessingInProgress()
        
        // Check inspection status on startup
        if (inspectionId != null && inspectionId!! > 0) {
            checkInspectionStatus(inspectionId!!)
        }
        
        // Load saved poliza URL if exists
        loadPolizaUrl()

        // Setup button click listener - will be updated based on state
        setupAsegurarAhoraButton()
        
        // Setup swipe refresh
        val swipeRefreshLayout = findViewById<SwipeRefreshLayout>(R.id.swipe_refresh_layout)
        swipeRefreshLayout.setOnRefreshListener {
            if (inspectionId != null && inspectionId!! > 0) {
                refreshInspectionSlots(inspectionId!!)
            } else {
                swipeRefreshLayout.isRefreshing = false
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (latestPreviewUrlBySlot.isNotEmpty()) {
            outState.putStringArrayList("preview_keys", ArrayList(latestPreviewUrlBySlot.keys))
            outState.putStringArrayList("preview_urls", ArrayList(latestPreviewUrlBySlot.values))
            Log.d("InspectionActivity", "Saved ${latestPreviewUrlBySlot.size} preview URLs to state")
        }
    }

    override fun onResume() {
        super.onResume()
        Log.d("InspectionActivity", "=== ONRESUME CALLED ===")
        
        // Hide any loading overlays when returning to this activity
        inspectionViews.forEach { inspectionView ->
            val slot = "inspection_view_${inspectionView.id}"
            val progressOverlay = slotProgressOverlays[slot]
            val cameraIcon = slotCameraIcons[slot]
            
            // Only hide progress if there's no active processing
            try {
                val sharedPref = getSharedPreferences("inspection_data", MODE_PRIVATE)
                val isProcessing = sharedPref.getBoolean("${slot}_processing", false)
                
                if (!isProcessing) {
                    progressOverlay?.visibility = android.view.View.GONE
                    cameraIcon?.visibility = android.view.View.VISIBLE
                }
            } catch (e: Exception) {
                Log.e("InspectionActivity", "Error checking processing status: ${e.message}")
            }
        }
        
        // Start continuous polling (minimal logic: only <slot>_processing)
        startPollingForProgressUpdates()
    }

    override fun onPause() {
        super.onPause()
        Log.d("InspectionActivity", "=== ONPAUSE CALLED ===")
        // Stop continuous polling when leaving this activity
        stopPollingForProgressUpdates()
        
        // Dismiss progress dialog if showing
        asegurarAhoraProgressDialog?.dismiss()
        asegurarAhoraProgressDialog = null
    }
    
    override fun onDestroy() {
        super.onDestroy()
        // Dismiss progress dialog if showing
        asegurarAhoraProgressDialog?.dismiss()
        asegurarAhoraProgressDialog = null
    }

    private fun updateProcessingFlagsForAllSlots() {
        try {
            val sharedPref = getSharedPreferences("inspection_data", android.content.Context.MODE_PRIVATE)
            inspectionViews.forEach { inspectionView ->
                val slot = "inspection_view_${inspectionView.id}"
                val isProcessing = try {
                    sharedPref.getBoolean("${slot}_processing", false)
                } catch (e: ClassCastException) {
                    Log.w("InspectionActivity", "Key '${slot}_processing' is not a boolean, removing...")
                    val editor = sharedPref.edit()
                    editor.remove("${slot}_processing")
                    editor.apply()
                    false
                }
                val statusText = slotStatusTexts[slot]
                val progressOverlay = slotProgressOverlays[slot]
                val cameraIcon = slotCameraIcons[slot]
                if (isProcessing) {
                    statusText?.let { t ->
                        t.text = "Procesando..."
                        t.visibility = android.view.View.VISIBLE
                    }
                    progressOverlay?.visibility = android.view.View.VISIBLE
                    cameraIcon?.visibility = android.view.View.GONE
                } else {
                    // Hide processing UI when not processing
                    progressOverlay?.visibility = android.view.View.GONE
                }
            }
            Log.d("InspectionActivity", "Processing flags synced for all slots")
        } catch (e: Exception) {
            Log.e("InspectionActivity", "Error syncing processing flags: ${e.message}", e)
        }
    }

    private fun loadInspectionViews() {
        launch {
            try {
                if (inspectionId != null && inspectionId!! > 0) {
                    // Load slots from inspection-view-images table
                    val result = InspectionRepository.getInspectionSlots(inspectionId!!)
                    if (result.isSuccess) {
                        inspectionSlots = result.getOrNull() ?: emptyList()
                        Log.d("InspectionActivity", "Loaded ${inspectionSlots.size} inspection slots")
                        
                        // Extract unique inspection_view_ids
                        val inspectionViewIds = inspectionSlots.map { it.inspectionViewId }.distinct()
                        
                        // Load the actual inspection views with descriptions
                        val inspectionViewsResult = InspectionRepository.getInspectionViewsByIds(inspectionViewIds)
                        if (inspectionViewsResult.isSuccess) {
                            val actualInspectionViews = inspectionViewsResult.getOrNull() ?: emptyList()
                            Log.d("InspectionActivity", "Loaded ${actualInspectionViews.size} inspection views")
                            
                            // Create a map for quick lookup
                            val inspectionViewMap = actualInspectionViews.associateBy { it.id }
                            
                            // Map slots to inspection views using actual data
                            inspectionViews = inspectionSlots.map { slot ->
                                val view = inspectionViewMap[slot.inspectionViewId]
                                view ?: InspectionView(
                                    id = slot.inspectionViewId,
                                    description = "Slot ${slot.id}",
                                    camera_position = null,
                                    created_at = slot.createdAt,
                                    updated_at = slot.updatedAt
                                )
                            }
                            
                            // Store mapping of inspection_view_id to inspection_view_image_id for updating URLs
                            // Also create reverse mapping: inspection_view_image_id -> slotId
                            inspectionSlots.forEach { slot ->
                                val slotId = "inspection_view_${slot.inspectionViewId}"
                                inspectionViewImageIdBySlot[slotId] = slot.id
                                Log.d("InspectionActivity", "Stored mapping: $slotId -> inspection_view_image.id = ${slot.id}")
                            }
                            
                            Log.d("InspectionActivity", "Mapped to ${inspectionViews.size} inspection views with descriptions")
                        } else {
                            Log.e("InspectionActivity", "Error loading inspection views: ${inspectionViewsResult.exceptionOrNull()?.message}")
                            // Fallback to creating inspection views without descriptions
                            inspectionViews = inspectionSlots.map { slot ->
                                InspectionView(
                                    id = slot.inspectionViewId,
                                    description = "Slot ${slot.id}",
                                    camera_position = null,
                                    created_at = slot.createdAt,
                                    updated_at = slot.updatedAt
                                )
                            }
                        }
                    } else {
                        Log.e("InspectionActivity", "Error loading inspection slots: ${result.exceptionOrNull()?.message}")
                        createFallbackSlots()
                        return@launch
                    }
                } else {
                    // Fallback: load from inspection_views table
                    inspectionViews = withContext(Dispatchers.IO) {
                        SupabaseClientProvider.getInspectionViews()
                    }
                    Log.d("InspectionActivity", "Loaded ${inspectionViews.size} inspection views (fallback)")
                }
                
                // Crear los slots dinámicamente
                createDynamicSlots()
                
            } catch (e: Exception) {
                Log.e("InspectionActivity", "Error loading inspection views: ${e.message}")
                // Fallback a slots estáticos en caso de error
                createFallbackSlots()
            }
        }
    }

    private fun createDynamicSlots() {
        val container = findViewById<LinearLayout>(R.id.slots_container)
        container.removeAllViews()
        previews.clear()
        
        inspectionViews.forEachIndexed { index, inspectionView ->
            val slotId = "inspection_view_${inspectionView.id}"
            requestCodeBySlot[slotId] = 1000 + index
            
            // Crear el layout del slot dinámicamente
            val slotLayout = layoutInflater.inflate(R.layout.item_inspection_slot, container, false)
            slotLayout.id = resources.getIdentifier(slotId, "id", packageName)
            
            val imageView = slotLayout.findViewById<ImageView>(R.id.slot_image)
            val titleView = slotLayout.findViewById<TextView>(R.id.slot_title)
            val progressOverlay = slotLayout.findViewById<android.view.View>(R.id.slot_progress_overlay)
            val statusText = slotLayout.findViewById<TextView>(R.id.slot_status)
            val statusNormalText = slotLayout.findViewById<TextView>(R.id.slot_status_normal)
            val cameraIcon = slotLayout.findViewById<android.view.View>(R.id.slot_camera_icon)

            titleView.text = inspectionView.description
            previews[slotId] = imageView
            slotProgressOverlays[slotId] = progressOverlay
            slotStatusTexts[slotId] = statusText
            slotStatusNormalTexts[slotId] = statusNormalText
            slotCameraIcons[slotId] = cameraIcon
            
            slotLayout.setOnClickListener viewClickListener@{
                if (isSlotProcessing(slotId)) {
                    Toast.makeText(
                        this,
                        "Validaciones en curso. Por favor, espere a que finalicen.",
                        Toast.LENGTH_SHORT
                    ).show()
                    return@viewClickListener
                }
                
                // Always go to detail view - with or without inspection data
                val inspectionData = getInspectionDataForSlot(slotId)
                val inspectionViewImageId = inspectionViewImageIdBySlot[slotId]
                val intent = Intent(this, InspectionDetailActivity::class.java)
                
                if (inspectionData != null) {
                    // Has inspection data - show details
                    intent.putExtra("inspectionData", inspectionData)
                    Log.d("InspectionActivity", "Navigating to detail view with data for slot: $slotId")
                } else {
                    // No inspection data - show empty state
                    intent.putExtra("slot", slotId)
                    intent.putExtra("inspectionViewId", inspectionView.id)
                    intent.putExtra("inspectionViewDescription", inspectionView.description)
                    intent.putExtra("cameraPosition", inspectionView.camera_position)
                    Log.d("InspectionActivity", "Navigating to detail view with empty state for slot: $slotId")
                }
                
                // Always pass the inspection_view_image.id if available
                if (inspectionViewImageId != null) {
                    intent.putExtra("inspectionViewImageId", inspectionViewImageId)
                    Log.d("InspectionActivity", "Passing inspection_view_image.id: $inspectionViewImageId for slot: $slotId")
                }
                
                startActivityForResult(intent, 2000 + requestCodeBySlot.getValue(slotId))
            }
            
            container.addView(slotLayout)
        }

        // Apply any persisted previews
        if (latestPreviewUrlBySlot.isNotEmpty()) {
            Log.d("InspectionActivity", "Re-applying ${latestPreviewUrlBySlot.size} persisted previews after dynamic slots created")
            latestPreviewUrlBySlot.forEach { (slot, baseUrl) ->
                previews[slot]?.let { iv ->
                    loadImageWithRetry(iv, baseUrl)
                }
            }
        }

        // Apply any pending preview loads now that previews map is ready
        if (pendingPreviewLoads.isNotEmpty()) {
            Log.d("InspectionActivity", "Applying ${pendingPreviewLoads.size} pending preview loads after dynamic slots created")
            val iterator = pendingPreviewLoads.iterator()
            while (iterator.hasNext()) {
                val (slot, baseUrl) = iterator.next()
                previews[slot]?.let { iv ->
                    loadImageWithRetry(iv, baseUrl)
                    iterator.remove()
                }
            }
        }
        
        // Load images from database after slots are created
        loadExistingInspectionData()
        // Also check action visibility in case data already present
        updateAsegurarAhoraButtonVisibility()
    }

    private fun createFallbackSlots() {
        val fallbackSlots = listOf(
            "lateral_izquierdo",
            "lateral_derecho", 
            "diagonal_frontal_derecho",
            "diagonal_frontal_izquierdo",
            "diagonal_trasero_derecho",
            "diagonal_trasero_izquierdo"
        )
        
        val container = findViewById<LinearLayout>(R.id.slots_container)
        container.removeAllViews()
        previews.clear()
        
        fallbackSlots.forEachIndexed { index, slot ->
            requestCodeBySlot[slot] = 1000 + index
            
            val slotLayout = layoutInflater.inflate(R.layout.item_inspection_slot, container, false)
            slotLayout.id = resources.getIdentifier("slot_${slot}", "id", packageName)
            
            val imageView = slotLayout.findViewById<ImageView>(R.id.slot_image)
            val titleView = slotLayout.findViewById<TextView>(R.id.slot_title)
            val progressOverlay = slotLayout.findViewById<android.view.View>(R.id.slot_progress_overlay)
            val statusText = slotLayout.findViewById<TextView>(R.id.slot_status)
            val statusNormalText = slotLayout.findViewById<TextView>(R.id.slot_status_normal)
            val cameraIcon = slotLayout.findViewById<android.view.View>(R.id.slot_camera_icon)

            titleView.text = slot.replace('_', ' ').replaceFirstChar { it.titlecase() }
            previews[slot] = imageView
            slotProgressOverlays[slot] = progressOverlay
            slotStatusTexts[slot] = statusText
            slotStatusNormalTexts[slot] = statusNormalText
            slotCameraIcons[slot] = cameraIcon
            
            slotLayout.setOnClickListener viewClickListener@{
                if (isSlotProcessing(slot)) {
                    Toast.makeText(
                        this,
                        "Validaciones en curso. Por favor, espere a que finalicen.",
                        Toast.LENGTH_SHORT
                    ).show()
                    return@viewClickListener
                }

                // Always go to detail view - with or without inspection data
                val inspectionData = getInspectionDataForSlot(slot)
                val intent = Intent(this, InspectionDetailActivity::class.java)
                
                if (inspectionData != null) {
                    // Has inspection data - show details
                    intent.putExtra("inspectionData", inspectionData)
                    Log.d("InspectionActivity", "Navigating to detail view with data (fallback) for slot: $slot")
                } else {
                    // No inspection data - show empty state
                    intent.putExtra("slot", slot)
                    intent.putExtra("inspectionViewId", -1) // Fallback doesn't have inspectionViewId
                    intent.putExtra("inspectionViewDescription", slot.replace('_', ' ').replaceFirstChar { it.titlecase() })
                    intent.putExtra("cameraPosition", null as String?)
                    Log.d("InspectionActivity", "Navigating to detail view with empty state (fallback) for slot: $slot")
                }
                
                startActivityForResult(intent, 2000 + requestCodeBySlot.getValue(slot))
            }
            
            container.addView(slotLayout)
        }

        // Apply any persisted previews
        if (latestPreviewUrlBySlot.isNotEmpty()) {
            Log.d("InspectionActivity", "Re-applying ${latestPreviewUrlBySlot.size} persisted previews after fallback slots created")
            latestPreviewUrlBySlot.forEach { (slot, baseUrl) ->
                previews[slot]?.let { iv ->
                    loadImageWithRetry(iv, baseUrl)
                }
            }
        }

        // Apply any pending preview loads now that previews map is ready
        if (pendingPreviewLoads.isNotEmpty()) {
            Log.d("InspectionActivity", "Applying ${pendingPreviewLoads.size} pending preview loads after fallback slots created")
            val iterator = pendingPreviewLoads.iterator()
            while (iterator.hasNext()) {
                val (slot, baseUrl) = iterator.next()
                previews[slot]?.let { iv ->
                    loadImageWithRetry(iv, baseUrl)
                    iterator.remove()
                }
            }
        }
        // Update primary action visibility after creating fallback slots
        updateAsegurarAhoraButtonVisibility()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        Log.d("InspectionActivity", "onActivityResult: requestCode=$requestCode resultCode=$resultCode dataExtras=${data?.extras}")
        
        try {
            Log.d("InspectionActivity", "onActivityResult: requestCode=$requestCode, resultCode=$resultCode, data=${data != null}")
            Log.d("InspectionActivity", "requestCodeBySlot map: $requestCodeBySlot")
            
            // Check if this is a clear slot data action or update slot status
            if (resultCode == Activity.RESULT_OK && data != null) {
                val action = data.getStringExtra("action")
                if (action == "clear_slot_data") {
                    val slot = data.getStringExtra("slot")
                    if (slot != null) {
                        Log.d("InspectionActivity", "Clearing slot data for: $slot")
                        clearSlotData(slot)
                        // Reload from API to avoid desync
                        loadInspectionViews()
                        return
                    }
                } else if (action == "update_slot_status") {
                    val slot = data.getStringExtra("slot")
                    val estadoInspeccion = data.getStringExtra("estadoInspeccion")
                    if (slot != null && estadoInspeccion != null) {
                        Log.d("InspectionActivity", "Updating slot status for: $slot -> $estadoInspeccion")
                        updateSlotStatusWithInspection(slot, estadoInspeccion)
                        // Reload from API to avoid desync
                        loadInspectionViews()
                        return
                    }
                } else if (action == "photo_uploaded") {
                    val slot = data.getStringExtra("slot")
                    if (slot != null) {
                        Log.d("InspectionActivity", "Photo uploaded for slot: $slot, starting prechecks")
                        // Prechecks were started in InspectionDetailActivity, they will run in background
                        // and update status/comments when complete
                        // Reload from API to reflect latest records
                        loadInspectionViews()
                        return
                    }
                }

                // Final safeguard: refresh from API after returning from capture
                loadInspectionViews()
            }
            
            // All camera captures now go to detail view
            Log.d("InspectionActivity", "Received camera result, requestCode=$requestCode")
            if (resultCode == Activity.RESULT_OK && data != null) {
                val baseUrl = data.getStringExtra("uploadedUrl") ?: run {
                    Log.w("InspectionActivity", "Missing uploadedUrl in result")
                    return
                }
                val slot = data.getStringExtra("slot") ?: run {
                    Log.w("InspectionActivity", "Missing slot in result")
                    return
                }
                val storagePath = data.getStringExtra("storagePath") ?: ""
                val inspectionViewId = data.getIntExtra("inspectionViewId", -1)
                
                Log.d("InspectionActivity", "Received result - slot='$slot', baseUrl='$baseUrl', storagePath='$storagePath', inspectionViewId=$inspectionViewId")
                
                // Validate URL format
                if (baseUrl.isBlank() || !baseUrl.startsWith("http")) {
                    Log.w("InspectionActivity", "Invalid URL format: $baseUrl")
                    return
                }
                
                // persist latest preview URL for this slot
                latestPreviewUrlBySlot[slot] = baseUrl
                
                // Store the image URL for retry functionality
                slotImageUrlBySlot[slot] = baseUrl

                val target = previews[slot]
                if (target == null) {
                    Log.w("InspectionActivity", "Preview not ready yet for slot='$slot'. Queueing pending load. Currently available keys=${previews.keys}")
                    pendingPreviewLoads.add(slot to baseUrl)
                } else {
                    Log.d("InspectionActivity", "Loading preview for slot='$slot'")
                    // Load image immediately
                    loadImageWithRetry(target, baseUrl)
                }
                
                Log.d("InspectionActivity", "Processing photo capture for slot='$slot'")
                // Re-evaluate completion state after new photo
                updateAsegurarAhoraButtonVisibility()
            } else if (resultCode != Activity.RESULT_CANCELED) {
                Log.w("InspectionActivity", "Unexpected result code: $resultCode")
            }
        } catch (e: Exception) {
            Log.e("InspectionActivity", "Error in onActivityResult: ${e.message}")
        }
    }

    private fun buildCacheBustedUrl(baseUrl: String): String {
        val ts = System.currentTimeMillis()
        return if ('?' in baseUrl) "$baseUrl&_ts=$ts" else "$baseUrl?_ts=$ts"
    }

    private fun loadImageWithRetry(targetView: ImageView, baseUrl: String, attempt: Int = 1, maxAttempts: Int = 4) {
        try {
            val url = buildCacheBustedUrl(baseUrl)
            Log.d("InspectionActivity", "Loading image (attempt $attempt/$maxAttempts): $url into=$targetView")
            Glide.with(this)
                .load(url)
                .diskCacheStrategy(DiskCacheStrategy.NONE)
                .skipMemoryCache(true)
                .dontAnimate()
                .listener(object : RequestListener<Drawable> {
                    override fun onLoadFailed(
                        e: GlideException?,
                        model: Any?,
                        target: Target<Drawable>,
                        isFirstResource: Boolean
                    ): Boolean {
                        Log.w("InspectionActivity", "Glide onLoadFailed attempt=$attempt err=${e?.localizedMessage} model=$model target=$target first=$isFirstResource")
                        if (attempt < maxAttempts) {
                            launch {
                                try {
                                    delay(350L * attempt)
                                    loadImageWithRetry(targetView, baseUrl, attempt + 1, maxAttempts)
                                } catch (e: Exception) {
                                    Log.e("InspectionActivity", "Error in retry: ${e.message}")
                                }
                            }
                        }
                        return false
                    }

                    override fun onResourceReady(
                        resource: Drawable,
                        model: Any,
                        target: Target<Drawable>,
                        dataSource: DataSource,
                        isFirstResource: Boolean
                    ): Boolean {
                        Log.d("InspectionActivity", "Glide onResourceReady attempt=$attempt source=$dataSource first=$isFirstResource target=$target")
                        return false
                    }
                })
                .into(targetView)
        } catch (e: Exception) {
            Log.e("InspectionActivity", "Error in loadImageWithRetry: ${e.message}")
        }
    }
    
    private fun getInspectionDataForSlot(slot: String): InspectionData? {
        try {
            val sharedPref = getSharedPreferences("inspection_data", android.content.Context.MODE_PRIVATE)
            
            // Check if there's inspection data for this slot
            val imageUrl = sharedPref.getString("${slot}_imageUrl", "")
            val estadoInspeccion = sharedPref.getString("${slot}_estadoInspeccion", "")
            val comentariosInspeccion = sharedPref.getString("${slot}_comentariosInspeccion", "")
            val inspectionViewId = sharedPref.getInt("${slot}_inspectionViewId", 0)
            
            // If no data found, return null
            if (imageUrl.isNullOrEmpty() || estadoInspeccion.isNullOrEmpty()) {
                return null
            }
            
            return InspectionData(
                imageUrl = imageUrl ?: "",
                estadoInspeccion = estadoInspeccion ?: "",
                comentariosInspeccion = comentariosInspeccion ?: "",
                inspectionViewId = inspectionViewId,
                timestamp = System.currentTimeMillis(), // Not used but required by data class
                slot = slot
            )
        } catch (e: Exception) {
            Log.e("InspectionActivity", "Error getting inspection data: ${e.message}")
            return null
        }
    }

    private fun updateSlotStatusWithInspection(slot: String, estadoInspeccion: String) {
        Log.d("InspectionActivity", "=== UPDATING SLOT STATUS WITH INSPECTION ===")
        Log.d("InspectionActivity", "Slot: '$slot', Estado: '$estadoInspeccion'")
        
        val statusText = slotStatusNormalTexts[slot]
        Log.d("InspectionActivity", "StatusText for '$slot': ${statusText != null}")
        
        statusText?.let { textView ->
            val lower = estadoInspeccion.lowercase()
            val (displayStatus, statusColor, statusEmoji) = when {
                lower == "aprobada" -> Triple("Aprobada", 0xFF4CAF50.toInt(), "✅")
                lower == "rechazada" -> Triple("Con observaciones", 0xFF1976D2.toInt(), "ℹ️")
                lower.startsWith("error") -> Triple("Error", 0xFFF44336.toInt(), "❌")
                else -> Triple("Con observaciones", 0xFF1976D2.toInt(), "ℹ️")
            }

            val finalText = "$statusEmoji $displayStatus"
            Log.d("InspectionActivity", "Setting status text to: '$finalText' with color: $statusColor")

            textView.text = finalText
            textView.setTextColor(statusColor)

            // Hide progress overlay and show camera icon
            val progressOverlay = slotProgressOverlays[slot]
            val cameraIcon = slotCameraIcons[slot]
            
            Log.d("InspectionActivity", "Progress overlay for '$slot': ${progressOverlay != null}")
            Log.d("InspectionActivity", "Camera icon for '$slot': ${cameraIcon != null}")
            
            progressOverlay?.visibility = android.view.View.GONE
            cameraIcon?.visibility = android.view.View.VISIBLE

            // Update card background color based on status
            //updateSlotCardBackground(slot, estadoInspeccion)

            Log.d("InspectionActivity", "Updated slot status for '$slot': $estadoInspeccion")
        } ?: Log.w("InspectionActivity", "StatusText not found for slot '$slot'")
        
        Log.d("InspectionActivity", "=== FINISHED UPDATING SLOT STATUS ===")
    }
    
    private fun updateSlotCardBackground(slot: String, estadoInspeccion: String) {
        try {
            // Find the slot layout by ID
            val slotLayoutId = resources.getIdentifier(slot, "id", packageName)
            val slotLayout = findViewById<android.view.View>(slotLayoutId)
            
            if (slotLayout != null && slotLayout is com.google.android.material.card.MaterialCardView) {
                val lower = estadoInspeccion.lowercase()
                val backgroundColor = when {
                    lower == "aprobada" -> 0xFFE8F5E8.toInt() // Light green
                    lower == "rechazada" -> 0xFFE3F2FD.toInt() // Light blue
                    lower.startsWith("error") -> 0xFFFFEBEE.toInt() // Light red
                    else -> 0xFFFFF3E0.toInt() // Light orange
                }
                
                slotLayout.setCardBackgroundColor(backgroundColor)
                
                // Add a subtle border
                val borderColor = when {
                    lower == "aprobada" -> 0xFF4CAF50.toInt() // Green
                    lower == "rechazada" -> 0xFF1976D2.toInt() // Blue
                    lower.startsWith("error") -> 0xFFF44336.toInt() // Red
                    else -> 0xFFFF9800.toInt() // Orange
                }
                
                slotLayout.strokeColor = borderColor
                slotLayout.strokeWidth = 2
                
                Log.d("InspectionActivity", "Updated card background for slot '$slot' with color: $backgroundColor")
            }
        } catch (e: Exception) {
            Log.e("InspectionActivity", "Error updating card background for slot '$slot': ${e.message}")
        }
    }

    private fun loadExistingInspectionData() {
        try {
            // Load from database for each slot
            inspectionSlots.forEach { slot ->
                val slotId = "inspection_view_${slot.inspectionViewId}"
                
                // Get image_url from inspection-view-images table
                val imageUrl = slot.imageUrl
                
                // Store the image URL for this slot
                if (!imageUrl.isNullOrEmpty()) {
                    slotImageUrlBySlot[slotId] = imageUrl
                }
                
                // Get status from database or SharedPreferences as fallback
                val sharedPref = getSharedPreferences("inspection_data", android.content.Context.MODE_PRIVATE)
                val estadoInspeccion = slot.status ?: sharedPref.getString("${slotId}_estadoInspeccion", "")
                
                Log.d("InspectionActivity", "Loading slot: $slotId, imageUrl from DB: $imageUrl, estado: $estadoInspeccion")
                
                // Check if we have the preview ImageView available
                val imageView = previews[slotId]
                if (imageView == null) {
                    Log.w("InspectionActivity", "Preview ImageView not found for slot: $slotId, skipping")
                    return@forEach
                }
                
                if (!imageUrl.isNullOrEmpty()) {
                    // Only load if URL is different from current
                    if (latestPreviewUrlBySlot[slotId] != imageUrl) {
                        latestPreviewUrlBySlot[slotId] = imageUrl
                        loadImageWithRetry(imageView, imageUrl)
                        Log.d("InspectionActivity", "Loaded image from database for slot: $slotId")
                    } else {
                        Log.d("InspectionActivity", "Image already loaded for slot: $slotId")
                    }
                } else {
                    Log.d("InspectionActivity", "No image URL found for slot: $slotId")
                }
                
                if (!estadoInspeccion.isNullOrEmpty()) {
                    // Update UI status for this slot
                    updateSlotStatusWithInspection(slotId, estadoInspeccion)
                    Log.d("InspectionActivity", "Loaded existing status for slot: $slotId, estado: $estadoInspeccion")
                }
            }
            // Update primary action visibility after loading existing data
            updateAsegurarAhoraButtonVisibility()
        } catch (e: Exception) {
            Log.e("InspectionActivity", "Error loading existing inspection data: ${e.message}")
        }
    }

    // Debug method to test overlay visibility
    private fun debugShowOverlay(slot: String) {
        slotProgressOverlays[slot]?.let { overlay ->
            overlay.visibility = android.view.View.VISIBLE
            overlay.background = android.graphics.drawable.ColorDrawable(android.graphics.Color.RED)
            Log.d("InspectionActivity", "DEBUG: Red overlay shown for slot: $slot")
        }
        slotStatusTexts[slot]?.text = "DEBUG: Testing overlay"
        slotStatusTexts[slot]?.setTextColor(android.graphics.Color.WHITE)
    }
    
    // Clear all data for a specific slot (called from InspectionDetailActivity)
    fun clearSlotData(slot: String) {
        try {
            Log.d("InspectionActivity", "Clearing slot data for: $slot")

            // Clear preview URL
            latestPreviewUrlBySlot.remove(slot)

            // Clear preview image
            previews[slot]?.setImageDrawable(null)

            // Clear progress overlays
            slotProgressOverlays[slot]?.visibility = android.view.View.GONE
            slotCameraIcons[slot]?.visibility = android.view.View.VISIBLE

            // Clear status texts
            slotStatusTexts[slot]?.text = ""
            slotStatusNormalTexts[slot]?.text = ""

            // Clear pending preview loads
            pendingPreviewLoads.removeAll { it.first == slot }

            Log.d("InspectionActivity", "Slot data cleared for: $slot")
        } catch (e: Exception) {
            Log.e("InspectionActivity", "Error clearing slot data for '$slot': ${e.message}")
        }
    }

    private fun checkForProcessingInProgress() {
        try {
            Log.d("InspectionActivity", "=== CHECKING FOR PROCESSING IN PROGRESS ===")
            
            val sharedPref = getSharedPreferences("inspection_data", android.content.Context.MODE_PRIVATE)
            val allKeys = sharedPref.all.keys
            
            Log.d("InspectionActivity", "All SharedPreferences keys in checkForProcessingInProgress: $allKeys")
            
            // Clean up old format data first
            cleanOldFormatProcessingData(sharedPref, allKeys)
            
            // Look for processing state keys (exactly "_processing", not containing other suffixes)
            val processingSlots = allKeys.filter { 
                it.endsWith("_processing") && !it.contains("_processing_")
            }
            
            Log.d("InspectionActivity", "Found ${processingSlots.size} slots with processing in progress: $processingSlots")
            
            processingSlots.forEach { processingKey ->
                val slot = processingKey.removeSuffix("_processing")
                
                // Safely get boolean value, handle potential type mismatch
                val isProcessing = try {
                    sharedPref.getBoolean(processingKey, false)
                } catch (e: ClassCastException) {
                    Log.w("InspectionActivity", "Key '$processingKey' is not a boolean, cleaning up...")
                    // Clean up this corrupted key
                    val editor = sharedPref.edit()
                    editor.remove(processingKey)
                    editor.apply()
                    Log.d("InspectionActivity", "Cleaned up corrupted key: $processingKey")
                    false
                }
                
                Log.d("InspectionActivity", "Processing key '$processingKey' -> slot '$slot', isProcessing: $isProcessing")
                
                if (isProcessing) {
                    Log.d("InspectionActivity", "Slot '$slot' has processing in progress, syncing state...")
                    syncSlotStateFromSharedPrefs(slot)
                }
            }
            
            Log.d("InspectionActivity", "=== FINISHED CHECKING FOR PROCESSING IN PROGRESS ===")
            
        } catch (e: Exception) {
            Log.e("InspectionActivity", "Error checking for processing in progress: ${e.message}", e)
        }
    }

    private fun cleanOldFormatProcessingData(sharedPref: android.content.SharedPreferences, allKeys: Set<String>) {
        try {
            Log.d("InspectionActivity", "=== CLEANING OLD FORMAT PROCESSING DATA ===")
            
            val editor = sharedPref.edit()
            var cleanedCount = 0
            
            // Find keys that end with "_processing" but are not boolean
            val processingKeys = allKeys.filter { 
                it.endsWith("_processing") && !it.contains("_processing_")
            }
            
            processingKeys.forEach { key ->
                try {
                    // Try to read as boolean, if it fails, it's old format
                    sharedPref.getBoolean(key, false)
                    Log.d("InspectionActivity", "Key '$key' is already in correct boolean format")
                } catch (e: ClassCastException) {
                    Log.w("InspectionActivity", "Found old format key '$key', cleaning up...")
                    editor.remove(key)
                    cleanedCount++
                }
            }
            
            if (cleanedCount > 0) {
                editor.apply()
                Log.d("InspectionActivity", "Cleaned up $cleanedCount old format keys")
            } else {
                Log.d("InspectionActivity", "No old format keys found")
            }
            
            Log.d("InspectionActivity", "=== FINISHED CLEANING OLD FORMAT DATA ===")
            
        } catch (e: Exception) {
            Log.e("InspectionActivity", "Error cleaning old format data: ${e.message}", e)
        }
    }

    private fun syncSlotStateFromSharedPrefs(slot: String) {
        try {
            Log.d("InspectionActivity", "=== SYNCING SLOT STATE FROM SHAREDPREFS FOR: $slot ===")
            
            val sharedPref = getSharedPreferences("inspection_data", android.content.Context.MODE_PRIVATE)
            
            // Check if there's a progress message
            val progressMessage = sharedPref.getString("${slot}_progress", "")
            Log.d("InspectionActivity", "Progress message for '$slot': '$progressMessage'")
            
            if (!progressMessage.isNullOrEmpty()) {
                Log.d("InspectionActivity", "Found progress message for '$slot': $progressMessage")
                
                // Check UI elements
                val statusText = slotStatusTexts[slot]
                val progressOverlay = slotProgressOverlays[slot]
                val cameraIcon = slotCameraIcons[slot]
                
                Log.d("InspectionActivity", "UI elements for '$slot': statusText=${statusText != null}, progressOverlay=${progressOverlay != null}, cameraIcon=${cameraIcon != null}")
                
                // Update progress overlay
                statusText?.let { textView ->
                    Log.d("InspectionActivity", "Updating status text for '$slot' to: $progressMessage")
                    textView.text = progressMessage
                    textView.visibility = android.view.View.VISIBLE
                } ?: Log.w("InspectionActivity", "StatusText not found for slot '$slot'")
                
                // Show progress overlay
                progressOverlay?.let { overlay ->
                    Log.d("InspectionActivity", "Showing progress overlay for '$slot'")
                    overlay.visibility = android.view.View.VISIBLE
                } ?: Log.w("InspectionActivity", "ProgressOverlay not found for slot '$slot'")
                
                cameraIcon?.let { icon ->
                    Log.d("InspectionActivity", "Hiding camera icon for '$slot'")
                    icon.visibility = android.view.View.GONE
                } ?: Log.w("InspectionActivity", "CameraIcon not found for slot '$slot'")
            } else {
                Log.d("InspectionActivity", "No progress message found for '$slot'")
            }
            
            // Check if there's final inspection data
            val estadoInspeccion = sharedPref.getString("${slot}_estadoInspeccion", "")
            val imageUrl = sharedPref.getString("${slot}_imageUrl", "")
            
            Log.d("InspectionActivity", "Final data for '$slot': estadoInspeccion='$estadoInspeccion', imageUrl='$imageUrl'")
            
            if (!estadoInspeccion.isNullOrEmpty()) {
                Log.d("InspectionActivity", "Found final inspection data for '$slot': $estadoInspeccion")
                
                // Update slot status
                updateSlotStatusWithInspection(slot, estadoInspeccion)
                
                // Load image if available
                if (!imageUrl.isNullOrEmpty()) {
                    Log.d("InspectionActivity", "Loading image for '$slot': $imageUrl")
                    latestPreviewUrlBySlot[slot] = imageUrl
                    previews[slot]?.let { imageView ->
                        loadImageWithRetry(imageView, imageUrl)
                    } ?: Log.w("InspectionActivity", "Preview ImageView not found for slot '$slot'")
                }
            }
            
            Log.d("InspectionActivity", "=== SLOT STATE SYNCED FOR: $slot ===")
            
        } catch (e: Exception) {
            Log.e("InspectionActivity", "Error syncing slot state for '$slot': ${e.message}", e)
        }
    }

    private fun startPollingForProgressUpdates() {
        try {
            Log.d("InspectionActivity", "=== STARTING PROGRESS POLLING ===")
            
            // Stop any existing polling first
            stopPollingForProgressUpdates()
            
            progressPollingHandler = android.os.Handler(android.os.Looper.getMainLooper())
            progressPollingRunnable = object : Runnable {
                override fun run() {
                    pollForProgressUpdates()
                    progressPollingHandler?.postDelayed(this, 1000) // Poll every second
                }
            }
            
            progressPollingRunnable?.let { runnable ->
                progressPollingHandler?.post(runnable)
                Log.d("InspectionActivity", "Progress polling started successfully")
            } ?: Log.e("InspectionActivity", "Failed to create polling runnable")
            
        } catch (e: Exception) {
            Log.e("InspectionActivity", "Error starting progress polling: ${e.message}", e)
        }
    }

    private fun stopPollingForProgressUpdates() {
        try {
            Log.d("InspectionActivity", "=== STOPPING PROGRESS POLLING ===")
            
            progressPollingRunnable?.let { runnable ->
                progressPollingHandler?.removeCallbacks(runnable)
                Log.d("InspectionActivity", "Removed polling callbacks")
            } ?: Log.d("InspectionActivity", "No polling runnable to remove")
            
            progressPollingHandler = null
            progressPollingRunnable = null
            
            Log.d("InspectionActivity", "Progress polling stopped")
            
        } catch (e: Exception) {
            Log.e("InspectionActivity", "Error stopping progress polling: ${e.message}", e)
        }
    }

    private fun pollForProgressUpdates() {
        try {
            val sharedPref = getSharedPreferences("inspection_data", android.content.Context.MODE_PRIVATE)
            val allKeys = sharedPref.all.keys
            
            Log.d("InspectionActivityPolling", "=== POLLING CYCLE START ===")
            Log.d("InspectionActivityPolling", "All SharedPreferences keys: $allKeys")
            
            // Look for processing state keys (exactly "_processing", not containing other suffixes)
            val processingSlots = allKeys.filter { 
                it.endsWith("_processing") && !it.contains("_processing_")
            }
            Log.d("InspectionActivityPolling", "Found ${processingSlots.size} processing slots: $processingSlots")
            val activeProcessingSlots = mutableSetOf<String>()
            
            processingSlots.forEach { processingKey ->
                val slot = processingKey.removeSuffix("_processing")
                
                // Safely get boolean value, handle potential type mismatch
                val isProcessing = try {
                    sharedPref.getBoolean(processingKey, false)
                } catch (e: ClassCastException) {
                    Log.w("InspectionActivityPolling", "Key '$processingKey' is not a boolean, cleaning up...")
                    // Clean up this corrupted key immediately
                    val editor = sharedPref.edit()
                    editor.remove(processingKey)
                    editor.apply()
                    Log.d("InspectionActivityPolling", "Cleaned up corrupted key in polling: $processingKey")
                    false
                }
                
                Log.d("InspectionActivityPolling", "Processing slot '$slot': isProcessing=$isProcessing")
                
                if (isProcessing) {
                    activeProcessingSlots.add(slot)
                    // Check for progress updates
                    val progressMessage = sharedPref.getString("${slot}_progress", "")
                    Log.d("InspectionActivityPolling", "Progress message for '$slot': '$progressMessage'")
                    
                    if (!progressMessage.isNullOrEmpty()) {
                        Log.d("InspectionActivityPolling", "Polling: Found progress for '$slot': $progressMessage")
                        
                        // Check if UI elements exist
                        val statusText = slotStatusTexts[slot]
                        val progressOverlay = slotProgressOverlays[slot]
                        val cameraIcon = slotCameraIcons[slot]
                        
                        Log.d("InspectionActivityPolling", "UI elements for '$slot': statusText=${statusText != null}, progressOverlay=${progressOverlay != null}, cameraIcon=${cameraIcon != null}")
                        
                        // Update progress overlay
                        statusText?.let { textView ->
                            Log.d("InspectionActivityPolling", "Updating status text for '$slot' to: $progressMessage")
                            textView.text = progressMessage
                            textView.visibility = android.view.View.VISIBLE
                        } ?: Log.w("InspectionActivityPolling", "StatusText not found for slot '$slot'")
                        
                        // Show progress overlay
                        progressOverlay?.let { overlay ->
                            Log.d("InspectionActivityPolling", "Showing progress overlay for '$slot'")
                            overlay.visibility = android.view.View.VISIBLE
                        } ?: Log.w("InspectionActivityPolling", "ProgressOverlay not found for slot '$slot'")
                        
                        cameraIcon?.let { icon ->
                            Log.d("InspectionActivityPolling", "Hiding camera icon for '$slot'")
                            icon.visibility = android.view.View.GONE
                        } ?: Log.w("InspectionActivityPolling", "CameraIcon not found for slot '$slot'")
                    } else {
                        Log.d("InspectionActivityPolling", "No progress message found for '$slot'")
                    }
                    
                   
                } else {
                    Log.d("InspectionActivityPolling", "Slot '$slot' is not processing")
                }
            }
            
            // Check for final inspection data for all slots (outside processingSlots loop)
            val statusSlots = allKeys.filter { 
                it.endsWith("_estadoInspeccion")
            }
            Log.d("InspectionActivityPolling", "Found ${statusSlots.size} slots with final inspection data: $statusSlots")

            statusSlots.forEach { statusKey ->
                val slot = statusKey.removeSuffix("_estadoInspeccion")

                // Check for final inspection data
                val estadoInspeccion = sharedPref.getString("${slot}_estadoInspeccion", "")
                val imageUrl = sharedPref.getString("${slot}_imageUrl", "")

                Log.d("InspectionActivityPolling", "Final data for '$slot': estadoInspeccion='$estadoInspeccion', imageUrl='$imageUrl'")

                if (!estadoInspeccion.isNullOrEmpty()) {
                    Log.d("InspectionActivityPolling", "Polling: Found final inspection data for '$slot': $estadoInspeccion")

                    // Update slot status
                    updateSlotStatusWithInspection(slot, estadoInspeccion)

                    // Load image if available
                    // if (!imageUrl.isNullOrEmpty()) {
                    //     Log.d("InspectionActivityPolling", "Loading image for '$slot': $imageUrl")
                    //     latestPreviewUrlBySlot[slot] = imageUrl
                    //     previews[slot]?.let { imageView ->
                    //         loadImageWithRetry(imageView, imageUrl)
                    //     } ?: Log.w("InspectionActivityPolling", "Preview ImageView not found for slot '$slot'")
                    // }

                    // Remove processing flag if it exists
                    if (sharedPref.contains("${slot}_processing")) {
                        val editor = sharedPref.edit()
                        editor.remove("${slot}_processing")
                        editor.apply()
                        Log.d("InspectionActivityPolling", "Removed processing flag for completed slot '$slot'")
                    }
                }
            }

             
            // Clear progress UI for any slot NOT actively processing
            inspectionViews.forEach { inspectionView ->
                val slot = "inspection_view_${inspectionView.id}"
                if (!activeProcessingSlots.contains(slot)) {
                    val statusText = slotStatusTexts[slot]
                    val progressOverlay = slotProgressOverlays[slot]
                    val cameraIcon = slotCameraIcons[slot]
                    statusText?.visibility = android.view.View.GONE
                    progressOverlay?.visibility = android.view.View.GONE
                    cameraIcon?.visibility = android.view.View.VISIBLE
                    Log.d("InspectionActivityPolling", "Cleared progress UI for non-processing slot: $slot")
                }
            }
            
            Log.d("InspectionActivityPolling", "=== POLLING CYCLE END ===")
            
            // Check for server overload errors
            checkForServerOverloadErrors()
            
        } catch (e: Exception) {
            Log.e("InspectionActivity", "Error polling for progress updates: ${e.message}", e)
        }
    }
    
    private fun isSlotProcessing(slot: String): Boolean {
        return try {
            val sharedPref = getSharedPreferences("inspection_data", MODE_PRIVATE)
            sharedPref.getBoolean("${slot}_processing", false)
        } catch (e: ClassCastException) {
            Log.w("InspectionActivity", "Processing flag for '$slot' is not a boolean, cleaning up.")
            val sharedPref = getSharedPreferences("inspection_data", MODE_PRIVATE)
            sharedPref.edit().remove("${slot}_processing").apply()
            false
        } catch (e: Exception) {
            Log.e("InspectionActivity", "Error checking processing flag for slot '$slot': ${e.message}")
            false
        }
    }
    
    private fun checkForServerOverloadErrors() {
        try {
            val sharedPref = getSharedPreferences("inspection_data", android.content.Context.MODE_PRIVATE)
            inspectionViews.forEach { inspectionView ->
                val slot = "inspection_view_${inspectionView.id}"
                
                // Check if there's a server overload error for this slot
                val status = sharedPref.getString("${slot}_status", "")
                val comments = sharedPref.getString("${slot}_comentariosInspeccion", "")
                
                if (status == "ERROR" || (comments?.contains("Sobrecarga") == true)) {
                    showRetryButtonForSlot(slot)
                }
            }
        } catch (e: Exception) {
            Log.e("InspectionActivity", "Error checking for server overload: ${e.message}")
        }
    }
    
    private fun showRetryButtonForSlot(slot: String) {
        try {
            val progressOverlay = slotProgressOverlays[slot]
            val statusText = slotStatusTexts[slot]
            val cameraIcon = slotCameraIcons[slot]

            progressOverlay?.visibility = android.view.View.GONE
            statusText?.visibility = android.view.View.GONE
            cameraIcon?.visibility = android.view.View.VISIBLE

            slotStatusNormalTexts[slot]?.text = "Error: Sobrecarga del servidor"
            slotStatusNormalTexts[slot]?.setTextColor(0xFFF44336.toInt())

            Log.d("InspectionActivity", "Marked slot with server overload: $slot")
        } catch (e: Exception) {
            Log.e("InspectionActivity", "Error handling server overload UI: ${e.message}")
        }
    }
    
    private fun areAllSlotsCompleted(): Boolean {
        return try {
            if (previews.isEmpty()) return false
            previews.keys.all { slotKey ->
                val url = slotImageUrlBySlot[slotKey] ?: latestPreviewUrlBySlot[slotKey]
                !url.isNullOrBlank()
            }
        } catch (e: Exception) {
            Log.e("InspectionActivity", "Error checking all slots completed: ${e.message}")
            false
        }
    }

    private fun updateAsegurarAhoraButtonVisibility() {
        try {
            val btn = findViewById<com.google.android.material.button.MaterialButton>(R.id.btn_asegurar_ahora)
            
            // If we have a poliza URL, show "Ver Póliza" button
            if (polizaUrl != null && polizaUrl!!.isNotEmpty()) {
                btn?.text = "Ver Póliza"
                btn?.visibility = android.view.View.VISIBLE
            } else if (areAllSlotsCompleted()) {
                // Show "Asegurar Ahora" button when all slots completed
                btn?.text = "Asegurar Ahora"
                btn?.visibility = android.view.View.VISIBLE
            } else {
                // Hide button when slots are not completed
                btn?.visibility = android.view.View.GONE
            }
        } catch (e: Exception) {
            Log.e("InspectionActivity", "Error updating Asegurar Ahora visibility: ${e.message}")
        }
    }
    
    private var asegurarAhoraProgressDialog: android.app.ProgressDialog? = null
    
    private fun callAsegurarAhoraAPI(inspectionId: Int) {
        launch {
            var progressDialog: android.app.ProgressDialog? = null
            
            try {
                Log.d("InspectionActivity", "Calling asegurar-ahora API with inspection_id: $inspectionId")
                
                // Show loading indicator
                runOnUiThread {
                    findViewById<com.google.android.material.button.MaterialButton>(R.id.btn_asegurar_ahora)?.isEnabled = false
                    
                    // Show progress dialog
                    progressDialog = android.app.ProgressDialog(this@InspectionActivity).apply {
                        setMessage("Procesando aseguramiento...")
                        setCancelable(false)
                        setIndeterminate(true)
                        show()
                    }
                    asegurarAhoraProgressDialog = progressDialog
                }
                
                val apiUrl = "https://irftadijrzslfwwelphb.supabase.co/functions/v1/asegurar-ahora"
                
                // Build request body
                val jsonBody = org.json.JSONObject().apply {
                    put("inspection_id", inspectionId)
                }
                
                // Call API using SupabaseClientProvider
                val response = withContext(Dispatchers.IO) {
                    try {
                        com.example.myapplication.SupabaseClientProvider.postJson(apiUrl, jsonBody.toString())
                    } catch (e: Exception) {
                        Log.e("InspectionActivity", "Error calling asegurar-ahora API: ${e.message}", e)
                        null
                    }
                }
                
                // Hide progress dialog
                runOnUiThread {
                    progressDialog?.dismiss()
                    asegurarAhoraProgressDialog = null
                    findViewById<com.google.android.material.button.MaterialButton>(R.id.btn_asegurar_ahora)?.isEnabled = true
                }
                
                if (response == null || response.isEmpty()) {
                    runOnUiThread {
                        Toast.makeText(this@InspectionActivity, "Error al comunicarse con el servidor", Toast.LENGTH_LONG).show()
                    }
                    return@launch
                }
                
                // Parse response
                val responseJson = org.json.JSONObject(response)
                val success = responseJson.optString("success", "false").lowercase() == "true"
                val message = responseJson.optString("message", "Error desconocido")
                val polizaUrlFromApi = responseJson.optString("poliza_url", "")
                
                Log.d("InspectionActivity", "API response - success: $success, message: $message, poliza_url: $polizaUrlFromApi")
                
                runOnUiThread {
                    if (success) {
                        // Save poliza URL if provided
                        if (polizaUrlFromApi.isNotEmpty()) {
                            polizaUrl = polizaUrlFromApi
                            savePolizaUrl(polizaUrlFromApi)
                            Log.d("InspectionActivity", "Saved poliza URL: $polizaUrlFromApi")
                        }
                        
                        // Update button to "Ver Póliza" if we have a poliza URL
                        if (polizaUrlFromApi.isNotEmpty()) {
                            updateButtonToVerPoliza()
                        }
                        
                        // Reload InspectionActivity data
                        //Toast.makeText(this@InspectionActivity, message.ifEmpty { "Operación exitosa" }, Toast.LENGTH_SHORT).show()
                        // Reload all inspection views and data
                        //loadInspectionViews()
                        // Check inspection status after successful asegurar-ahora call
                        checkInspectionStatus(inspectionId)
                    } else {
                        // Show error message
                        Toast.makeText(this@InspectionActivity, message, Toast.LENGTH_LONG).show()
                    }
                }
                
            } catch (e: Exception) {
                Log.e("InspectionActivity", "Error in callAsegurarAhoraAPI: ${e.message}", e)
                runOnUiThread {
                    progressDialog?.dismiss()
                    asegurarAhoraProgressDialog = null
                    findViewById<com.google.android.material.button.MaterialButton>(R.id.btn_asegurar_ahora)?.isEnabled = true
                    Toast.makeText(this@InspectionActivity, "Error: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }
    
    private fun checkInspectionStatus(inspectionId: Int) {
        launch {
            try {
                Log.d("InspectionActivity", "Checking inspection status for inspection_id: $inspectionId")
                
                val apiUrl = "https://irftadijrzslfwwelphb.supabase.co/functions/v1/check-inspection-status"
                
                // Build request body
                val jsonBody = org.json.JSONObject().apply {
                    put("inspection_id", inspectionId)
                }
                
                // Call API using SupabaseClientProvider
                val response = withContext(Dispatchers.IO) {
                    try {
                        com.example.myapplication.SupabaseClientProvider.postJson(apiUrl, jsonBody.toString())
                    } catch (e: Exception) {
                        Log.e("InspectionActivity", "Error calling check-inspection-status API: ${e.message}", e)
                        null
                    }
                }
                
                if (response == null || response.isEmpty()) {
                    Log.w("InspectionActivity", "Empty or null response from check-inspection-status API")
                    return@launch
                }
                
                // Parse response
                val responseJson = org.json.JSONObject(response)
                val success = responseJson.optString("success", "false").lowercase() == "true"
                val message = responseJson.optString("message", "")
                
                Log.d("InspectionActivity", "check-inspection-status API response - success: $success, message: $message")
                
                runOnUiThread {
                    if (success && message.isNotEmpty()) {
                        // Update instructions text
                        val instructionsText = findViewById<TextView>(R.id.instructions_text)
                        instructionsText?.text = message
                        
                        // Hide "Asegurar Ahora" button only if we don't have a poliza URL
                        // If we have polizaUrl, the button should show "Ver Póliza"
                        if (polizaUrl == null || polizaUrl!!.isEmpty()) {
                            findViewById<com.google.android.material.button.MaterialButton>(R.id.btn_asegurar_ahora)?.visibility = android.view.View.GONE
                        }
                        
                        Log.d("InspectionActivity", "Updated instructions text")
                    } else {
                        // Keep view as is (don't change anything)
                        Log.d("InspectionActivity", "Status check returned false, keeping view as is")
                    }
                }
                
            } catch (e: Exception) {
                Log.e("InspectionActivity", "Error in checkInspectionStatus: ${e.message}", e)
                // Don't show error to user, just log it
            }
        }
    }
    
    private fun setupAsegurarAhoraButton() {
        val btn = findViewById<com.google.android.material.button.MaterialButton>(R.id.btn_asegurar_ahora)
        btn?.setOnClickListener {
            try {
                if (polizaUrl != null && polizaUrl!!.isNotEmpty()) {
                    // Open PDF viewer
                    openPdfViewer(polizaUrl!!)
                } else {
                    // Call asegurar-ahora API
                    if (inspectionId == null || inspectionId!! <= 0) {
                        Toast.makeText(this, "Error: No hay inspección válida", Toast.LENGTH_SHORT).show()
                        return@setOnClickListener
                    }
                    callAsegurarAhoraAPI(inspectionId!!)
                }
            } catch (e: Exception) {
                Log.e("InspectionActivity", "Error on button click: ${e.message}")
                Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }
    
    private fun updateButtonToVerPoliza() {
        val btn = findViewById<com.google.android.material.button.MaterialButton>(R.id.btn_asegurar_ahora)
        btn?.text = "Ver Póliza"
        btn?.visibility = android.view.View.VISIBLE
        Log.d("InspectionActivity", "Button updated to 'Ver Póliza'")
    }
    
    private fun openPdfViewer(pdfUrl: String) {
        try {
            Log.d("InspectionActivity", "Opening PDF viewer with URL: $pdfUrl")
            val intent = Intent(this, PdfViewerActivity::class.java)
            intent.putExtra("pdf_url", pdfUrl)
            startActivity(intent)
        } catch (e: Exception) {
            Log.e("InspectionActivity", "Error opening PDF viewer: ${e.message}", e)
            Toast.makeText(this, "Error al abrir la póliza: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }
    
    private fun savePolizaUrl(url: String) {
        try {
            val sharedPref = getSharedPreferences("inspection_data", MODE_PRIVATE)
            sharedPref.edit()
                .putString("poliza_url_${inspectionId}", url)
                .apply()
            Log.d("InspectionActivity", "Saved poliza URL to SharedPreferences")
        } catch (e: Exception) {
            Log.e("InspectionActivity", "Error saving poliza URL: ${e.message}")
        }
    }
    
    private fun loadPolizaUrl() {
        try {
            if (inspectionId == null || inspectionId!! <= 0) return
            
            val sharedPref = getSharedPreferences("inspection_data", MODE_PRIVATE)
            val savedUrl = sharedPref.getString("poliza_url_${inspectionId}", null)
            
            if (!savedUrl.isNullOrEmpty()) {
                polizaUrl = savedUrl
                updateButtonToVerPoliza()
                Log.d("InspectionActivity", "Loaded poliza URL from SharedPreferences: $savedUrl")
            }
        } catch (e: Exception) {
            Log.e("InspectionActivity", "Error loading poliza URL: ${e.message}")
        }
    }
    
    private fun refreshInspectionSlots(inspectionId: Int) {
        launch {
            val swipeRefreshLayout = findViewById<SwipeRefreshLayout>(R.id.swipe_refresh_layout)
            
            try {
                Log.d("InspectionActivity", "Refreshing inspection slots for inspection_id: $inspectionId")
                
                val apiUrl = "https://irftadijrzslfwwelphb.supabase.co/functions/v1/refresh-inspection-slots"
                
                // Build request body
                val jsonBody = org.json.JSONObject().apply {
                    put("inspection_id", inspectionId)
                }
                
                // Call API using SupabaseClientProvider
                val response = withContext(Dispatchers.IO) {
                    try {
                        com.example.myapplication.SupabaseClientProvider.postJson(apiUrl, jsonBody.toString())
                    } catch (e: Exception) {
                        Log.e("InspectionActivity", "Error calling refresh-inspection-slots API: ${e.message}", e)
                        null
                    }
                }
                
                if (response == null || response.isEmpty()) {
                    Log.w("InspectionActivity", "Empty or null response from refresh-inspection-slots API")
                    runOnUiThread {
                        swipeRefreshLayout.isRefreshing = false
                    }
                    return@launch
                }
                
                // Parse response array
                val responseArray = org.json.JSONArray(response)
                Log.d("InspectionActivity", "Received ${responseArray.length()} slot updates")
                
                // Ensure slots are loaded before processing updates
                if (inspectionViewImageIdBySlot.isEmpty()) {
                    Log.w("InspectionActivity", "No slots loaded yet, reloading...")
                    loadInspectionViews()
                    // Wait a bit for slots to load
                    delay(500)
                }
                
                // Create reverse mapping: inspection_view_image_id -> slotId
                val slotIdByImageId = inspectionViewImageIdBySlot.entries.associate { (slotId, imageId) -> imageId to slotId }
                Log.d("InspectionActivity", "Created reverse mapping with ${slotIdByImageId.size} entries")
                
                runOnUiThread {
                    var updatedCount = 0
                    
                    // Iterate through the response array
                    for (i in 0 until responseArray.length()) {
                        val slotUpdate = responseArray.getJSONObject(i)
                        val inspectionViewImageId = slotUpdate.optInt("inspection_view_image_id", -1)
                        val success = slotUpdate.optString("success", "false").lowercase() == "true"
                        val status = slotUpdate.optString("status", "")
                        
                        Log.d("InspectionActivity", "Processing update - inspection_view_image_id: $inspectionViewImageId, success: $success, status: $status")
                        
                        if (success && inspectionViewImageId != -1) {
                            // Find the slot corresponding to this inspection_view_image_id
                            val slotId = slotIdByImageId[inspectionViewImageId]
                            
                            if (slotId != null) {
                                Log.d("InspectionActivity", "Found slot '$slotId' for inspection_view_image_id: $inspectionViewImageId")
                                
                                // Update slot status
                                updateSlotFromRefresh(slotId, status, inspectionViewImageId)
                                updatedCount++
                            } else {
                                Log.w("InspectionActivity", "No slot found for inspection_view_image_id: $inspectionViewImageId")
                            }
                        } else {
                            Log.d("InspectionActivity", "Skipping update - success: $success, inspection_view_image_id: $inspectionViewImageId")
                        }
                    }
                    
                    Log.d("InspectionActivity", "Updated $updatedCount slots from refresh API")
                    
                    // Update button visibility after refresh
                    updateAsegurarAhoraButtonVisibility()
                    
                    // Stop refreshing
                    swipeRefreshLayout.isRefreshing = false
                }
                
            } catch (e: Exception) {
                Log.e("InspectionActivity", "Error in refreshInspectionSlots: ${e.message}", e)
                runOnUiThread {
                    swipeRefreshLayout.isRefreshing = false
                    Toast.makeText(this@InspectionActivity, "Error al actualizar slots: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    
    private fun updateSlotFromRefresh(slotId: String, status: String, inspectionViewImageId: Int) {
        try {
            Log.d("InspectionActivity", "=== UPDATING SLOT FROM REFRESH ===")
            Log.d("InspectionActivity", "Slot: '$slotId', Status: '$status', inspection_view_image_id: $inspectionViewImageId")
            
            val sharedPref = getSharedPreferences("inspection_data", MODE_PRIVATE)
            
            // Get the slot data to retrieve imageUrl if available
            val slot = inspectionSlots.find { it.id == inspectionViewImageId }
            val imageUrl = slot?.imageUrl ?: sharedPref.getString("${slotId}_imageUrl", "")
            
            // Get inspectionViewId from slot if available
            val inspectionViewId = slot?.inspectionViewId ?: sharedPref.getInt("${slotId}_inspectionViewId", 0)
            
            // Clear processing state
            val editor = sharedPref.edit()
            editor.remove("${slotId}_processing")
            editor.remove("${slotId}_progress")
            
            // Update status in SharedPreferences
            if (status.isNotEmpty()) {
                editor.putString("${slotId}_estadoInspeccion", status)
                
                // Update comments based on status
                val comentarios = when (status.lowercase()) {
                    "aprobada" -> "Validado exitosamente"
                    "rechazada" -> "Validación con observaciones"
                    else -> "Estado: $status"
                }
                editor.putString("${slotId}_comentariosInspeccion", comentarios)
            }
            
            // If we have imageUrl, save it
            if (!imageUrl.isNullOrEmpty()) {
                editor.putString("${slotId}_imageUrl", imageUrl)
                latestPreviewUrlBySlot[slotId] = imageUrl
                slotImageUrlBySlot[slotId] = imageUrl
            }
            
            // Save inspectionViewId if available
            if (inspectionViewId > 0) {
                editor.putInt("${slotId}_inspectionViewId", inspectionViewId)
            }
            
            editor.apply()
            Log.d("InspectionActivity", "Updated SharedPreferences for slot: $slotId")
            
            // Update UI status
            updateSlotStatusWithInspection(slotId, status)
            
            // Load image if available
            if (!imageUrl.isNullOrEmpty()) {
                previews[slotId]?.let { imageView ->
                    loadImageWithRetry(imageView, imageUrl)
                }
            }
            
            // Clear progress UI
            slotProgressOverlays[slotId]?.visibility = android.view.View.GONE
            slotStatusTexts[slotId]?.visibility = android.view.View.GONE
            slotCameraIcons[slotId]?.visibility = android.view.View.VISIBLE
            
            Log.d("InspectionActivity", "=== FINISHED UPDATING SLOT FROM REFRESH ===")
            
        } catch (e: Exception) {
            Log.e("InspectionActivity", "Error updating slot from refresh: ${e.message}", e)
        }
    }
}


