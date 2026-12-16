package com.example

import androidx.activity.ComponentActivity
import androidx.lifecycle.ViewModelProvider
import com.example.data.local.VaultExport
import com.example.ui.screens.VaultPickerState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class VaultPickerTest {
    @Test fun recreationRetainsSnapshotAndConsumesItExactlyOnce() = runBlocking {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val state = ViewModelProvider(controller.get())[VaultPickerState::class.java]
            assertTrue(state.begin())
            VaultExport.prepare("synthetic-vault".toCharArray(), { byteArrayOf(5) }, state::awaitExport)
            controller.recreate()
            val restored = ViewModelProvider(controller.get())[VaultPickerState::class.java]
            assertSame(state, restored)
            assertFalse(restored.begin())
            assertNotNull(restored.takeExport(cancelled = false))
            assertNull(restored.takeExport(cancelled = false))
            assertFalse(restored.begin())
            restored.finish()
            assertFalse(restored.busy)
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun cancelledPickersAndAbandonedImportReleaseStateAndPassphrase() = runBlocking {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val state = ViewModelProvider(controller.get())[VaultPickerState::class.java]
            assertTrue(state.begin())
            VaultExport.prepare("synthetic-vault".toCharArray(), { byteArrayOf(5) }, state::awaitExport)
            assertNull(state.takeExport(cancelled = true))
            assertNull(state.takeExport(cancelled = false))
            val phrase = "synthetic-vault".toCharArray()
            assertTrue(state.begin())
            state.awaitImport(phrase)
            assertFalse(state.begin())
            assertNull(state.takeImport(cancelled = true))
            assertTrue(phrase.all { it.code == 0 })
            val second = "synthetic-vault".toCharArray()
            assertTrue(state.begin())
            state.awaitImport(second)
            controller.get().viewModelStore.clear()
            assertTrue(second.all { it.code == 0 })
            assertFalse(state.busy)
        } finally { controller.pause().stop().destroy() }
    }
}
