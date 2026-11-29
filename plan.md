# Plan de Implementación: Corregir crash al pulsar Respaldar / Restaurar en Google Drive

## Descripción del Problema y Causa Raíz

Al pulsar cualquiera de los dos botones de la sección **Respaldo en Google Drive** en `app/src/main/java/com/example/money_saver_android/ui/SettingsView.kt` (*"Respaldar en Google Drive"* o *"Restaurar desde Google Drive"*), la aplicación se cierra abruptamente.

### Diagnóstico Técnico

En el commit de seguridad (`300e951`), `MainActivity.kt` cambió su clase base de `ComponentActivity` a `FragmentActivity` para poder usar `BiometricPrompt` (`androidx.biometric:biometric:1.1.0`).

Al inspeccionar las dependencias resueltas en `app/build/outputs/logs/manifest-merger-debug-report.txt`:
- `androidx.activity:activity-compose` resuelve **`androidx.activity:activity:1.8.2`**
- `androidx.biometric:biometric:1.1.0` arrastra transitivamente **`androidx.fragment:fragment:1.2.5`** (el proyecto no declara `androidx.fragment` explícitamente)

```mermaid
flowchart TD
    A["Usuario pulsa 'Respaldar' o 'Restaurar' en SettingsView"] --> B["MainActivity lanza createBackupLauncher / openBackupLauncher"]
    B --> C["ActivityResultRegistry (androidx.activity:1.8.2) genera requestCode >= 65536 (bit 16+ activo)"]
    C --> D["ActivityCompat.startActivityForResult llama a FragmentActivity.startActivityForResult"]
    D --> E["FragmentActivity (androidx.fragment:1.2.5) ejecuta checkForValidRequestCode(requestCode)"]
    E --> F["CRASH: IllegalArgumentException('Can only use lower 16 bits for requestCode')"]
```

Esta incompatibilidad entre `androidx.fragment < 1.3.0` y `androidx.activity >= 1.2.0` causa tres problemas críticos:
1. **Crash inmediato al abrir el selector de respaldo (`CreateDocument`)**: `FragmentActivity` (`1.2.5`) rechaza el `requestCode >= 65536` generado por `ActivityResultRegistry` (`1.8.2`).
2. **Crash inmediato al abrir el selector de restauración (`OpenDocument`)**: mismo fallo en `startActivityForResult`.
3. **Crash al solicitar permiso de notificaciones (`POST_NOTIFICATIONS`) en Android 13+** tras completar un respaldo (`requestNotificationPermissionLauncher.launch(...)` falla en `validateRequestPermissionsRequestCode`), además de que `FragmentActivity.onActivityResult` en `1.2.5` interceptaba códigos `>= 65536` como resultados de fragmentos en lugar de delegarlos a `ActivityResultRegistry`.

Adicionalmente, en `MainActivity.kt`, las llamadas `.launch(...)` no capturan `ActivityNotFoundException`, por lo que en dispositivos sin proveedor de documentos (`DocumentsUI`) la app cerraría inesperadamente y dejaría activa la supresión de `AppLockController`.

---

## Cambios Propuestos

### 1. Dependencias Gradle

Actualizar explícitamente `androidx.fragment` a `1.8.5` (compatible con `androidx.activity:1.8.2`, `androidx.core:1.13.1`, `androidx.lifecycle:2.8.3`, `androidx.biometric:1.1.0` y `compileSdk = 35`), eliminando la restricción heredada de 16 bits en `FragmentActivity` y garantizando la correcta delegación de `ActivityResultRegistry`.

#### [MODIFY] `gradle/libs.versions.toml`
Agregar la versión y librería de `androidx-fragment-ktx`:
```toml
[versions]
# ...
fragmentKtx = "1.8.5"

[libraries]
androidx-fragment-ktx = { group = "androidx.fragment", name = "fragment-ktx", version.ref = "fragmentKtx" }
```

#### [MODIFY] `app/build.gradle.kts`
Declarar la dependencia en el bloque `dependencies`:
```kotlin
implementation(libs.androidx.fragment.ktx)
```

---

### 2. Manejo defensivo de lanzamiento de pickers y permisos

Asegurar que si el dispositivo no tiene una app compatible con `ACTION_CREATE_DOCUMENT` / `ACTION_OPEN_DOCUMENT` (`ActivityNotFoundException`), la app no haga crash, libere `appLockController.clearBackgroundLockSuppression()` y muestre el estado de error correspondiente en la UI.

#### [MODIFY] `app/src/main/java/com/example/money_saver_android/viewmodel/SettingsViewModel.kt`
Agregar dos métodos simples para reportar fallos al lanzar el selector del sistema sin sobreescribir operaciones en curso:
```kotlin
fun onBackupLaunchFailed() {
    if (_uiState.value.backupStatus == BackupStatus.IN_PROGRESS) return
    _uiState.update { it.copy(backupStatus = BackupStatus.ERROR) }
}

fun onRestoreLaunchFailed() {
    if (_uiState.value.restoreStatus == RestoreStatus.READING ||
        _uiState.value.restoreStatus == RestoreStatus.RESTORING
    ) return
    _uiState.update { it.copy(restoreStatus = RestoreStatus.ERROR) }
}
```

#### [MODIFY] `app/src/main/java/com/example/money_saver_android/MainActivity.kt`
Extraer el lanzamiento de ambos pickers y del permiso de notificaciones con captura de `ActivityNotFoundException` y limpieza de `appLockController`:
```kotlin
private fun launchCreateBackupPicker() {
    settingsViewModel.clearBackupStatus()
    appLockController.suppressNextBackgroundLock()
    try {
        createBackupLauncher.launch(BackupUseCase.BACKUP_FILE_NAME)
    } catch (_: ActivityNotFoundException) {
        appLockController.clearBackgroundLockSuppression()
        settingsViewModel.onBackupLaunchFailed()
    }
}

private fun launchRestoreBackupPicker() {
    settingsViewModel.clearRestoreStatus()
    appLockController.suppressNextBackgroundLock()
    try {
        openBackupLauncher.launch(arrayOf("application/json", "application/octet-stream", "*/*"))
    } catch (_: ActivityNotFoundException) {
        appLockController.clearBackgroundLockSuppression()
        settingsViewModel.onRestoreLaunchFailed()
    }
}
```
Y en `requestNotificationPermissionIfNeeded()`:
```kotlin
try {
    requestNotificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
} catch (_: ActivityNotFoundException) {
    appLockController.clearBackgroundLockSuppression()
}
```

---

### 3. Pruebas de Regresión en `MainActivity`

Los tests anteriores de respaldo usaban `ComponentActivity` con lambdas simuladas, por lo que no detectaron el fallo al migrar `MainActivity` a `FragmentActivity`.

#### [NEW] `app/src/test/java/com/example/money_saver_android/ui/MainActivityBackupLauncherTest.kt`
Crear una suite Robolectric ejecutada directamente sobre `MainActivity` (que hereda de `FragmentActivity`) para verificar:
1. Lanzar `createBackupLauncher` desde `MainActivity` no arroja `IllegalArgumentException` y dispara un `Intent` con acción `Intent.ACTION_CREATE_DOCUMENT`, tipo `"application/json"` y título `"money_saver_backup"`.
2. Lanzar `openBackupLauncher` desde `MainActivity` no arroja `IllegalArgumentException` y dispara un `Intent` con acción `Intent.ACTION_OPEN_DOCUMENT` y `EXTRA_MIME_TYPES` esperados.
3. Lanzar `requestNotificationPermissionLauncher` desde `MainActivity` no arroja `IllegalArgumentException`.
4. Si no hay manejador para el `Intent` (`ActivityNotFoundException`), la app no crashea, limpia `appLockController.isBackgroundLockSuppressed()` y actualiza `backupStatus = ERROR` / `restoreStatus = ERROR`.

---

## Plan de Verificación

### Pruebas Automatizadas
1. Ejecutar la nueva suite de regresión sobre `MainActivity`:
   ```bash
   ./gradlew :app:testDebugUnitTest --tests "com.example.money_saver_android.ui.MainActivityBackupLauncherTest"
   ```
2. Ejecutar las suites existentes de seguridad y respaldo para asegurar compatibilidad con `BiometricPrompt` y `AppLockController`:
   ```bash
   ./gradlew :app:testDebugUnitTest --tests "com.example.money_saver_android.adversarial.AppLockSecurityAdversarialTest" --tests "com.example.money_saver_android.adversarial.BackupAndRestoreAdversarialTest" --tests "com.example.money_saver_android.ui.SettingsViewTest" --tests "com.example.money_saver_android.viewmodel.SettingsViewModelTest"
   ```
3. Compilar la APK de debug y verificar en `app/build/outputs/logs/manifest-merger-debug-report.txt` que `androidx.fragment:fragment` resuelve a `1.8.5` (y no `1.2.5`):
   ```bash
   ./gradlew :app:assembleDebug :app:testDebugUnitTest
   ```

### Verificación Manual
1. Instalar la app en el dispositivo/emulador y navegar a la pestaña de **Ajustes**.
2. Presionar **"Respaldar en Google Drive"** y confirmar que se abre el selector del sistema (Google Drive / Archivos) sin cerrar la app, y que al guardar aparece *"Respaldo guardado correctamente"* y se actualiza la fecha del último respaldo.
3. Presionar **"Restaurar desde Google Drive"**, seleccionar el archivo respaldado y confirmar que aparece el diálogo de confirmación sin cerrar la app.
4. (Opcional) Activar **Protección de acceso** en Ajustes y repetir pasos 2 y 3 para confirmar que tanto el desbloqueo biométrico/PIN como el retorno desde el selector funcionan correctamente.
