package com.example.money_saver_android.ui

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.RoomDatabase
import com.example.money_saver_android.MainActivity
import com.example.money_saver_android.domain.usecase.BackupUseCase
import com.example.money_saver_android.security.AppLockController
import com.example.money_saver_android.viewmodel.BackupStatus
import com.example.money_saver_android.viewmodel.RestoreStatus
import com.example.money_saver_android.viewmodel.SettingsViewModel
import kotlinx.coroutines.cancel
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MainActivityBackupLauncherTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun launchCreateBackupPicker_startsCreateDocumentAndDeliversResultWithoutCrash() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).create().start()
        try {
            val activity = controller.get()
            val shadowActivity = shadowOf(activity)
            val settingsViewModel = readLazyField<SettingsViewModel>(activity, "settingsViewModel")
            val appLockController = readLazyField<AppLockController>(activity, "appLockController")

            activity.launchCreateBackupPicker()

            val started = shadowActivity.nextStartedActivityForResult
            assertNotNull("CreateDocument intent should be launched", started)
            assertEquals(Intent.ACTION_CREATE_DOCUMENT, started.intent.action)
            assertEquals("application/json", started.intent.type)
            assertEquals(BackupUseCase.BACKUP_FILE_NAME, started.intent.getStringExtra(Intent.EXTRA_TITLE))
            assertTrue(
                "ActivityResultRegistry requestCode should use upper 16 bits without FragmentActivity crash",
                (started.requestCode and 0xffff0000.toInt()) != 0
            )

            shadowActivity.receiveResult(started.intent, Activity.RESULT_CANCELED, null)

            assertEquals(BackupStatus.CANCELLED, settingsViewModel.uiState.value.backupStatus)
            assertFalse(appLockController.isBackgroundLockSuppressed())
        } finally {
            cleanupActivity(controller)
        }
    }

    @Test
    fun launchRestoreBackupPicker_startsOpenDocumentAndDeliversResultWithoutCrash() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).create().start()
        try {
            val activity = controller.get()
            val shadowActivity = shadowOf(activity)
            val settingsViewModel = readLazyField<SettingsViewModel>(activity, "settingsViewModel")
            val appLockController = readLazyField<AppLockController>(activity, "appLockController")

            activity.launchRestoreBackupPicker()

            val started = shadowActivity.nextStartedActivityForResult
            assertNotNull("OpenDocument intent should be launched", started)
            assertEquals(Intent.ACTION_OPEN_DOCUMENT, started.intent.action)
            assertArrayEquals(
                arrayOf("application/json", "application/octet-stream", "*/*"),
                started.intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)
            )
            assertTrue(
                "ActivityResultRegistry requestCode should use upper 16 bits without FragmentActivity crash",
                (started.requestCode and 0xffff0000.toInt()) != 0
            )

            shadowActivity.receiveResult(started.intent, Activity.RESULT_CANCELED, null)

            assertEquals(RestoreStatus.CANCELLED, settingsViewModel.uiState.value.restoreStatus)
            assertFalse(appLockController.isBackgroundLockSuppressed())
        } finally {
            cleanupActivity(controller)
        }
    }

    @Test
    fun requestNotificationPermissionIfNeeded_launchesPermissionContractWithoutCrash() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).create().start()
        try {
            val activity = controller.get()
            val shadowActivity = shadowOf(activity)
            val appLockController = readLazyField<AppLockController>(activity, "appLockController")

            activity.requestNotificationPermissionIfNeeded()

            val requested = shadowActivity.lastRequestedPermission
            assertNotNull("Notification permission request should be launched on API 33+", requested)
            assertArrayEquals(
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                requested.requestedPermissions
            )
            assertTrue(
                "ActivityResultRegistry requestCode should use upper 16 bits without FragmentActivity crash",
                (requested.requestCode and 0xffff0000.toInt()) != 0
            )

            activity.onRequestPermissionsResult(
                requested.requestCode,
                requested.requestedPermissions,
                intArrayOf(PackageManager.PERMISSION_DENIED)
            )
            assertFalse(appLockController.isBackgroundLockSuppressed())
        } finally {
            cleanupActivity(controller)
        }
    }

    @Test
    fun launchCreateBackupPicker_whenActivityNotFound_clearsSuppressionAndSetsError() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).create().start()
        try {
            val activity = controller.get()
            val settingsViewModel = readLazyField<SettingsViewModel>(activity, "settingsViewModel")
            val appLockController = readLazyField<AppLockController>(activity, "appLockController")

            replaceField(
                activity,
                "createBackupLauncher",
                throwingLauncher<String>(ActivityResultContracts.CreateDocument("application/json"))
            )

            activity.launchCreateBackupPicker()

            assertEquals(BackupStatus.ERROR, settingsViewModel.uiState.value.backupStatus)
            assertFalse(appLockController.isBackgroundLockSuppressed())
        } finally {
            cleanupActivity(controller)
        }
    }

    @Test
    fun launchRestoreBackupPicker_whenActivityNotFound_clearsSuppressionAndSetsError() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).create().start()
        try {
            val activity = controller.get()
            val settingsViewModel = readLazyField<SettingsViewModel>(activity, "settingsViewModel")
            val appLockController = readLazyField<AppLockController>(activity, "appLockController")

            replaceField(
                activity,
                "openBackupLauncher",
                throwingLauncher<Array<String>>(ActivityResultContracts.OpenDocument())
            )

            activity.launchRestoreBackupPicker()

            assertEquals(RestoreStatus.ERROR, settingsViewModel.uiState.value.restoreStatus)
            assertFalse(appLockController.isBackgroundLockSuppressed())
        } finally {
            cleanupActivity(controller)
        }
    }

    private fun cleanupActivity(controller: ActivityController<MainActivity>) {
        val activity = controller.get()
        listOf(
            "periodViewModel",
            "settingsViewModel",
            "viewModel",
            "savingsViewModel",
            "loansViewModel",
            "incomeViewModel"
        ).forEach { name ->
            readInitializedLazyField<ViewModel>(activity, name)?.viewModelScope?.cancel()
        }
        listOf(
            "configDatabase",
            "database",
            "budgetDatabase",
            "savingsDatabase",
            "loansDatabase"
        ).forEach { name ->
            readInitializedLazyField<RoomDatabase>(activity, name)?.close()
        }
        controller.stop().destroy()
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> readInitializedLazyField(activity: MainActivity, propertyName: String): T? {
        val delegateField = MainActivity::class.java.getDeclaredField("${propertyName}\$delegate")
        delegateField.isAccessible = true
        val lazy = delegateField.get(activity) as Lazy<T>
        return if (lazy.isInitialized()) lazy.value else null
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> readLazyField(activity: MainActivity, propertyName: String): T {
        val delegateField = MainActivity::class.java.getDeclaredField("${propertyName}\$delegate")
        delegateField.isAccessible = true
        val lazy = delegateField.get(activity) as Lazy<T>
        return lazy.value
    }

    private fun replaceField(activity: MainActivity, fieldName: String, value: Any) {
        val field = MainActivity::class.java.getDeclaredField(fieldName)
        field.isAccessible = true
        field.set(activity, value)
    }

    private fun <I> throwingLauncher(contract: ActivityResultContract<I, *>): ActivityResultLauncher<I> {
        return object : ActivityResultLauncher<I>() {
            override fun launch(input: I, options: ActivityOptionsCompat?) {
                throw ActivityNotFoundException("No document provider available")
            }

            override fun unregister() = Unit

            override fun getContract(): ActivityResultContract<I, *> = contract
        }
    }
}
