package com.arc2898.selftrack.service

import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.arc2898.selftrack.SelfTrackApplication
import com.arc2898.selftrack.awaitTrue
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ServiceController

/**
 * Service lifecycle: promoting to a foreground service starts the engine,
 * destroying the service stops it, and the stop action honours the user's
 * explicit request without restarting monitoring.
 */
@RunWith(RobolectricTestRunner::class)
class ServiceLifecycleTest {

    private val engine
        get() = ApplicationProvider.getApplicationContext<SelfTrackApplication>().engine

    private var controller: ServiceController<SelfTrackMonitorService>? = null

    @After
    fun tearDown() {
        // Belt and braces: never leave a sampling loop running between tests,
        // and drain queued DB work so the next test starts clean.
        engine.stopMonitoring()
        runCatching { controller?.destroy() }
        controller = null
        awaitTrue(3_000L) { !engine.isRunning }
        engine.awaitEngineIdle()
    }

    @Test
    fun startCommand_promotesToForeground_andStartsMonitoring() {
        val c = Robolectric.buildService(SelfTrackMonitorService::class.java)
        controller = c
        val service = c.create().get()

        service.onStartCommand(null, 0, 1)

        // The engine only starts after startForeground succeeds, so a running
        // engine with no error is the proof that the promotion worked (the
        // failure path records monitoringError and stops instead).
        awaitTrue { engine.isRunning }
        awaitTrue { engine.uiState.value.isMonitoring }
        assertEquals(null, engine.uiState.value.monitoringError)
    }

    @Test
    fun destroy_stopsMonitoring() {
        val c = Robolectric.buildService(SelfTrackMonitorService::class.java)
        controller = c
        val service = c.create().get()
        service.onStartCommand(null, 0, 1)
        awaitTrue { engine.isRunning }

        c.destroy()
        controller = null

        // Both flags must fall: isRunning is the loop, isMonitoring is what
        // the UI reads (it is published on the state thread, so wait for it).
        awaitTrue { !engine.isRunning }
        awaitTrue { !engine.uiState.value.isMonitoring }
    }

    @Test
    fun stopAction_disablesMonitoringAndShutsServiceDown() {
        val c = Robolectric.buildService(SelfTrackMonitorService::class.java)
        controller = c
        val service = c.create().get()
        service.onStartCommand(null, 0, 1)
        awaitTrue { engine.isRunning }

        val stopIntent = Intent(
            ApplicationProvider.getApplicationContext(),
            SelfTrackMonitorService::class.java
        ).setAction(NotificationHelper.ACTION_STOP_MONITORING)
        service.onStartCommand(stopIntent, 0, 2)

        awaitTrue { !engine.isRunning }
        awaitTrue { !engine.uiState.value.isMonitoring }
        assertFalse(engine.prefs.settings.value.monitoringEnabled)
    }
}
