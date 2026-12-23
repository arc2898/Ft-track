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
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import com.arc2898.selftrack.ui.theme.LocalSignalColors
import com.arc2898.selftrack.ui.theme.SelfTrackTheme
import com.arc2898.selftrack.util.Formatters
import com.arc2898.selftrack.util.SystemActionsHelper
import kotlinx.coroutines.launch

private enum class NavTab(val label: String, val icon: ImageVector) {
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
                            engine.startMonitoring()
                        } else {
                            SelfTrackMonitorService.stop(this)
                            engine.stopMonitoring()
                        }
                    },
                    onExportReport = {
                        val reportText = engine.exportSummaryText()
                        val share = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "FT-track Device Telemetry Report")
                            putExtra(Intent.EXTRA_TEXT, reportText)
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

@Composable
private fun LiquidGlassDock(
    state: TelemetryUiState,
    pagerState: androidx.compose.foundation.pager.PagerState,
    onTabSelected: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val silverBorder = LocalSignalColors.current.silverBorder
    val goodSignal = LocalSignalColors.current.goodSignal
    val bat = state.battery
    val net = state.network

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        shape = RoundedCornerShape(36.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
        border = BorderStroke(1.5.dp, silverBorder.copy(alpha = 0.65f)),
        tonalElevation = 12.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp, horizontal = 12.dp)
        ) {
            // Live mini badges bar (Battery + Wi-Fi)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (bat.isCharging) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryStd,
                        contentDescription = null,
                        tint = goodSignal,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "${bat.level}% • ${bat.statusText}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Wifi,
                        contentDescription = null,
                        tint = if (net.wifiActive) goodSignal else MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (net.wifiActive) Formatters.formatSpeed(net.wifiTotalBytesPerSec) else "Wi-Fi Off",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Icon-only dock with sliding selection indicator pill tracking finger swipe
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(28.dp))
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                MaterialTheme.colorScheme.surface.copy(alpha = 0.1f)
                            )
                        )
                    )
                    .padding(vertical = 6.dp, horizontal = 4.dp)
            ) {
                BoxWithConstraints(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val tabWidth = maxWidth / NavTab.entries.size
                    val indicatorOffset = tabWidth * (pagerState.currentPage + pagerState.currentPageOffsetFraction)

                    Box(
                        modifier = Modifier
                            .offset(x = indicatorOffset)
                            .width(tabWidth)
                            .height(44.dp)
                            .clip(CircleShape)
                            .background(goodSignal.copy(alpha = 0.22f))
                            .border(BorderStroke(1.dp, goodSignal.copy(alpha = 0.5f)), CircleShape)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceAround,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        NavTab.entries.forEachIndexed { index, tab ->
                            val selected = pagerState.currentPage == index
                            val scale by animateFloatAsState(
                                targetValue = if (selected) 1.22f else 1.0f,
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                    stiffness = Spring.StiffnessLow
                                ),
                                label = "dock_jelly_scale"
                            )

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                                    .scale(scale)
                                    .clip(CircleShape)
                                    .clickable { onTabSelected(index) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = tab.icon,
                                    contentDescription = tab.label,
                                    tint = if (selected) goodSignal else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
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
        floatingActionButton = {
            // Top-right Settings gear floating button flyout trigger
            if (settingsSubPage == SettingsSubPage.NONE && !isSettingsFlyoutOpen) {
                Box(
                    modifier = Modifier
                        .padding(top = 36.dp, end = 16.dp)
                ) {
                    FloatingActionButton(
                        onClick = { isSettingsFlyoutOpen = true },
                        modifier = Modifier.size(46.dp),
                        shape = CircleShape,
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.primary
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Settings",
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        },
        bottomBar = {
            if (settingsSubPage == SettingsSubPage.NONE && !isSettingsFlyoutOpen) {
                LiquidGlassDock(
                    state = state,
                    pagerState = pagerState,
                    onTabSelected = { index ->
                        coroutineScope.launch {
                            pagerState.animateScrollToPage(index)
                        }
                    }
                )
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
            modifier = Modifier.fillMaxSize(),
            beyondViewportPageCount = 2
        ) { page ->
            when (NavTab.entries[page]) {
                NavTab.OVERVIEW -> OverviewScreen(
                    state = state,
                    contentPadding = innerPadding,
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
                    onOpenUsageAccess = openUsageAccess
                )

                NavTab.DEVICE -> DeviceScreen(
                    state = state,
                    contentPadding = innerPadding,
                    onExportReport = onExportReport
                )

                NavTab.APPS -> AppsScreen(
                    state = state,
                    contentPadding = innerPadding,
                    onOpenUsageAccess = openUsageAccess
                )
            }
        }
    }
}
