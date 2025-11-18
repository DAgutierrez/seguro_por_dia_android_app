package com.example.myapplication

import android.Manifest
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.MotionEvent
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.ImageAnalysis
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.lifecycle.lifecycleScope
import com.example.myapplication.Constants.LABELS_PATH
import com.example.myapplication.Constants.MODEL_PATH
import com.example.myapplication.databinding.ActivityCameraViewBinding
import kotlinx.coroutines.launch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors


class CameraViewActivity : AppCompatActivity(), Detector.DetectorListener, CameraZoomManager.ZoomListener {
    private lateinit var binding: ActivityCameraViewBinding
    private val isFrontCamera = false

    private var cameraProvider: ProcessCameraProvider? = null
    private var detector: Detector? = null
    private lateinit var cameraExecutor: ExecutorService
    private lateinit var zoomManager: CameraZoomManager
    private var isFlashOn = false
    private var camera: androidx.camera.core.Camera? = null
    private var imageAnalyzerRef: ImageAnalysis? = null
    private var lastRotatedBitmap: android.graphics.Bitmap? = null
    private var captureMode: Boolean = false
    private var captureSlot: String? = null
    private var inspectionViewId: Int = -1
    private var inspectionViewImageId: Int = -1
    private var inspectionViewDescription: String? = null
    private var requiredCameraPosition: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCameraViewBinding.inflate(layoutInflater)
        setContentView(binding.root)
        captureMode = intent.getBooleanExtra("captureMode", false)
        captureSlot = intent.getStringExtra("slot")
        inspectionViewId = intent.getIntExtra("inspectionViewId", -1)
        inspectionViewImageId = intent.getIntExtra("inspectionViewImageId", -1)
        inspectionViewDescription = intent.getStringExtra("inspectionViewDescription")
        //requiredCameraPosition = intent.getStringExtra("cameraPosition")
        requiredCameraPosition = "horizontal"

        cameraExecutor = Executors.newSingleThreadExecutor()

        try {
            initializeDetector()
            setupInitialUI()
            
            // Position controls after layout is ready - use multiple posts to ensure it works
            binding.root.post {
                binding.bottomControls.post {
                    positionControlsForOrientation()
                    // Force layout pass after positioning
                    binding.cameraContainer.requestLayout()
                    binding.cameraContainer.invalidate()
                }
            }
            
            // Also position on next frame to catch any delayed layout changes
            binding.root.postDelayed({
                positionControlsForOrientation()
            }, 100)
            
            // Validate orientation immediately if we have a camera position requirement
            if (requiredCameraPosition != null) {
                Log.d(TAG, "Camera position requirement: $requiredCameraPosition")
                validateOrientation()
            }

            if (allPermissionsGranted()) {
                startCamera()
            } else {
                ActivityCompat.requestPermissions(this, REQUIRED_PERMISSIONS, REQUEST_CODE_PERMISSIONS)
            }

        } catch (e: Exception) {
            Log.e(TAG, "Error in onCreate: ${e.message}")
            showErrorDialog("Error inicializando la aplicación", e.message ?: "Error desconocido")
        }
    }

    private fun initializeDetector() {
        try {
            detector = Detector(baseContext, MODEL_PATH, LABELS_PATH, this@CameraViewActivity)
            // Enable GPU acceleration by default
            detector?.restart(isGpu = true)
            Log.d(TAG, "Detector initialized successfully with GPU acceleration enabled")
        } catch (e: Exception) {
            Log.e(TAG, "Error initializing detector: ${e.message}")
            showErrorDialog("Error inicializando detector", e.message ?: "Error desconocido")
        }
    }

    private fun setupInitialUI() {
        try {

        } catch (e: Exception) {
            Log.e(TAG, "Error setting up initial UI: ${e.message}")
        }
    }

    private fun getCurrentOrientation(): String {
        return when (resources.configuration.orientation) {
            Configuration.ORIENTATION_LANDSCAPE -> "horizontal"
            Configuration.ORIENTATION_PORTRAIT -> "vertical"
            else -> "unknown"
        }
    }

    private fun validateOrientation() {
        if (requiredCameraPosition == null || requiredCameraPosition == "both") {
            // No restriction or both orientations allowed
            binding.captureButton.isEnabled = true
            binding.orientationWarning.visibility = android.view.View.GONE
            return
        }

        val currentOrientation = getCurrentOrientation()
        val isOrientationCorrect = currentOrientation == requiredCameraPosition

        if (isOrientationCorrect) {
            // Orientation is correct
            binding.captureButton.isEnabled = true
            binding.orientationWarning.visibility = android.view.View.GONE
            Log.d(TAG, "Orientation is correct: $currentOrientation")
        } else {
            // Orientation is incorrect
            binding.captureButton.isEnabled = false
            
            // Set appropriate warning message
            val message = when (requiredCameraPosition) {
                "horizontal" -> "Debes poner tu celular en horizontal"
                "vertical" -> "Debes poner tu celular en vertical"
                else -> "Orientación incorrecta"
            }
            
            binding.orientationWarning.text = message
            binding.orientationWarning.visibility = android.view.View.VISIBLE
            Log.d(TAG, "Orientation is incorrect: $currentOrientation, required: $requiredCameraPosition")
        }
    }

    private fun setupListeners() {
        binding.apply {
            // Back button
            backButton.setOnClickListener {
                finish()
            }

            // Flash Toggle
            flashToggle.setOnClickListener {
                isFlashOn = !isFlashOn
                toggleFlash()
            }

            // GPU is enabled by default
            Log.d(TAG, "GPU acceleration enabled by default")

            if (captureMode) {
                captureButton.setOnClickListener {
                    try {
                        val bmp = lastRotatedBitmap
                        if (bmp == null) {
                            android.widget.Toast.makeText(this@CameraViewActivity, "Preparando cámara... intenta de nuevo", android.widget.Toast.LENGTH_SHORT).show()
                            return@setOnClickListener
                        }
                        binding.captureButton.isEnabled = false
                        
                        // Show progress dialog
                        val progressDialog = android.app.ProgressDialog(this@CameraViewActivity).apply {
                            setMessage("Subiendo foto...")
                            setCancelable(false)
                            show()
                        }
                        
                        val stream = java.io.ByteArrayOutputStream()
                        bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, stream)
                        val bytes = stream.toByteArray()
                        Executors.newSingleThreadExecutor().execute {
                            try {
                                val uploadedPublicUrl = SupabaseClientProvider.uploadPng(bytes, pathPrefix = captureSlot ?: "")
                                val storagePath = SupabaseClientProvider.storagePathFromPublicUrl(uploadedPublicUrl)

                                Log.d(TAG, "Image uploaded successfully: $uploadedPublicUrl")
                                Log.d(TAG, "Returning to InspectionActivity with: slot=$captureSlot, storagePath=$storagePath, inspectionViewId=$inspectionViewId, inspectionViewImageId=$inspectionViewImageId")
                                
                                // Update the inspection-view-image with the uploaded URL in the background
                                if (inspectionViewImageId > 0) {
                                    try {
                                        kotlinx.coroutines.GlobalScope.launch {
                                            val result = InspectionRepository.updateInspectionViewImage(inspectionViewImageId, uploadedPublicUrl)
                                            if (result.isSuccess) {
                                                Log.d(TAG, "Successfully updated inspection-view-image.id=$inspectionViewImageId with URL")
                                            } else {
                                                Log.e(TAG, "Failed to update inspection-view-image: ${result.exceptionOrNull()?.message}")
                                            }
                                        }
                                    } catch (e: Exception) {
                                        Log.e(TAG, "Error updating inspection-view-image: ${e.message}")
                                    }
                                }
                                
                                // Return immediately to InspectionActivity with the uploaded URL and inspectionViewId
                                // InspectionActivity will handle the prechecks in background
                                runOnUiThread {
                                    progressDialog.dismiss()
                                    val result = android.content.Intent().apply {
                                        putExtra("uploadedUrl", uploadedPublicUrl)
                                        putExtra("slot", captureSlot)
                                        putExtra("storagePath", storagePath)
                                        putExtra("inspectionViewId", inspectionViewId)
                                        putExtra("inspectionViewImageId", inspectionViewImageId)
                                    }
                                    setResult(android.app.Activity.RESULT_OK, result)
                                    android.widget.Toast.makeText(this@CameraViewActivity, "Foto subida", android.widget.Toast.LENGTH_SHORT).show()
                                    Log.d(TAG, "Setting result and finishing CameraViewActivity")
                                    finish()
                                }
                            } catch (t: Throwable) {
                                Log.e(TAG, "Upload failed: ${t.message}", t)
                                runOnUiThread {
                                    progressDialog.dismiss()
                                    binding.captureButton.isEnabled = true
                                    android.widget.Toast.makeText(this@CameraViewActivity, "Error al subir: ${t.message}", android.widget.Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    } catch (t: Throwable) {
                        Log.e(TAG, "Capture failed: ${t.message}")
                        binding.captureButton.isEnabled = true
                        android.widget.Toast.makeText(this@CameraViewActivity, "Error al capturar", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }





    private fun extractValueFromJson(jsonText: String, attribute: String): String? {
        return try {
            val obj = org.json.JSONObject(jsonText)
            // support nested attributes like a.b.c
            val parts = attribute.split('.')
            var current: Any = obj
            for (part in parts) {
                if (current is org.json.JSONObject) {
                    current =
                        if ((current as org.json.JSONObject).has(part)) (current as org.json.JSONObject).get(
                            part
                        ) else return null
                } else return null
            }
            when (current) {
                is String -> current
                is Number -> current.toString()
                is Boolean -> current.toString()
                else -> current.toString()
            }
        } catch (e: Exception) {
            Log.e(TAG, "JSON parse error: ${e.message}")
            null
        }
    }


    private fun showInfoDialog(message: String) {
        try {
            AlertDialog.Builder(this)
                .setTitle("Validación de Foto")
                .setMessage(message)
                .setPositiveButton("Entendido") { dialog, _ -> 
                    dialog.dismiss()
                    // Usuario permanece en la cámara, no se hace nada adicional
                }
                .setCancelable(false)
                .show()
        } catch (e: Exception) {
            Log.e(TAG, "Error showing dialog: ${e.message}")
        }
    }

    private fun startCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)
        cameraProviderFuture.addListener({
            try {
                cameraProvider = cameraProviderFuture.get()
                setupZoomManager()
                // bindCameraUseCases() will be called from setupZoomManager after initialization
            } catch (e: Exception) {
                Log.e(TAG, "Error starting camera: ${e.message}")
                showErrorDialog("Error iniciando cámara", e.message ?: "Error desconocido")
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun setupZoomManager() {
        try {
            cameraProvider?.let { provider ->
                if (detector == null) {
                    Log.e(TAG, "Detector is null, cannot setup zoom manager")
                    return
                }

                Log.d(TAG, "Setting up zoom manager with detector: ${detector != null}")

                zoomManager = CameraZoomManager(
                    context = this,
                    cameraProvider = provider,
                    previewView = binding.viewFinder,
                    overlayView = binding.overlay,
                    cameraExecutor = cameraExecutor,
                    detector = detector,
                    isFrontCamera = isFrontCamera
                )

                // Set UI elements
                zoomManager.setUIElements(
                    zoomSlider = binding.zoomSlider,
                    zoom05x = binding.zoom05x,
                    zoom1x = binding.zoom1x
                )

                // Set zoom listener
                zoomManager.setZoomListener(this)

                // Initialize zoom manager
                zoomManager.initialize()

                // Setup other listeners
                setupListeners()

                // Now bind camera use cases after everything is ready
                bindCameraUseCases()

                Log.d(TAG, "Zoom manager setup completed with detector")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error setting up zoom manager: ${e.message}")
            showErrorDialog("Error configurando zoom manager", e.message ?: "Error desconocido")
        }
    }

    private fun bindCameraUseCases() {
        try {
            Log.d(TAG, "bindCameraUseCases called - detector: ${detector != null}")

            // Don't use zoom manager's bindCameraUseCases, handle everything ourselves
            val safeRotation = binding.viewFinder.display?.rotation
                ?: windowManager.defaultDisplay.rotation
            val cameraSelector = zoomManager.getCurrentCameraSelector()

            val preview = androidx.camera.core.Preview.Builder()
                .setTargetAspectRatio(androidx.camera.core.AspectRatio.RATIO_4_3)
                .setTargetRotation(safeRotation)
                .build()

            val imageAnalyzer = ImageAnalysis.Builder()
                .setTargetAspectRatio(androidx.camera.core.AspectRatio.RATIO_4_3)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setTargetRotation(safeRotation)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .build()

            imageAnalyzer.setAnalyzer(cameraExecutor) { imageProxy ->
                try {
                    val localDetector = detector
                    if (localDetector == null) {
                        imageProxy.close()
                        return@setAnalyzer
                    }

                    val bitmapBuffer = android.graphics.Bitmap.createBitmap(
                        imageProxy.width,
                        imageProxy.height,
                        android.graphics.Bitmap.Config.ARGB_8888
                    )
                    imageProxy.planes[0].buffer?.let { buffer ->
                        bitmapBuffer.copyPixelsFromBuffer(buffer)
                    }

                    runOnUiThread {
                        binding.overlay.setRotationParams(
                            rotationDegrees = imageProxy.imageInfo.rotationDegrees,
                            isFrontCamera = isFrontCamera
                        )
                        binding.overlay.setImageDimensions(
                            sourceWidth = imageProxy.width,
                            sourceHeight = imageProxy.height
                        )
                    }

                    val matrix = android.graphics.Matrix().apply {
                        postRotate(imageProxy.imageInfo.rotationDegrees.toFloat())
                        if (isFrontCamera) {
                            postScale(
                                -1f,
                                1f,
                                imageProxy.width.toFloat(),
                                imageProxy.height.toFloat()
                            )
                        }
                    }

                    val rotatedBitmap = android.graphics.Bitmap.createBitmap(
                        bitmapBuffer, 0, 0, bitmapBuffer.width, bitmapBuffer.height,
                        matrix, true
                    )
                    lastRotatedBitmap = rotatedBitmap

                    // Pass rotated bitmap dimensions to overlay for accurate letterbox inverse mapping
                    runOnUiThread {
                        try {
                            binding.overlay.setImageDimensions(
                                sourceWidth = rotatedBitmap.width,
                                sourceHeight = rotatedBitmap.height
                            )
                            // Log.d(TAG, "Overlay image dims set: ${rotatedBitmap.width}x${rotatedBitmap.height}")
                        } catch (_: Throwable) {
                        }
                    }

                    localDetector.detect(rotatedBitmap)
                } catch (t: Throwable) {
                    Log.e(TAG, "Analyzer error: ${t.message}", t)
                } finally {
                    try {
                        imageProxy.close()
                    } catch (_: Throwable) {
                    }
                }
            }

            imageAnalyzerRef = imageAnalyzer

            // Bind camera with our custom analyzer
            cameraProvider?.unbindAll()
            camera = cameraProvider?.bindToLifecycle(
                this,
                cameraSelector,
                preview,
                imageAnalyzer
            )

            if (camera == null) {
                Log.e(TAG, "Failed to bind camera use cases")
                showErrorDialog("Error", "No se pudo configurar la cámara")
                return
            }

            // Set up zoom state observation
            val currentZoomRatio = zoomManager.getCurrentZoomRatio()
            Log.d(TAG, "Setting zoom ratio to: $currentZoomRatio")
            val currentCamera = camera
            currentCamera?.cameraControl?.setZoomRatio(currentZoomRatio)
            currentCamera?.cameraInfo?.zoomState?.observe(this) { zoomState ->
                zoomState?.let {
                    zoomManager.updateZoomState(it.minZoomRatio, it.maxZoomRatio)
                }
            }

            preview.setSurfaceProvider(binding.viewFinder.surfaceProvider)

            Log.d(TAG, "Camera bound with custom image analyzer")

        } catch (e: Exception) {
            Log.e(TAG, "Error binding camera use cases: ${e.message}")
            showErrorDialog("Error configurando la cámara", e.message ?: "Error desconocido")
        }
    }

    private fun allPermissionsGranted() = REQUIRED_PERMISSIONS.all {
        ContextCompat.checkSelfPermission(baseContext, it) == PackageManager.PERMISSION_GRANTED
    }

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (it[Manifest.permission.CAMERA] == true) {
            startCamera()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            imageAnalyzerRef?.clearAnalyzer()
        } catch (_: Throwable) {
        }
        detector?.close()
        cameraExecutor.shutdown()
    }

    override fun onPause() {
        super.onPause()
        try {
            // Solo limpiar el analyzer, no desvincular la cámara completamente
            imageAnalyzerRef?.clearAnalyzer()
        } catch (e: Exception) {
            Log.e(TAG, "Error in onPause: ${e.message}")
        }
    }

    override fun onResume() {
        super.onResume()
        try {
            // Reinicializar detector si es necesario
            if (detector == null) {
                initializeDetector()
            }

            // Solo reiniciar cámara si no hay cámara activa
            if (camera == null && allPermissionsGranted()) {
                startCamera()
            } else if (!allPermissionsGranted()) {
                requestPermissionLauncher.launch(REQUIRED_PERMISSIONS)
            }
            
            // Ensure controls are positioned correctly on resume
            binding.root.post {
                positionControlsForOrientation()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error in onResume: ${e.message}")
            showErrorDialog("Error reanudando cámara", e.message ?: "Error desconocido")
        }
    }
    
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            // When window gets focus, ensure controls are positioned correctly
            // This is especially important when starting in landscape
            binding.root.post {
                positionControlsForOrientation()
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        try {
            Log.d(TAG, "Configuration changed, orientation: ${newConfig.orientation}")

            // Validate orientation with the new configuration
            validateOrientation()
            positionControlsForOrientation()

            // Reiniciar la cámara para adaptarse al nuevo layout
            if (allPermissionsGranted()) {
                // Desvincular la cámara actual
                cameraProvider?.unbindAll()
                camera = null

                // Reiniciar la cámara con la nueva configuración
                startCamera()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error handling configuration change: ${e.message}")
            showErrorDialog("Error adaptando a nueva orientación", e.message ?: "Error desconocido")
        }
    }

    private fun positionControlsForOrientation() {
        try {
            val container = binding.cameraContainer
            val bottomControls = binding.bottomControls
            val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

            Log.d(TAG, "=== Positioning controls ===")
            Log.d(TAG, "Orientation: ${if (isLandscape) "landscape" else "portrait"}")
            Log.d(TAG, "Current visibility: ${bottomControls.visibility}")
            Log.d(TAG, "Current alpha: ${bottomControls.alpha}")
            Log.d(TAG, "Current width: ${bottomControls.width}, height: ${bottomControls.height}")
            Log.d(TAG, "Measured width: ${bottomControls.measuredWidth}, height: ${bottomControls.measuredHeight}")
            Log.d(TAG, "Parent: ${bottomControls.parent}")

            // Ensure view is visible before positioning
            bottomControls.visibility = android.view.View.VISIBLE
            bottomControls.alpha = 1f

            val lp = (bottomControls.layoutParams as? ConstraintLayout.LayoutParams)
                ?: ConstraintLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT
                )
            
            // Clear all existing constraints first
            lp.topToTop = ConstraintLayout.LayoutParams.UNSET
            lp.topToBottom = ConstraintLayout.LayoutParams.UNSET
            lp.bottomToBottom = ConstraintLayout.LayoutParams.UNSET
            lp.bottomToTop = ConstraintLayout.LayoutParams.UNSET
            lp.startToStart = ConstraintLayout.LayoutParams.UNSET
            lp.startToEnd = ConstraintLayout.LayoutParams.UNSET
            lp.endToEnd = ConstraintLayout.LayoutParams.UNSET
            lp.endToStart = ConstraintLayout.LayoutParams.UNSET
            
            if (isLandscape) {
                // Right side, centered vertically, overlay
                lp.endToEnd = ConstraintLayout.LayoutParams.PARENT_ID
                lp.topToTop = ConstraintLayout.LayoutParams.PARENT_ID
                lp.bottomToBottom = ConstraintLayout.LayoutParams.PARENT_ID
                lp.marginEnd = (16 * resources.displayMetrics.density).toInt()
                lp.topMargin = 0
                lp.bottomMargin = 0
                lp.width = android.view.ViewGroup.LayoutParams.WRAP_CONTENT
                lp.height = android.view.ViewGroup.LayoutParams.WRAP_CONTENT
                
                bottomControls.layoutParams = lp
                bottomControls.visibility = android.view.View.VISIBLE
                bottomControls.bringToFront()
                bottomControls.elevation = 16f
                bottomControls.translationZ = 16f
                bottomControls.alpha = 1f
                
                Log.d(TAG, "Controls positioned for landscape - Right side")
                Log.d(TAG, "LayoutParams: endToEnd=${lp.endToEnd}, topToTop=${lp.topToTop}, bottomToBottom=${lp.bottomToBottom}, marginEnd=${lp.marginEnd}")
            } else {
                // Bottom center in portrait
                lp.endToEnd = ConstraintLayout.LayoutParams.PARENT_ID
                lp.startToStart = ConstraintLayout.LayoutParams.PARENT_ID
                lp.bottomToBottom = ConstraintLayout.LayoutParams.PARENT_ID
                lp.marginEnd = 0
                lp.marginStart = 0
                lp.bottomMargin = (16 * resources.displayMetrics.density).toInt()
                lp.width = android.view.ViewGroup.LayoutParams.MATCH_PARENT
                lp.height = android.view.ViewGroup.LayoutParams.WRAP_CONTENT
                
                bottomControls.layoutParams = lp
                bottomControls.visibility = android.view.View.VISIBLE
                bottomControls.alpha = 1f
                
                Log.d(TAG, "Controls positioned for portrait - Bottom center")
            }
            
            // Force layout recalculation multiple times to ensure it takes effect
            container.requestLayout()
            container.invalidate()
            bottomControls.requestLayout()
            bottomControls.invalidate()
            bottomControls.forceLayout()
            
            // Post again to check final state
            bottomControls.post {
                Log.d(TAG, "=== After layout pass ===")
                Log.d(TAG, "Final visibility: ${bottomControls.visibility}")
                Log.d(TAG, "Final width: ${bottomControls.width}, height: ${bottomControls.height}")
                Log.d(TAG, "Final x: ${bottomControls.x}, y: ${bottomControls.y}")
                Log.d(TAG, "Is visible: ${bottomControls.visibility == android.view.View.VISIBLE && bottomControls.alpha > 0 && bottomControls.width > 0 && bottomControls.height > 0}")
            }
            
            Log.d(TAG, "Controls positioning completed")
        } catch (e: Exception) {
            Log.e(TAG, "Error positioning controls: ${e.message}", e)
        }
    }

    companion object {
        private const val TAG = "Camera"
        private const val REQUEST_CODE_PERMISSIONS = 10
        private val REQUIRED_PERMISSIONS = mutableListOf(
            Manifest.permission.CAMERA
        ).toTypedArray()
    }

    override fun onEmptyDetect() {
        runOnUiThread {
            binding.overlay.clear()
            zoomManager.updateDetectionCount(0)
        }
    }

    override fun onDetect(boundingBoxes: List<BoundingBox>, inferenceTime: Long) {
        runOnUiThread {
            //binding.inferenceTime.text = "${inferenceTime}ms"
            zoomManager.updateDetectionCount(boundingBoxes.size)
            binding.overlay.apply {
                setResults(boundingBoxes)
                invalidate()
            }
        }
    }

    // CameraZoomManager.ZoomListener implementation
    override fun onCameraSwitched(cameraId: String) {
        Log.d(TAG, "Camera switched to: $cameraId")
    }

    override fun onZoomChanged(zoomRatio: Float) {
        Log.d(TAG, "Zoom changed to: $zoomRatio")
    }

    override fun onCameraSwitchNeeded() {
        Log.d(TAG, "Camera switch needed, rebinding with new selector")
        // Rebind camera with new selector but keep our custom image analyzer
        bindCameraUseCases()
    }

    override fun onDetectionCountChanged(count: Int) {
        //Log.d(TAG, "Detection count changed to: $count")
    }

    private fun toggleFlash() {
        try {
            val currentCamera = camera
            currentCamera?.cameraControl?.enableTorch(isFlashOn)
            updateFlashIcon()
            Log.d(TAG, "Flash toggled: $isFlashOn")
        } catch (e: Exception) {
            Log.e(TAG, "Error toggling flash: ${e.message}")
        }
    }

    private fun updateFlashIcon() {
        try {
            binding.flashToggle.setImageResource(
                if (isFlashOn) R.drawable.ic_flash_on else R.drawable.ic_flash_off
            )
        } catch (e: Exception) {
            Log.e(TAG, "Error updating flash icon: ${e.message}")
        }
    }

    override fun onTouchEvent(event: MotionEvent?): Boolean {
        return if (::zoomManager.isInitialized) {
            zoomManager.onTouchEvent(event)
        } else {
            super.onTouchEvent(event)
        }
    }

    private fun showErrorDialog(title: String, message: String) {
        try {
            AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("OK") { dialog, _ -> dialog.dismiss() }
                .show()
        } catch (e: Exception) {
            Log.e(TAG, "Error showing error dialog: ${e.message}")
        }
    }
}
