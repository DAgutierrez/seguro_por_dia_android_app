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
}
