package com.splitwiseclone

import android.app.KeyguardManager
import android.hardware.biometrics.BiometricManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.google.firebase.FirebaseApp
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowBiometricManager

/** The real app with app lock turned on, on a phone that has a screen lock. */
@RunWith(RobolectricTestRunner::class)
// Like the other tests with the real engine: it can only be loaded once, and they are skipped without it.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = SplitwiseApp::class)
class AppLockTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<SplitwiseApp>()
    private val lock get() = app.container.appLockManager
    private val friendsTab get() = compose.onNode(hasText("Friends") and hasClickAction())

    @Before
    fun setUp() {
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setIsDeviceSecure(true)
        Shadow.extract<ShadowBiometricManager>(app.getSystemService(BiometricManager::class.java)).setCanAuthenticate(true)
        if (!WorkManager.isInitialized()) WorkManager.initialize(app, Configuration.Builder().build())
        runBlocking { lock.setAppLockEnabled(true) }
        lock.isUnlocked = false
    }

    /** Every test starts the app anew, and Firebase does not expect that. */
    @After
    fun tearDown() = FirebaseApp.clearInstancesForTest()

    private fun assertLocked() {
        compose.onNodeWithText("Unlock").assertIsDisplayed()
        friendsTab.assertDoesNotExist()
    }

    /** What the phone's own prompt does once it knows who it is. */
    private fun unlock() {
        lock.isUnlocked = true
        compose.waitForIdle()
    }

    private fun ActivityScenario<*>.leaveAndComeBack() {
        moveToState(Lifecycle.State.CREATED)
        moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
    }

    @Test
    fun `leaving the app locks it, and unlocking goes back to the same page`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            assertLocked()
            unlock()
            friendsTab.performClick().assertIsSelected()

            scenario.leaveAndComeBack()
            assertLocked()
            unlock()
            friendsTab.assertIsSelected()
        }
    }

    @Test
    fun `turning the phone does not lock the app`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            unlock()
            scenario.recreate()
            compose.waitForIdle()
            friendsTab.assertIsDisplayed()
        }
    }

    @Test
    fun `turning the lock on does not shut out whoever does it, and saving it again lets nobody in`() {
        runBlocking { lock.setAppLockEnabled(false) }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            runBlocking { lock.setAppLockEnabled(true) }
            compose.waitForIdle()
            friendsTab.assertIsDisplayed()

            scenario.leaveAndComeBack()
            runBlocking { lock.setAppLockEnabled(true) }
            compose.waitForIdle()
            assertLocked()
        }
    }
}
