# Sistema de Autenticación con Supabase

## 📋 Descripción

Se ha implementado un sistema completo de autenticación usando Supabase en la aplicación Android. El sistema incluye:

- ✅ Login con email y contraseña
- ✅ Registro de nuevos usuarios
- ✅ Gestión de sesiones persistentes
- ✅ Logout
- ✅ UI moderna y responsive

## 🚀 Características Implementadas

### 1. **LoginActivity**
- Pantalla de inicio de sesión con diseño moderno
- Validación de campos en tiempo real
- Soporte para login y registro en la misma pantalla
- Manejo de errores con mensajes claros
- Indicador de carga durante las operaciones

### 2. **SessionManager**
- Gestión centralizada de la autenticación
- Almacenamiento seguro de sesiones usando SharedPreferences
- Métodos para login, registro y logout
- Cliente de Supabase configurado automáticamente

### 3. **MainActivity**
- Verificación automática de autenticación al iniciar
- Redirección a LoginActivity si no está autenticado
- Menú con opción de logout
- Muestra el email del usuario en el toolbar

## 📱 Flujo de la Aplicación

1. **Al abrir la app**: Se muestra LoginActivity
2. **Si el usuario está autenticado**: Se redirige automáticamente a MainActivity
3. **Login**: El usuario ingresa email y contraseña
4. **Registro**: El usuario puede crear una cuenta nueva
5. **MainActivity**: Muestra la pantalla principal con opción de logout

## 🔧 Configuración

### Dependencias Agregadas

Las siguientes dependencias se agregaron al `build.gradle.kts`:

```kotlin
// Ktor (required for Supabase)
implementation("io.ktor:ktor-client-android:2.3.12")
implementation("io.ktor:ktor-client-core:2.3.12")
implementation("io.ktor:ktor-client-okhttp:2.3.12")
implementation("io.ktor:ktor-client-content-negotiation:2.3.12")
implementation("io.ktor:ktor-serialization-kotlinx-json:2.3.12")

// Supabase SDK - versión actualizada
implementation(platform("io.github.jan-tennert.supabase:bom:2.5.1"))
implementation("io.github.jan-tennert.supabase:gotrue-kt")
implementation("io.github.jan-tennert.supabase:postgrest-kt")
implementation("io.github.jan-tennert.supabase:storage-kt")
implementation("io.github.jan-tennert.supabase:realtime-kt")
```

### Credenciales de Supabase

Las credenciales ya están configuradas en `build.gradle.kts`:

```kotlin
buildConfigField("String", "SUPABASE_URL", "\"https://irftadijrzslfwwelphb.supabase.co\"")
buildConfigField("String", "SUPABASE_ANON_KEY", "\"...\"")
```

## 📝 Uso

### Para Usuarios

1. **Primera vez**: Al abrir la app, verás la pantalla de login
2. **Crear cuenta**: Toca "Crear Cuenta" e ingresa tu email y contraseña
3. **Verificar email**: Revisa tu correo para verificar tu cuenta (si está habilitado en Supabase)
4. **Iniciar sesión**: Usa tu email y contraseña para ingresar
5. **Cerrar sesión**: Toca el ícono de logout en el menú superior

### Para Desarrolladores

#### Verificar si un usuario está autenticado:

```kotlin
if (SessionManager.isLoggedIn(context)) {
    // Usuario autenticado
}
```

#### Obtener el email del usuario:

```kotlin
val email = SessionManager.getUserEmail(context)
```

#### Obtener el cliente de Supabase:

```kotlin
val client = SessionManager.getSupabaseClient()
```

#### Cerrar sesión:

```kotlin
lifecycleScope.launch {
    val result = SessionManager.logout()
    if (result.isSuccess) {
        SessionManager.clearSession(context)
        // Redirigir a LoginActivity
    }
}
```

## 🎨 Personalización

### Cambiar colores del tema

Los colores principales están definidos en los layouts:
- Color primario: `#1A237E` (azul oscuro)
- Color de fondo: `#F5F7FA` (gris claro)
- Color de error: `#D32F2F` (rojo)

### Modificar validaciones

Edita el método `validateInputs()` en `LoginActivity.kt`:

```kotlin
private fun validateInputs(email: String, password: String): Boolean {
    // Agregar tus validaciones personalizadas
}
```

## 🔒 Seguridad

- Las contraseñas se envían de forma segura a Supabase
- Las sesiones se almacenan localmente en SharedPreferences
- El token de acceso se guarda de forma segura
- Al cerrar sesión, todos los datos se eliminan

## 🐛 Solución de Problemas

### Error: "No se pudo obtener la sesión"
- Verifica que las credenciales de Supabase sean correctas
- Asegúrate de que el usuario esté registrado en Supabase

### Error: "Invalid login credentials"
- Verifica que el email y contraseña sean correctos
- Si acabas de crear la cuenta, verifica tu email

### La app no inicia
- Sincroniza el proyecto con Gradle
- Limpia y reconstruye el proyecto (Build > Clean Project > Rebuild Project)

## 📚 Archivos Modificados/Creados

### Nuevos Archivos:
- `LoginActivity.kt` - Actividad de login/registro
- `SessionManager.kt` - Gestor de sesiones
- `activity_login.xml` - Layout de login
- `main_menu.xml` - Menú con opción de logout
- `error_background.xml` - Fondo para mensajes de error

### Archivos Modificados:
- `MainActivity.kt` - Agregada verificación de autenticación y logout
- `AndroidManifest.xml` - LoginActivity configurada como LAUNCHER
- `build.gradle.kts` - Agregadas dependencias de Supabase

## 🎯 Próximos Pasos (Opcional)

- [ ] Agregar autenticación con Google
- [ ] Agregar autenticación con Facebook
- [ ] Implementar recuperación de contraseña
- [ ] Agregar biometría (huella digital/Face ID)
- [ ] Implementar "Recordarme" con sesión persistente
- [ ] Agregar verificación de email obligatoria

## 📞 Soporte

Si tienes problemas con la autenticación, verifica:
1. La conexión a internet
2. Las credenciales de Supabase en `build.gradle.kts`
3. La configuración de autenticación en el panel de Supabase
4. Los logs de la aplicación en Logcat

---

**Versión**: 1.0  
**Fecha**: 2024  
**Autor**: Sistema de Autenticación Supabase

