package app.perde.vpn.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.perde.vpn.core.tunnel.DataSaverPreset
import app.perde.vpn.core.tunnel.DpiPreset
import app.perde.vpn.ui.home.HomeScreen
import app.perde.vpn.ui.profiles.ProfilesScreen
import app.perde.vpn.ui.settings.ExcludedAppsScreen
import app.perde.vpn.ui.settings.LogsScreen
import app.perde.vpn.ui.settings.SettingsScreen
import app.perde.vpn.ui.theme.PerdeColors

enum class MainTab(val label: String, val icon: ImageVector) {
    SHIELD("Kalkan", Icons.Rounded.Shield),
    PROFILES("Profiller", Icons.Rounded.VpnKey),
    SETTINGS("Ayarlar", Icons.Rounded.Tune),
}

enum class SubScreen {
    NONE,
    EXCLUDED_APPS,
    LOGS,
}

@Composable
fun PerdeApp(
    viewModel: PerdeViewModel,
    onRequestConnect: () -> Unit,
) {
    var selectedTab by rememberSaveable { mutableStateOf(MainTab.SHIELD) }
    var subScreen by rememberSaveable { mutableStateOf(SubScreen.NONE) }
    val snackbarHostState = remember { SnackbarHostState() }

    val tunnelState by viewModel.tunnelState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val warpIdentity by viewModel.warpIdentity.collectAsStateWithLifecycle()
    val pcWarpIdentity by viewModel.pcWarpIdentity.collectAsStateWithLifecycle()
    val pcBundleLoading by viewModel.pcBundleLoading.collectAsStateWithLifecycle()
    val customProfiles by viewModel.customProfiles.collectAsStateWithLifecycle()
    val networkMemory by viewModel.networkMemory.collectAsStateWithLifecycle()
    val logs by viewModel.logs.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.snackbarMessages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    if (subScreen == SubScreen.LOGS) {
        BackHandler { subScreen = SubScreen.NONE }
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .background(PerdeColors.ObsidianCanvas),
        containerColor = PerdeColors.ObsidianCanvas,
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = PerdeColors.SurfaceElevated,
                    contentColor = PerdeColors.TextPrimary,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.border(
                        1.dp,
                        PerdeColors.HairlineBorder,
                        RoundedCornerShape(14.dp),
                    ),
                )
            }
        },
        bottomBar = {
            if (subScreen == SubScreen.NONE) {
                NavigationBar(
                    containerColor = PerdeColors.SurfaceCard,
                    tonalElevation = 0.dp,
                ) {
                    MainTab.entries.forEach { tab ->
                        val active = tab == selectedTab
                        NavigationBarItem(
                            selected = active,
                            onClick = { selectedTab = tab },
                            icon = {
                                Icon(
                                    imageVector = tab.icon,
                                    contentDescription = tab.label,
                                )
                            },
                            label = { Text(tab.label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = PerdeColors.EmeraldBright,
                                selectedTextColor = PerdeColors.EmeraldBright,
                                indicatorColor = PerdeColors.EmeraldGlow.copy(alpha = 0.55f),
                                unselectedIconColor = PerdeColors.TextSecondary,
                                unselectedTextColor = PerdeColors.TextSecondary,
                            ),
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            when (subScreen) {
                SubScreen.EXCLUDED_APPS -> ExcludedAppsScreen(
                    viewModel = viewModel,
                    appSplitMode = settings.appSplitMode,
                    excludedPackages = settings.excludedPackages,
                    includedPackages = settings.includedPackages,
                    onBack = { subScreen = SubScreen.NONE },
                )

                SubScreen.LOGS -> LogsScreen(
                    logs = logs,
                    onClear = { viewModel.clearLogs() },
                    onShowMessage = { viewModel.showMessage(it) },
                    onBack = { subScreen = SubScreen.NONE },
                )

                SubScreen.NONE -> when (selectedTab) {
                    MainTab.SHIELD -> HomeScreen(
                        tunnelState = tunnelState,
                        settings = settings,
                        onConnect = onRequestConnect,
                        onDisconnect = { viewModel.disconnect() },
                        onCancelConnecting = { viewModel.cancelConnecting() },
                        onRefreshVerification = { viewModel.refreshVerification() },
                        onMeasureLiveRtt = { viewModel.measureLiveRtt() },
                        onFindLowestPingRoute = { viewModel.findLowestPingRoute() },
                        onCancelPingOptimization = { viewModel.cancelPingOptimization() },
                        onSampleLiveStats = { viewModel.sampleLiveStats() },
                        onSelectDpiPreset = { viewModel.updateDpiPreset(it) },
                        onSelectDataSaverPreset = { viewModel.updateDataSaverPreset(it) },
                        onSelectSpeedBoostPreset = { viewModel.updateSpeedBoostPreset(it) },
                        onLowerDataSaverAndRetry = {
                            viewModel.updateDataSaverPreset(DataSaverPreset.LIGHT, reconnectAlways = true)
                        },
                        onTryAggressiveDpiAndRetry = {
                            viewModel.updateDpiPreset(DpiPreset.AGGRESSIVE, reconnectAlways = true)
                        },
                        onSelectDnsPreset = { preset, custom -> viewModel.updateDns(preset, custom) },
                        onOpenExcludedApps = { subScreen = SubScreen.EXCLUDED_APPS },
                        onOpenProfiles = { selectedTab = MainTab.PROFILES },
                        onCopyMessage = { viewModel.showMessage(it) },
                    )

                    MainTab.PROFILES -> ProfilesScreen(
                        activeProfileId = settings.activeProfileId,
                        warpIdentity = warpIdentity,
                        pcWarpIdentity = pcWarpIdentity,
                        pcBundleLoading = pcBundleLoading,
                        customProfiles = customProfiles,
                        onSelectProfile = { viewModel.selectProfile(it) },
                        onImportConfig = { raw, name -> viewModel.importConfig(raw, name) },
                        onDeleteProfile = { viewModel.deleteCustomProfile(it) },
                        onBuildExportConf = { viewModel.buildExportConfForProfile(it) },
                        onPreparePcBundle = { onReady -> viewModel.preparePcWarpBundle(onReady) },
                        onRefreshPcIdentity = { viewModel.refreshPcWarpIdentity() },
                        onShowMessage = { viewModel.showMessage(it) },
                    )

                    MainTab.SETTINGS -> SettingsScreen(
                        tunnelState = tunnelState,
                        settings = settings,
                        warpIdentity = warpIdentity,
                        networkMemory = networkMemory,
                        onOpenExcludedApps = { subScreen = SubScreen.EXCLUDED_APPS },
                        onOpenLogs = { subScreen = SubScreen.LOGS },
                        onSelectDpiPreset = { viewModel.updateDpiPreset(it) },
                        onSelectDataSaverPreset = { viewModel.updateDataSaverPreset(it) },
                        onSelectSpeedBoostPreset = { viewModel.updateSpeedBoostPreset(it) },
                        onSelectDns = { preset, custom -> viewModel.updateDns(preset, custom) },
                        onToggleLanBypass = { viewModel.setLanBypass(it) },
                        onClearNetworkMemory = { viewModel.clearNetworkMemory() },
                        onRefreshWarpIdentity = { viewModel.refreshWarpIdentity() },
                        onApplyWarpPlusLicense = { viewModel.applyWarpPlusLicense(it) },
                    )
                }
            }
        }
    }
}
