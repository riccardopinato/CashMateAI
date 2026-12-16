package com.example

import android.app.Activity
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.platform.WindowRecomposerPolicy
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer
import kotlinx.coroutines.Dispatchers
import android.content.Intent
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.core.view.descendants
import java.time.Duration
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/** Exercise MainActivity, the production screens, launcher and registry with a cancelled result. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class VaultActivityResultTest {
    // Drive only the visible Compose window. Espresso's global idling check
    // can time out while Robolectric hosts the separate password dialog.
    private fun advance() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))

    private fun find(view: View, matches: (SemanticsNode) -> Boolean): SemanticsNode {
        fun search(node: SemanticsNode): SemanticsNode? {
            if (matches(node)) return node
            return node.children.firstNotNullOfOrNull(::search)
        }
        repeat(50) {
            val roots = (view as ViewGroup).descendants.filterIsInstance<ViewRootForTest>()
            roots.firstNotNullOfOrNull { search(it.semanticsOwner.rootSemanticsNode) }?.let { return it }
            advance()
        }
        error("Compose control absent after 5 s of virtual time")
    }

    private fun click(view: View, label: String) {
        val item = find(view) { node ->
            node.config.contains(SemanticsActions.OnClick) &&
                node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true
        }
        assertFalse(label, item.config.contains(SemanticsProperties.Disabled))
        assertTrue(label, item.config[SemanticsActions.OnClick].action!!.invoke())
        advance()
    }

    private fun startRestore(activity: MainActivity): Int {
        click(activity.window.decorView, "Ripristina backup locale")
        val dialog = checkNotNull(ShadowDialog.getLatestDialog())
        assertTrue(dialog.isShowing)
        val view = checkNotNull(dialog.window).decorView
        val field = find(view) { it.config.contains(SemanticsActions.SetText) }
        assertTrue(field.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString("synthetic-vault")))
        advance()
        click(view, "Seleziona backup")
        val request = checkNotNull(shadowOf(activity).nextStartedActivityForResult)
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, request.intent.action)
        return request.requestCode
    }

    private fun cancel(activity: MainActivity, code: Int) {
        assertTrue(activity.activityResultRegistry.dispatchResult(code, Activity.RESULT_CANCELED, null))
        advance()
    }

    @OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
    @Test fun cancelAfterRecreationReachesSettingsAndReleasesThePicker() {
        // Keep splash delays on the same virtual clock as the Activity.
        WindowRecomposerPolicy.withFactory({ view ->
            view.createLifecycleAwareWindowRecomposer(Dispatchers.Main.immediate)
        }) { verifyRestorePicker() }
    }

    private fun verifyRestorePicker() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val old = controller.get()
            click(old.window.decorView, "Salta")
            click(old.window.decorView, "Continua sul dispositivo (offline)")
            click(old.window.decorView, "Impostazioni")
            val first = startRestore(old)
            controller.recreate()
            val fresh = controller.get()
            assertNotSame(old, fresh)
            // Reach Settings directly without dismissing onboarding again.
            // Another request must be blocked until the first callback arrives.
            click(fresh.window.decorView, "Ripristina backup locale")
            assertFalse(ShadowDialog.getLatestDialog()?.isShowing == true)
            cancel(fresh, first)
            cancel(fresh, startRestore(fresh))
        } finally {
            controller.pause().stop().destroy()
        }
    }
}
