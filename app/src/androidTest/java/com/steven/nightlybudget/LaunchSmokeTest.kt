package com.steven.nightlybudget

import android.Manifest
import android.os.Build
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The one check that only a phone can make: the app actually starts, the activity reaches the screen
 * and Compose draws. Everything else in this project is verified on the JVM, which cannot tell a
 * crashed launch from a working one.
 *
 * Run it against the phone with the app installed: `./gradlew connectedDebugAndroidTest`.
 */
@RunWith(AndroidJUnit4::class)
class LaunchSmokeTest {

    companion object {
        @BeforeClass
        @JvmStatic
        fun grantNotificationPermissionBeforeLaunch() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(
                    "com.steven.nightlybudget",
                    Manifest.permission.POST_NOTIFICATIONS,
                )
            }
        }
    }

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun theAppOpensAndDrawsItsScreen() {
        compose.waitForIdle()
        compose.onRoot().assertIsDisplayed()
    }
}
