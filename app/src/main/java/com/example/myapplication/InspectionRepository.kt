package com.example.myapplication

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

object InspectionRepository {
    private val httpClient = OkHttpClient()
    private val json = Json { ignoreUnknownKeys = true }
    
    suspend fun createInspection(quoteId: Long): Result<CreateInspectionResponse> = withContext(Dispatchers.IO) {
        try {
            android.util.Log.d("InspectionRepository", "Creating inspection for quote: $quoteId")
            
            val url = "https://irftadijrzslfwwelphb.supabase.co/functions/v1/create-inspection"
            
            // Obtener el access token del SessionManager
            val accessToken = SessionManager.getCurrentAccessToken()
            if (accessToken.isNullOrEmpty()) {
                android.util.Log.e("InspectionRepository", "No access token available")
                return@withContext Result.failure(Exception("No access token available"))
            }
            
            val requestBody = CreateInspectionRequest(quoteId)
            val body = json.encodeToString(CreateInspectionRequest.serializer(), requestBody)
                .toRequestBody("application/json".toMediaType())
            
            val request = Request.Builder()
                .url(url)
                .addHeader("Authorization", "Bearer $accessToken")
                .addHeader("Content-Type", "application/json")
                .post(body)
                .build()
            
            httpClient.newCall(request).execute().use { response ->
                val responseBody = response.body?.string() ?: "{}"
                android.util.Log.d("InspectionRepository", "Response: $responseBody")
                
                if (response.isSuccessful) {
                    val createInspectionResponse = json.decodeFromString<CreateInspectionResponse>(responseBody)
                    android.util.Log.d("InspectionRepository", "Inspection created successfully")
                    Result.success(createInspectionResponse)
                } else {
                    android.util.Log.e("InspectionRepository", "Error: ${response.code} - $responseBody")
                    Result.failure(Exception("Error creating inspection: ${response.code}"))
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("InspectionRepository", "Error creating inspection: ${e.message}", e)
            Result.failure(e)
        }
    }
    
    suspend fun getLatestInspectionViewImageByViewId(inspectionViewId: Int): Result<InspectionViewImage?> = withContext(Dispatchers.IO) {
        try {
            android.util.Log.d("InspectionRepository", "Getting latest inspection-view-image for inspection_view_id=$inspectionViewId")
            val base = BuildConfig.SUPABASE_URL.trimEnd('/') + "/rest/v1/inspection-view-images"
            val url = "$base?inspection_view_id=eq.$inspectionViewId&order=created_at.desc&limit=1"

            val accessToken = SessionManager.getCurrentAccessToken()
            if (accessToken.isNullOrEmpty()) {
                android.util.Log.e("InspectionRepository", "No access token available")
                return@withContext Result.failure(Exception("No access token available"))
            }

            val request = Request.Builder()
                .url(url)
                .addHeader("Authorization", "Bearer $accessToken")
                .addHeader("apikey", BuildConfig.SUPABASE_ANON_KEY)
                .addHeader("Accept", "application/json")
                .get()
                .build()

            httpClient.newCall(request).execute().use { response ->
                val responseBody = response.body?.string() ?: "[]"
                android.util.Log.d("InspectionRepository", "Latest image response: $responseBody")

                if (response.isSuccessful) {
                    val list = json.decodeFromString<List<InspectionViewImage>>(responseBody)
                    Result.success(list.firstOrNull())
                } else {
                    android.util.Log.e("InspectionRepository", "Error: ${response.code} - $responseBody")
                    Result.failure(Exception("Error getting latest image: ${response.code}"))
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("InspectionRepository", "Error getting latest image: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun getInspectionViewImageDamages(inspectionViewImageId: Int): Result<List<InspectionViewImageDamage>> = withContext(Dispatchers.IO) {
        try {
            android.util.Log.d("InspectionRepository", "Getting damages for inspectionViewImageId: $inspectionViewImageId")
            val base = BuildConfig.SUPABASE_URL.trimEnd('/') + "/rest/v1/inspection-view-image-damages"
            val url = "$base?inspection_view_image_id=eq.$inspectionViewImageId"

            val accessToken = SessionManager.getCurrentAccessToken()
            if (accessToken.isNullOrEmpty()) {
                android.util.Log.e("InspectionRepository", "No access token available")
                return@withContext Result.failure(Exception("No access token available"))
            }

            val request = Request.Builder()
                .url(url)
                .addHeader("Authorization", "Bearer $accessToken")
                .addHeader("apikey", BuildConfig.SUPABASE_ANON_KEY)
                .addHeader("Accept", "application/json")
                .get()
                .build()

            httpClient.newCall(request).execute().use { response ->
                val responseBody = response.body?.string() ?: "[]"
                android.util.Log.d("InspectionRepository", "Damages response: $responseBody")

                if (response.isSuccessful) {
                    val damages = json.decodeFromString<List<InspectionViewImageDamage>>(responseBody)
                    Result.success(damages)
                } else {
                    android.util.Log.e("InspectionRepository", "Error: ${response.code} - $responseBody")
                    Result.failure(Exception("Error getting damages: ${response.code}"))
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("InspectionRepository", "Error getting damages: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun getInspectionSlots(inspectionId: Int): Result<List<InspectionViewImage>> = withContext(Dispatchers.IO) {
        try {
            android.util.Log.d("InspectionRepository", "Getting inspection slots for inspection: $inspectionId")
            
            // Query the inspection-view-images table directly via REST API
            val url = "${BuildConfig.SUPABASE_URL.trimEnd('/')}/rest/v1/inspection-view-images?inspection_id=eq.$inspectionId"
            
            // Obtener el access token del SessionManager
            val accessToken = SessionManager.getCurrentAccessToken()
            if (accessToken.isNullOrEmpty()) {
                android.util.Log.e("InspectionRepository", "No access token available")
                return@withContext Result.failure(Exception("No access token available"))
            }
            
            val request = Request.Builder()
                .url(url)
                .addHeader("Authorization", "Bearer $accessToken")
                .addHeader("apikey", BuildConfig.SUPABASE_ANON_KEY)
                .addHeader("Accept", "application/json")
                .get()
                .build()
            
            httpClient.newCall(request).execute().use { response ->
                val responseBody = response.body?.string() ?: "[]"
                android.util.Log.d("InspectionRepository", "Response: $responseBody")
                
                if (response.isSuccessful) {
                    val slots = json.decodeFromString<List<InspectionViewImage>>(responseBody)
                    android.util.Log.d("InspectionRepository", "Found ${slots.size} slots")
                    Result.success(slots)
                } else {
                    android.util.Log.e("InspectionRepository", "Error: ${response.code} - $responseBody")
                    Result.failure(Exception("Error getting inspection slots: ${response.code}"))
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("InspectionRepository", "Error getting inspection slots: ${e.message}", e)
            Result.failure(e)
        }
    }
    
    suspend fun getInspectionViewsByIds(inspectionViewIds: List<Int>): Result<List<InspectionView>> = withContext(Dispatchers.IO) {
        try {
            if (inspectionViewIds.isEmpty()) {
                return@withContext Result.success(emptyList())
            }
            
            android.util.Log.d("InspectionRepository", "Getting inspection views for IDs: $inspectionViewIds")
            
            // Build query with multiple IDs using 'in' operator
            val idsParam = inspectionViewIds.joinToString(",")
            val url = "${BuildConfig.SUPABASE_URL.trimEnd('/')}/rest/v1/inspection-view?id=in.($idsParam)"
            
            // Obtener el access token del SessionManager
            val accessToken = SessionManager.getCurrentAccessToken()
            if (accessToken.isNullOrEmpty()) {
                android.util.Log.e("InspectionRepository", "No access token available")
                return@withContext Result.failure(Exception("No access token available"))
            }
            
            val request = Request.Builder()
                .url(url)
                .addHeader("Authorization", "Bearer $accessToken")
                .addHeader("apikey", BuildConfig.SUPABASE_ANON_KEY)
                .addHeader("Accept", "application/json")
                .get()
                .build()
            
            httpClient.newCall(request).execute().use { response ->
                val responseBody = response.body?.string() ?: "[]"
                android.util.Log.d("InspectionRepository", "Response: $responseBody")
                
                if (response.isSuccessful) {
                    val inspectionViews = json.decodeFromString<List<InspectionView>>(responseBody)
                    android.util.Log.d("InspectionRepository", "Found ${inspectionViews.size} inspection views")
                    Result.success(inspectionViews)
                } else {
                    android.util.Log.e("InspectionRepository", "Error: ${response.code} - $responseBody")
                    Result.failure(Exception("Error getting inspection views: ${response.code}"))
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("InspectionRepository", "Error getting inspection views: ${e.message}", e)
            Result.failure(e)
        }
    }
    
    suspend fun updateInspectionViewImage(
        inspectionViewImageId: Int,
        imageUrl: String
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        try {
            android.util.Log.d("InspectionRepository", "Updating inspection view image ID: $inspectionViewImageId with URL: $imageUrl")
            
            // Update directly via REST API
            val url = "${BuildConfig.SUPABASE_URL.trimEnd('/')}/rest/v1/inspection-view-images?id=eq.$inspectionViewImageId"
            
            // Obtener el access token del SessionManager
            val accessToken = SessionManager.getCurrentAccessToken()
            if (accessToken.isNullOrEmpty()) {
                android.util.Log.e("InspectionRepository", "No access token available")
                return@withContext Result.failure(Exception("No access token available"))
            }
            
            val requestBody = UpdateInspectionViewImageRequest(imageUrl)
            val body = json.encodeToString(UpdateInspectionViewImageRequest.serializer(), requestBody)
                .toRequestBody("application/json".toMediaType())
            
            val request = Request.Builder()
                .url(url)
                .addHeader("Authorization", "Bearer $accessToken")
                .addHeader("apikey", BuildConfig.SUPABASE_ANON_KEY)
                .addHeader("Content-Type", "application/json")
                .addHeader("Prefer", "return=minimal")
                .patch(body)
                .build()
            
            httpClient.newCall(request).execute().use { response ->
                val responseBody = response.body?.string() ?: ""
                android.util.Log.d("InspectionRepository", "Response: $responseBody")
                
                if (response.isSuccessful) {
                    android.util.Log.d("InspectionRepository", "Image URL updated successfully")
                    Result.success(true)
                } else {
                    android.util.Log.e("InspectionRepository", "Error: ${response.code} - $responseBody")
                    Result.failure(Exception("Error updating image URL: ${response.code}"))
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("InspectionRepository", "Error updating image URL: ${e.message}", e)
            Result.failure(e)
        }
    }
    
    suspend fun updateInspectionViewImageStatus(
        inspectionViewImageId: Int,
        status: String,
        comments: String
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        try {
            android.util.Log.d("InspectionRepository", "Updating inspection view image ID: $inspectionViewImageId with status: $status")
            
            // Update directly via REST API
            val url = "${BuildConfig.SUPABASE_URL.trimEnd('/')}/rest/v1/inspection-view-images?id=eq.$inspectionViewImageId"
            
            // Obtener el access token del SessionManager
            val accessToken = SessionManager.getCurrentAccessToken()
            if (accessToken.isNullOrEmpty()) {
                android.util.Log.e("InspectionRepository", "No access token available")
                return@withContext Result.failure(Exception("No access token available"))
            }
            
            val requestBody = UpdateInspectionViewImageStatusRequest(status, comments)
            val body = json.encodeToString(UpdateInspectionViewImageStatusRequest.serializer(), requestBody)
                .toRequestBody("application/json".toMediaType())
            
            android.util.Log.d("InspectionRepository", "Request body: $body")
            android.util.Log.d("InspectionRepository", "Request URL: $url")
            
            val request = Request.Builder()
                .url(url)
                .addHeader("Authorization", "Bearer $accessToken")
                .addHeader("apikey", BuildConfig.SUPABASE_ANON_KEY)
                .addHeader("Content-Type", "application/json")
                .addHeader("Prefer", "return=minimal")
                .patch(body)
                .build()
            
            httpClient.newCall(request).execute().use { response ->
                val responseBody = response.body?.string() ?: ""
                android.util.Log.d("InspectionRepository", "Response: $responseBody")
                
                if (response.isSuccessful) {
                    android.util.Log.d("InspectionRepository", "Status and comments updated successfully")
                    Result.success(true)
                } else {
                    android.util.Log.e("InspectionRepository", "Error: ${response.code} - $responseBody")
                    Result.failure(Exception("Error updating status and comments: ${response.code}"))
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("InspectionRepository", "Error updating status and comments: ${e.message}", e)
            Result.failure(e)
        }
    }
}
