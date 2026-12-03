package com.arc2898.selftrack.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Preferences are written from several threads (UI toggles, the optimizer
 * audit, the engine). The store must not lose a write in the
 * read-modify-write gap between concurrent callers.
 */
@RunWith(RobolectricTestRunner::class)
class PreferencesStoreTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun concurrentUpdates_doNotLoseWrites() {
        val store = PreferencesStore(context)
        // Start from a known state: app data may be shared with other tests.
        store.update { it.copy(showSpeedInNotification = true, startOnBoot = true) }

        val t1 = Thread {
            repeat(50) { store.update { it.copy(showSpeedInNotification = false) } }
        }
        val t2 = Thread {
            repeat(50) { store.update { it.copy(startOnBoot = false) } }
        }
        t1.start()
        t2.start()
        t1.join()
        t2.join()

        // Without synchronization the last writer would overwrite the other
        // thread's field with its own stale snapshot of the whole struct.
        assertFalse(store.settings.value.showSpeedInNotification)
        assertFalse(store.settings.value.startOnBoot)
    }

    @Test
    fun update_roundTripsEveryFieldThroughTheStore() {
        val store = PreferencesStore(context)
        store.update {
            it.copy(
                monitoringEnabled = false,
                chargeTargetPercent = 80,
                overheatTempC = 43f,
                lowBatteryPercent = 12,
                themeMode = com.arc2898.selftrack.model.ThemeMode.DARK
            )
        }

        // A fresh store instance must observe the same values it just wrote
        // (loadSettings reads back every key the write path persists).
        val reloaded = PreferencesStore(context)
        assertEquals(false, reloaded.settings.value.monitoringEnabled)
        assertEquals(80, reloaded.settings.value.chargeTargetPercent)
        assertEquals(43f, reloaded.settings.value.overheatTempC, 0.01f)
        assertEquals(12, reloaded.settings.value.lowBatteryPercent)
        assertEquals(com.arc2898.selftrack.model.ThemeMode.DARK, reloaded.settings.value.themeMode)
    }
}
