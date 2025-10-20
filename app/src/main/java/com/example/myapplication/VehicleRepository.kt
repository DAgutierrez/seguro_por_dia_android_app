package com.example.myapplication

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody

object VehicleRepository {
    private val httpClient = OkHttpClient()
    private val json = Json { ignoreUnknownKeys = true }
    
    suspend fun getVehiclesByUserId(userId: String): List<Vehicle> = withContext(Dispatchers.IO) {
        try {
            android.util.Log.d("VehicleRepository", "Fetching vehicles for user: $userId")
            
            val url = "https://irftadijrzslfwwelphb.supabase.co/rest/v1/vehicles?user_id=eq.$userId"
            
            val request = okhttp3.Request.Builder()
                .url(url)
                .addHeader("Authorization", "Bearer ${BuildConfig.SUPABASE_ANON_KEY}")
                .addHeader("apikey", BuildConfig.SUPABASE_ANON_KEY)
                .addHeader("Accept", "application/json")
                .get()
                .build()
            
            httpClient.newCall(request).execute().use { response ->
                val responseBody = response.body?.string() ?: "[]"
                android.util.Log.d("VehicleRepository", "Response: $responseBody")
                
                if (response.isSuccessful) {
                    val vehicles = json.decodeFromString<List<Vehicle>>(responseBody)
                    android.util.Log.d("VehicleRepository", "Found ${vehicles.size} vehicles")
                    vehicles
                } else {
                    android.util.Log.e("VehicleRepository", "Error: ${response.code}")
                    emptyList()
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("VehicleRepository", "Error fetching vehicles: ${e.message}", e)
            emptyList()
        }
    }

    suspend fun createVehicle(patente: String, accessToken: String): Result<Vehicle> = withContext(Dispatchers.IO) {
        try {
            android.util.Log.d("VehicleRepository", "Creating vehicle with patente: $patente")
            
            val url = "https://irftadijrzslfwwelphb.supabase.co/functions/v1/create-vehicle"
            val requestBody = org.json.JSONObject().apply {
                put("plate_number", patente)
            }
            
            val body: RequestBody = requestBody.toString().toRequestBody("application/json".toMediaType())
            
            val request = Request.Builder()
                .url(url)
                .addHeader("Authorization", "Bearer $accessToken")
                .addHeader("Content-Type", "application/json")
                .post(body)
                .build()
            
            httpClient.newCall(request).execute().use { response ->
                val responseBody = response.body?.string() ?: ""
                android.util.Log.d("VehicleRepository", "Response code: ${response.code}")
                android.util.Log.d("VehicleRepository", "Response body: $responseBody")
                
                if (response.isSuccessful) {
                    // Parsear la respuesta con el wrapper
                    val apiResponse = json.decodeFromString<CreateVehicleResponse>(responseBody)
                    
                    if (apiResponse.success && apiResponse.data.isNotEmpty()) {
                        val vehicle = apiResponse.data.first()
                        android.util.Log.d("VehicleRepository", "Vehicle created successfully: ${vehicle.id}")
                        Result.success(vehicle)
                    } else {
                        val error = "API returned success=false or empty data"
                        android.util.Log.e("VehicleRepository", error)
                        Result.failure(Exception(error))
                    }
                } else {
                    val error = "Error creating vehicle: ${response.code} - $responseBody"
                    android.util.Log.e("VehicleRepository", error)
                    Result.failure(Exception(error))
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("VehicleRepository", "Error creating vehicle: ${e.message}", e)
            Result.failure(e)
        }
    }
}

