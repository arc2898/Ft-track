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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.arc2898.selftrack.model.SystemActionType
import com.arc2898.selftrack.model.TelemetryUiState
import com.arc2898.selftrack.monitor.SelfTrackEngine
import com.arc2898.selftrack.service.SelfTrackMonitorService
import com.arc2898.selftrack.ui.screens.AboutScreen
import com.arc2898.selftrack.ui.screens.AppsScreen
import com.arc2898.selftrack.ui.screens.BatteryScreen
import com.arc2898.selftrack.ui.screens.DeviceScreen
import com.arc2898.selftrack.ui.screens.NetworkScreen
import com.arc2898.selftrack.ui.screens.OverviewScreen
import com.arc2898.selftrack.ui.screens.PermissionsScreen
import com.arc2898.selftrack.ui.screens.PrivacyPolicyScreen
import com.arc2898.selftrack.ui.screens.SettingsScreen
import com.arc2898.selftrack.ui.screens.TermsAndConditionsScreen
import com.arc2898.selftrack.ui.theme.SelfTrackTheme
import com.arc2898.selftrack.util.SystemActionsHelper
import kotlinx.coroutines.launch

private enum class NavTab(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    OVERVIEW("Overview", Icons.Rounded.Dashboard),
    BATTERY("Battery", Icons.Rounded.BatteryChargingFull),
    NETWORK("Network", Icons.Rounded.Wifi),
    DEVICE("Device", Icons.Rounded.Devices),
    APPS("Apps", Icons.Rounded.Apps)
}

private enum class SettingsSubPage {
    NONE,
    ABOUT,
    PRIVACY_POLICY,
    TERMS_CONDITIONS,
    PERMISSIONS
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
                        } else {
                            SelfTrackMonitorService.stop(this)
                            engine.stopMonitoring()
                        }
                    },
                    onExportReport = {
                        val share = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "FT-track Device Telemetry Report")
                            putExtra(Intent.EXTRA_TEXT, engine.exportSummaryText())
                        }
                        startActivity(Intent.createChooser(share, "Share FT-track Report"))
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
    val pagerState = rememberPagerState(pageCount = { NavTab.entries.size })
    val coroutineScope = rememberCoroutineScope()
    var settingsSubPage by rememberSaveable { mutableStateOf(SettingsSubPage.NONE) }
    var isSettingsFlyoutOpen by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val showMainChrome = settingsSubPage == SettingsSubPage.NONE && !isSettingsFlyoutOpen

    BackHandler(enabled = settingsSubPage != SettingsSubPage.NONE || isSettingsFlyoutOpen) {
        if (settingsSubPage != SettingsSubPage.NONE) {
            settingsSubPage = SettingsSubPage.NONE
        } else if (isSettingsFlyoutOpen) {
            isSettingsFlyoutOpen = false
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

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            if (settingsSubPage == SettingsSubPage.PERMISSIONS) {
                CenterAlignedTopAppBar(
                    title = { Text("Permissions") },
                    navigationIcon = {
                        IconButton(onClick = { settingsSubPage = SettingsSubPage.NONE }) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
            } else if (showMainChrome) {
                CenterAlignedTopAppBar(
                    title = {
                        Column {
                            Text(
                                text = "FT-track",
                                style = MaterialTheme.typography.titleLarge
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = { isSettingsFlyoutOpen = true }) {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = "Open settings"
                            )
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
            }
        },
        bottomBar = {
            if (showMainChrome) {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp
                ) {
                    NavTab.entries.forEachIndexed { index, tab ->
                        NavigationBarItem(
                            selected = pagerState.currentPage == index,
                            onClick = {
                                coroutineScope.launch {
                                    pagerState.animateScrollToPage(index)
                                }
                            },
                            icon = {
                                Icon(
                                    imageVector = tab.icon,
                                    contentDescription = null
                                )
                            },
                            label = { Text(tab.label) },
                            alwaysShowLabel = true,
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        if (isSettingsFlyoutOpen) {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { isSettingsFlyoutOpen = false },
                sheetState = sheetState
            ) {
                SettingsScreen(
                    state = state,
                    contentPadding = innerPadding,
                    onToggleMonitoring = onToggleMonitoring,
                    onUpdateSettings = { engine.updateSettings(it) },
                    onOpenPermissions = {
                        isSettingsFlyoutOpen = false
                        settingsSubPage = SettingsSubPage.PERMISSIONS
                    },
                    onOpenAbout = {
                        isSettingsFlyoutOpen = false
                        settingsSubPage = SettingsSubPage.ABOUT
                    },
                    onOpenPrivacyPolicy = {
                        isSettingsFlyoutOpen = false
                        settingsSubPage = SettingsSubPage.PRIVACY_POLICY
                    },
                    onOpenTerms = {
                        isSettingsFlyoutOpen = false
                        settingsSubPage = SettingsSubPage.TERMS_CONDITIONS
                    },
                    onExportReport = onExportReport,
                    onClearAllData = { engine.clearAllTelemetryData() }
                )
            }
        }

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
                SettingsSubPage.PERMISSIONS -> PermissionsScreen(
                    state = state,
                    contentPadding = innerPadding,
                    onRequestLocationAndPhone = requestLocationAndPhone,
                    onRequestNotifications = requestNotifications,
                    onRequestBatteryOptIgnore = requestBatteryOptIgnore,
                    onOpenUsageAccess = openUsageAccess
                )
                SettingsSubPage.NONE -> Unit
            }
            return@Scaffold
        }

        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            beyondViewportPageCount = 2
        ) { page ->
            when (NavTab.entries[page]) {
                NavTab.OVERVIEW -> OverviewScreen(
                    state = state,
                    contentPadding = PaddingValues(),
                    onToggleMonitoring = onToggleMonitoring,
                    onNavigateTab = { target ->
                        coroutineScope.launch { pagerState.animateScrollToPage(target) }
                    },
                    onRequestLocationAndPhone = requestLocationAndPhone,
                    onRequestNotifications = requestNotifications,
                    onRequestBatteryOptIgnore = requestBatteryOptIgnore,
                    onOpenUsageAccess = openUsageAccess,
                    onOptimizeNow = { engine.runBatteryOptimizationAudit() }
                )
                NavTab.BATTERY -> BatteryScreen(
                    state = state,
                    contentPadding = PaddingValues(),
                    onSelectRange = { engine.selectBatteryRange(it) },
                    onOptimizeNow = { engine.runBatteryOptimizationAudit() },
                    onDismissMessage = { engine.dismissOptimizerMessage() },
                    onUpdateSettings = { engine.updateSettings(it) }
                )
                NavTab.NETWORK -> NetworkScreen(
                    state = state,
                    contentPadding = PaddingValues(),
                    onSelectTimeRange = { engine.selectNetworkTimeRange(it) },
                    onSelectBreakdownRange = { engine.selectNetworkBreakdownRange(it) },
                    onRequestLocation = requestLocationAndPhone,
                    onRequestPhoneState = requestLocationAndPhone,
                    onOpenLocationSettings = openLocationSettings,
                    onOpenUsageAccess = openUsageAccess
                )
                NavTab.DEVICE -> DeviceScreen(
                    state = state,
                    contentPadding = PaddingValues(),
                    onExportReport = onExportReport
                )
                NavTab.APPS -> AppsScreen(
                    state = state,
                    contentPadding = PaddingValues(),
                    onOpenUsageAccess = openUsageAccess
                )
            }
        }
    }
}
