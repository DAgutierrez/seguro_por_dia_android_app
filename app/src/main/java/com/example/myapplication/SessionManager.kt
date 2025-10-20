package com.example.myapplication

import android.content.Context
import android.content.SharedPreferences
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.gotrue.Auth
import io.github.jan.supabase.gotrue.auth
import io.github.jan.supabase.gotrue.providers.builtin.Email
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.storage.Storage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object SessionManager {
    private const val PREFS_NAME = "user_session"
    private const val KEY_IS_LOGGED_IN = "is_logged_in"
    private const val KEY_USER_EMAIL = "user_email"
    private const val KEY_ACCESS_TOKEN = "access_token"
    
    private var supabaseClient: SupabaseClient? = null
    
    fun getSupabaseClient(): SupabaseClient {
        if (supabaseClient == null) {
            android.util.Log.d("SessionManager", "Creating Supabase client")
            android.util.Log.d("SessionManager", "URL: ${BuildConfig.SUPABASE_URL}")
            supabaseClient = createSupabaseClient(
                supabaseUrl = BuildConfig.SUPABASE_URL,
                supabaseKey = BuildConfig.SUPABASE_ANON_KEY
            ) {
                install(Auth) {
                    // Configurar para persistir sesiones
                    autoLoadFromStorage = true
                }
                install(Postgrest)
                install(Storage)
            }
            android.util.Log.d("SessionManager", "Supabase client created successfully")
        }
        return supabaseClient!!
    }
    
    fun saveSession(context: Context, email: String, accessToken: String) {
        val prefs: SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val editor = prefs.edit()
        editor.putBoolean(KEY_IS_LOGGED_IN, true)
        editor.putString(KEY_USER_EMAIL, email)
        editor.putString(KEY_ACCESS_TOKEN, accessToken)
        editor.apply()
    }
    
    fun clearSession(context: Context) {
        val prefs: SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val editor = prefs.edit()
        editor.clear()
        editor.apply()
    }
    
    fun isLoggedIn(context: Context): Boolean {
        val prefs: SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_IS_LOGGED_IN, false)
    }
    
    fun getUserEmail(context: Context): String? {
        val prefs: SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_USER_EMAIL, null)
    }
    
    fun getAccessToken(context: Context): String? {
        val prefs: SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_ACCESS_TOKEN, null)
    }
    
    fun getCurrentUserId(): String? {
        val session = supabaseClient?.auth?.currentSessionOrNull()
        val userId = session?.user?.id
        android.util.Log.d("SessionManager", "Current user ID: $userId")
        android.util.Log.d("SessionManager", "Session exists: ${session != null}")
        return userId
    }
    
    fun getCurrentAccessToken(): String? {
        val session = supabaseClient?.auth?.currentSessionOrNull()
        val token = session?.accessToken
        android.util.Log.d("SessionManager", "Current access token: ${token?.take(20)}...")
        return token
    }
    
    suspend fun login(email: String, password: String): Result<Unit> = withContext(Dispatchers.Main) {
        try {
            android.util.Log.d("SessionManager", "Attempting login for email: $email")
            val client = getSupabaseClient()
            
            client.auth.signInWith(Email) {
                this.email = email
                this.password = password
            }
            
            android.util.Log.d("SessionManager", "Login completed")
            
            // La sesión se guarda automáticamente en el cliente
            val session = client.auth.currentSessionOrNull()
            android.util.Log.d("SessionManager", "Session: ${if (session != null) "Found" else "Not found"}")
            
            if (session != null) {
                android.util.Log.d("SessionManager", "Login successful")
                Result.success(Unit)
            } else {
                android.util.Log.e("SessionManager", "No session found after login")
                Result.failure(Exception("No se pudo obtener la sesión"))
            }
        } catch (e: Exception) {
            android.util.Log.e("SessionManager", "Login error: ${e.message}", e)
            Result.failure(e)
        }
    }
    
    suspend fun signUp(email: String, password: String): Result<Unit> = withContext(Dispatchers.Main) {
        try {
            android.util.Log.d("SessionManager", "Attempting signup for email: $email")
            val client = getSupabaseClient()
            
            client.auth.signUpWith(Email) {
                this.email = email
                this.password = password
            }
            
            android.util.Log.d("SessionManager", "Signup completed")
            android.util.Log.d("SessionManager", "Signup successful for: $email")
            Result.success(Unit)
        } catch (e: Exception) {
            android.util.Log.e("SessionManager", "Signup error: ${e.message}", e)
            Result.failure(e)
        }
    }
    
    suspend fun logout(): Result<Unit> = withContext(Dispatchers.Main) {
        try {
            val client = getSupabaseClient()
            client.auth.signOut()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}

