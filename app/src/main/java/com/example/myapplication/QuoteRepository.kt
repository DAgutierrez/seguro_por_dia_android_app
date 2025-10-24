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

object QuoteRepository {
    private val httpClient = OkHttpClient()
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun getLastQuote(): Quote? = withContext(Dispatchers.IO) {
        try {
            android.util.Log.d("QuoteRepository", "Fetching last quote...")

            // Get the current user's access token
            val accessToken = SessionManager.getCurrentAccessToken()
            if (accessToken == null) {
                android.util.Log.e("QuoteRepository", "No access token found - user not authenticated")
                return@withContext null
            }

            val url = "https://irftadijrzslfwwelphb.supabase.co/functions/v1/get-last-quote"

            val request = okhttp3.Request.Builder()
                .url(url)
                .addHeader("Authorization", "Bearer $accessToken")
                .addHeader("apikey", BuildConfig.SUPABASE_ANON_KEY)
                .addHeader("Accept", "application/json")
                .addHeader("Content-Type", "application/json")
                .post("{}".toRequestBody("application/json".toMediaType()))
                .build()

            httpClient.newCall(request).execute().use { response ->
                val responseBody = response.body?.string() ?: "{}"
                android.util.Log.d("QuoteRepository", "Response: $responseBody")

                if (response.isSuccessful) {
                    val quoteResponse = json.decodeFromString<QuoteResponse>(responseBody)
                    android.util.Log.d("QuoteRepository", "Quote found: ${quoteResponse.quote != null}")
                    quoteResponse.quote
                } else {
                    android.util.Log.e("QuoteRepository", "Error: ${response.code}")
                    null
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("QuoteRepository", "Error fetching quote: ${e.message}", e)
            null
        }
    }
}
