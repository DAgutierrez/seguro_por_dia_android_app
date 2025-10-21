package com.example.myapplication

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.decodeFromString
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody

object PeopleRepository {
    private val httpClient = OkHttpClient()
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun getPeopleByUserId(userId: String): People? = withContext(Dispatchers.IO) {
        try {
            android.util.Log.d("PeopleRepository", "Fetching people for user: $userId")

            val url = "${BuildConfig.SUPABASE_URL.trimEnd('/')}/rest/v1/peoples?user_id=eq.$userId"

            val request = okhttp3.Request.Builder()
                .url(url)
                .addHeader("Authorization", "Bearer ${BuildConfig.SUPABASE_ANON_KEY}")
                .addHeader("apikey", BuildConfig.SUPABASE_ANON_KEY)
                .addHeader("Accept", "application/json")
                .get()
                .build()

            httpClient.newCall(request).execute().use { response ->
                val responseBody = response.body?.string() ?: "[]"
                android.util.Log.d("PeopleRepository", "Response: $responseBody")

                if (response.isSuccessful) {
                    val peopleList = json.decodeFromString<List<People>>(responseBody)
                    android.util.Log.d("PeopleRepository", "Found ${peopleList.size} people records")
                    peopleList.firstOrNull()
                } else {
                    android.util.Log.e("PeopleRepository", "Error: ${response.code}")
                    null
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("PeopleRepository", "Error fetching people: ${e.message}", e)
            null
        }
    }

    suspend fun createPeople(people: People): Result<People> = withContext(Dispatchers.IO) {
        try {
            android.util.Log.d("PeopleRepository", "Creating people for user: ${people.userId}")

            val url = "${BuildConfig.SUPABASE_URL.trimEnd('/')}/rest/v1/peoples"

            val requestBody = org.json.JSONObject().apply {
                put("user_id", people.userId)
                put("first_name", people.firstName)
                
                // Solo agregar campos que no estén vacíos
                if (!people.lastName.isNullOrEmpty()) {
                    put("last_name", people.lastName)
                }
                if (!people.rut.isNullOrEmpty()) {
                    put("rut", people.rut)
                }
                if (!people.email.isNullOrEmpty()) {
                    put("email", people.email)
                }
                if (!people.phone.isNullOrEmpty()) {
                    put("phone", people.phone)
                }
                if (!people.birthDate.isNullOrEmpty()) {
                    put("birth_date", people.birthDate)
                }
                if (!people.gender.isNullOrEmpty()) {
                    put("gender", people.gender)
                }
            }

            val body: RequestBody = requestBody.toString().toRequestBody("application/json".toMediaType())

            val request = Request.Builder()
                .url(url)
                .addHeader("Authorization", "Bearer ${BuildConfig.SUPABASE_ANON_KEY}")
                .addHeader("apikey", BuildConfig.SUPABASE_ANON_KEY)
                .addHeader("Content-Type", "application/json")
                .addHeader("Prefer", "return=representation")
                .post(body)
                .build()

            httpClient.newCall(request).execute().use { response ->
                val responseBody = response.body?.string() ?: ""
                android.util.Log.d("PeopleRepository", "Response code: ${response.code}")
                android.util.Log.d("PeopleRepository", "Response body: $responseBody")

                if (response.isSuccessful) {
                    val peopleList = json.decodeFromString<List<People>>(responseBody)
                    if (peopleList.isNotEmpty()) {
                        val createdPeople = peopleList.first()
                        android.util.Log.d("PeopleRepository", "People created successfully: ${createdPeople.id}")
                        Result.success(createdPeople)
                    } else {
                        android.util.Log.e("PeopleRepository", "No people returned in response")
                        Result.failure(IllegalStateException("No people returned in response"))
                    }
                } else {
                    val error = "Error creating people: ${response.code} - $responseBody"
                    android.util.Log.e("PeopleRepository", error)
                    Result.failure(IllegalStateException(error))
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("PeopleRepository", "Error creating people: ${e.message}", e)
            Result.failure(e)
        }
    }
}
