package com.example

import android.app.Activity
import android.content.Intent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.AnnotatedString
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Real Activity, navigation, Compose launchers and registry. Only the picker result is synthetic. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class VaultActivityResultTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun startRestore(): Int {
        ui.onNodeWithText("Ripristina backup locale").performScrollTo().performClick()
        // Exercise the real password field without opening a virtual keyboard
        // or waiting for the focused cursor to become idle under Robolectric.
        ui.onNode(hasSetTextAction()).performSemanticsAction(SemanticsActions.SetText) { setText ->
            assertTrue(setText(AnnotatedString("synthetic-vault")))
        }
        ui.onNodeWithText("Seleziona backup").assertIsEnabled().performClick()
        val activity = ui.activity
        return ui.runOnIdle {
            val request = checkNotNull(shadowOf(activity).nextStartedActivityForResult)
            assertEquals(Intent.ACTION_OPEN_DOCUMENT, request.intent.action)
            request.requestCode
        }
    }

    private fun cancel(requestCode: Int) {
        ui.activityRule.scenario.onActivity { activity ->
            assertTrue(activity.activityResultRegistry.dispatchResult(
                requestCode, Activity.RESULT_CANCELED, null
            ))
        }
        ui.waitForIdle()
    }

    @Test fun cancelAfterRecreationReachesSettingsAndReleasesThePicker() {
        ui.mainClock.advanceTimeBy(3_000)
        ui.onNodeWithText("Salta").performClick()
        ui.onNodeWithTag("offline_login_button").performClick()
        ui.onNodeWithText("Impostazioni").performClick()
        val first = startRestore()
        val old = ui.activity
        ui.activityRule.scenario.recreate()
        assertNotSame(old, ui.activity)
        // The restored request must block another launch until its own result.
        ui.onNodeWithText("Ripristina backup locale").performScrollTo().performClick()
        ui.onNodeWithText("Seleziona backup").assertDoesNotExist()

        // Dispatch using the code actually issued before recreation. A pending
        // result alone is not success: the Settings callback must clear busy.
        cancel(first)
        ui.onNodeWithText("Salta").assertDoesNotExist()
        ui.onNodeWithText("Ripristina backup locale").assertExists()
        cancel(startRestore())
    }
}
