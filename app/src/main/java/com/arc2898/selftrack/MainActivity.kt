package com.arc2898.selftrack

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.arc2898.selftrack.model.SystemActionType
import com.arc2898.selftrack.monitor.SelfTrackEngine
import com.arc2898.selftrack.service.SelfTrackMonitorService
import com.arc2898.selftrack.ui.screens.AboutScreen
import com.arc2898.selftrack.ui.screens.AlertsScreen
import com.arc2898.selftrack.ui.screens.BatteryScreen
import com.arc2898.selftrack.ui.screens.DataExplorerScreen
import com.arc2898.selftrack.ui.screens.DeviceScreen
import com.arc2898.selftrack.ui.screens.NetworkScreen
import com.arc2898.selftrack.ui.screens.OverviewScreen
import com.arc2898.selftrack.ui.screens.PrivacyPolicyScreen
import com.arc2898.selftrack.ui.screens.SettingsScreen
import com.arc2898.selftrack.ui.screens.TermsAndConditionsScreen
import com.arc2898.selftrack.ui.theme.SelfTrackTheme
import com.arc2898.selftrack.util.SystemActionsHelper
import kotlinx.coroutines.launch

private enum class NavTab(val label: String, val icon: ImageVector) {
    OVERVIEW("Overview", Icons.Rounded.Dashboard),
    BATTERY("Battery", Icons.Rounded.BatteryChargingFull),
    NETWORK("Network", Icons.Rounded.Wifi),
    ALERTS("Alerts", Icons.Rounded.Warning),
    DATA("Data Explorer", Icons.Rounded.Storage),
    DEVICE("Device Specs", Icons.Rounded.Devices),
    SETTINGS("Settings", Icons.Rounded.Settings)
}

private enum class SettingsSubPage {
    NONE,
    ABOUT,
    PRIVACY_POLICY,
    TERMS_CONDITIONS
}

class MainActivity : ComponentActivity() {
    private val engine: SelfTrackEngine
        get() = (application as SelfTrackApplication).engine

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }

        if (engine.prefs.settings.value.monitoringEnabled) {
            runCatching { SelfTrackMonitorService.start(this) }
                .onFailure {
                    engine.reportMonitoringError(
                        "Could not start the foreground service. Monitoring stays off."
                    )
                }
        }

        setContent {
            val state by engine.uiState.collectAsStateWithLifecycle()
            SelfTrackTheme(
                themeMode = state.settings.themeMode,
                accentPreset = state.settings.accentPreset
            ) {
                SelfTrackRoot(
                    engine = engine,
                    onToggleMonitoring = { enabled ->
                        engine.updateSettings { it.copy(monitoringEnabled = enabled) }
                        if (enabled) {
                            runCatching { SelfTrackMonitorService.start(this) }
                                .onFailure {
                                    engine.reportMonitoringError(
                                        "Could not start the foreground service. Monitoring stays off."
                                    )
                                }
                        } else {
                            SelfTrackMonitorService.stop(this)
                            engine.stopMonitoring()
                        }
                    },
                    onExportReport = {
                        val reportText = engine.exportSummaryText()
                        val share = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "Self Track Device Telemetry Report")
                            putExtra(Intent.EXTRA_TEXT, reportText)
                        }
                        startActivity(Intent.createChooser(share, "Share Self Track Report"))
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        engine.refreshPermissionsAndUsage()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelfTrackRoot(
    engine: SelfTrackEngine,
    onToggleMonitoring: (Boolean) -> Unit,
    onExportReport: () -> Unit
) {
    val state by engine.uiState.collectAsStateWithLifecycle()
    var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }
    var settingsSubPage by rememberSaveable { mutableStateOf(SettingsSubPage.NONE) }
    val context = LocalContext.current
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    BackHandler(enabled = drawerState.isOpen || settingsSubPage != SettingsSubPage.NONE) {
        if (drawerState.isOpen) {
            scope.launch { drawerState.close() }
        } else {
            settingsSubPage = SettingsSubPage.NONE
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        engine.refreshPermissionsAndUsage()
    }

    val requestLocationAndPhone = {
        permissionLauncher.launch(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.READ_PHONE_STATE
            )
        )
    }

    val requestNotifications = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
        }
    }

    val requestBatteryOptIgnore = {
        SystemActionsHelper.openSystemAction(context, SystemActionType.IGNORE_BATTERY_OPT)
    }

    val openUsageAccess = {
        SystemActionsHelper.openSystemAction(context, SystemActionType.USAGE_ACCESS_SETTINGS)
    }

    val openLocationSettings = {
        SystemActionsHelper.openSystemAction(context, SystemActionType.LOCATION_SETTINGS)
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet {
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "Self Track Telemetry",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))

                NavTab.entries.forEachIndexed { index, tab ->
                    NavigationDrawerItem(
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label) },
                        selected = selectedTabIndex == index,
                        onClick = {
                            selectedTabIndex = index
                            settingsSubPage = SettingsSubPage.NONE
                            scope.launch { drawerState.close() }
                        },
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                    )
                }
            }
        }
    ) {
        Scaffold(
            topBar = {
                if (settingsSubPage == SettingsSubPage.NONE) {
                    CenterAlignedTopAppBar(
                        title = { Text(NavTab.entries[selectedTabIndex].label) },
                        navigationIcon = {
                            IconButton(onClick = { scope.launch { drawerState.open() } }) {
                                Icon(Icons.Rounded.Menu, contentDescription = "Open Drawer")
                            }
                        },
                        actions = {
                            IconButton(onClick = onExportReport) {
                                Icon(Icons.Rounded.IosShare, contentDescription = "Export Report")
                            }
                        }
                    )
                }
            }
        ) { innerPadding ->
            if (settingsSubPage != SettingsSubPage.NONE) {
                when (settingsSubPage) {
                    SettingsSubPage.ABOUT -> AboutScreen(
                        contentPadding = innerPadding,
                        onBack = { settingsSubPage = SettingsSubPage.NONE }
                    )
                    SettingsSubPage.PRIVACY_POLICY -> PrivacyPolicyScreen(
                        contentPadding = innerPadding,
                        onBack = { settingsSubPage = SettingsSubPage.NONE }
                    )
                    SettingsSubPage.TERMS_CONDITIONS -> TermsAndConditionsScreen(
                        contentPadding = innerPadding,
                        onBack = { settingsSubPage = SettingsSubPage.NONE }
                    )
                    SettingsSubPage.NONE -> Unit
                }
                return@Scaffold
            }

            when (NavTab.entries[selectedTabIndex]) {
                NavTab.OVERVIEW -> OverviewScreen(
                    state = state,
                    contentPadding = innerPadding,
                    onToggleMonitoring = onToggleMonitoring,
                    onNavigateTab = { selectedTabIndex = it },
                    onRequestLocationAndPhone = requestLocationAndPhone,
                    onRequestNotifications = requestNotifications,
                    onRequestBatteryOptIgnore = requestBatteryOptIgnore,
                    onOpenUsageAccess = openUsageAccess,
                    onOptimizeNow = { engine.runBatteryOptimizationAudit() }
                )

                NavTab.BATTERY -> BatteryScreen(
                    state = state,
                    contentPadding = innerPadding,
                    onSelectRange = { engine.selectBatteryRange(it) },
                    onOptimizeNow = { engine.runBatteryOptimizationAudit() },
                    onDismissMessage = { engine.dismissOptimizerMessage() },
                    onUpdateSettings = { engine.updateSettings(it) }
                )

                NavTab.NETWORK -> NetworkScreen(
                    state = state,
                    contentPadding = innerPadding,
                    onSelectTimeRange = { engine.selectNetworkTimeRange(it) },
                    onSelectBreakdownRange = { engine.selectNetworkBreakdownRange(it) },
                    onRequestLocation = requestLocationAndPhone,
                    onRequestPhoneState = requestLocationAndPhone,
                    onOpenLocationSettings = openLocationSettings,
                    onOpenUsageAccess = openUsageAccess,
                    onStartNetworkLab = { kind, server, durationMs -> engine.startNetworkLabTest(kind, server, durationMs) },
                    onStopNetworkLab = { engine.stopNetworkLabTest() }
                )

                NavTab.ALERTS -> AlertsScreen(
                    engine = engine,
                    contentPadding = innerPadding,
                    onRequestNotifications = requestNotifications
                )

                NavTab.DATA -> DataExplorerScreen(
                    engine = engine,
                    contentPadding = innerPadding
                )

                NavTab.DEVICE -> DeviceScreen(
                    state = state,
                    contentPadding = innerPadding,
                    onRequestLocationAndPhone = requestLocationAndPhone,
                    onRequestNotifications = requestNotifications,
                    onRequestBatteryOptIgnore = requestBatteryOptIgnore,
                    onOpenUsageAccess = openUsageAccess,
                    onExportReport = onExportReport
                )

                NavTab.SETTINGS -> SettingsScreen(
                    state = state,
                    contentPadding = innerPadding,
                    onToggleMonitoring = onToggleMonitoring,
                    onUpdateSettings = { engine.updateSettings(it) },
                    onOpenAbout = { settingsSubPage = SettingsSubPage.ABOUT },
                    onOpenPrivacyPolicy = { settingsSubPage = SettingsSubPage.PRIVACY_POLICY },
                    onOpenTerms = { settingsSubPage = SettingsSubPage.TERMS_CONDITIONS },
                    onExportReport = onExportReport,
                    onClearAllData = { engine.clearAllTelemetryData() }
                )
            }
        }
    }
}
