package app.perde.vpn.ui.home

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DataSaverOn
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.perde.vpn.core.tunnel.AppSettings
import app.perde.vpn.core.tunnel.AppSplitMode
import app.perde.vpn.core.tunnel.DataSaverPreset
import app.perde.vpn.core.tunnel.DnsPreset
import app.perde.vpn.core.tunnel.DpiPreset
import app.perde.vpn.core.tunnel.SpeedBoostPreset
import app.perde.vpn.core.tunnel.TunnelStatus
import app.perde.vpn.core.tunnel.TunnelUiState
import app.perde.vpn.core.tunnel.WarpTraceState
import app.perde.vpn.core.warp.WarpParsers
import app.perde.vpn.ui.theme.PerdeColors
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(
    tunnelState: TunnelUiState,
    settings: AppSettings,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onCancelConnecting: () -> Unit,
    onRefreshVerification: () -> Unit,
    onMeasureLiveRtt: () -> Unit,
    onFindLowestPingRoute: () -> Unit,
    onCancelPingOptimization: () -> Unit,
    onSampleLiveStats: suspend () -> Unit,
    onSelectDpiPreset: (DpiPreset) -> Unit,
    onSelectDataSaverPreset: (DataSaverPreset) -> Unit,
    onSelectSpeedBoostPreset: (SpeedBoostPreset) -> Unit,
    onLowerDataSaverAndRetry: () -> Unit,
    onTryAggressiveDpiAndRetry: () -> Unit,
    onSelectDnsPreset: (DnsPreset, String) -> Unit,
    onOpenExcludedApps: () -> Unit,
    onOpenProfiles: () -> Unit,
    onCopyMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var revealIp by remember { mutableStateOf(false) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var showDpiDialog by remember { mutableStateOf(false) }
    var showDataSaverDialog by remember { mutableStateOf(false) }
    var showSpeedBoostDialog by remember { mutableStateOf(false) }
    var showDnsDialog by remember { mutableStateOf(false) }

    val status = tunnelState.status
    val isConnected = status is TunnelStatus.Connected
    val isConnecting = status is TunnelStatus.Connecting

    // Poll RX/TX live stats ONLY while HomeScreen is STARTED and tunnel is Connected (zero background polling).
    LaunchedEffect(lifecycleOwner, isConnected) {
        if (!isConnected) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                onSampleLiveStats()
                nowMs = System.currentTimeMillis()
                delay(1_000L)
            }
        }
    }

    val accentColor by animateColorAsState(
        targetValue = when (status) {
            is TunnelStatus.Connected -> PerdeColors.EmeraldPrimary
            is TunnelStatus.Connecting -> PerdeColors.AmberConnecting
            is TunnelStatus.Error -> PerdeColors.CrimsonError
            TunnelStatus.Disconnected -> PerdeColors.SlateRing
        },
        label = "accentColor",
    )

    val glowColor by animateColorAsState(
        targetValue = when (status) {
            is TunnelStatus.Connected -> PerdeColors.EmeraldGlow
            is TunnelStatus.Connecting -> PerdeColors.AmberGlow
            is TunnelStatus.Error -> PerdeColors.CrimsonGlow
            TunnelStatus.Disconnected -> Color(0xFF141C26)
        },
        label = "glowColor",
    )

    val buttonScale by animateFloatAsState(
        targetValue = when (status) {
            is TunnelStatus.Connected -> 1.04f
            is TunnelStatus.Connecting -> 0.97f
            else -> 1f
        },
        animationSpec = spring(
            dampingRatio = 0.65f,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "buttonScale",
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Header row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(PerdeColors.EmeraldGlow.copy(alpha = 0.6f))
                        .border(1.dp, PerdeColors.EmeraldPrimary.copy(alpha = 0.45f), RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = PerdeColors.EmeraldBright,
                        modifier = Modifier.size(19.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(
                        text = "PERDE",
                        style = MaterialTheme.typography.titleMedium,
                        color = PerdeColors.TextPrimary,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = tunnelState.activeProfileName,
                        style = MaterialTheme.typography.bodySmall,
                        color = PerdeColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Status Pill
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(PerdeColors.SurfaceCard)
                    .border(1.dp, accentColor.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                    .clickable { onOpenProfiles() }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(accentColor),
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    text = when (status) {
                        is TunnelStatus.Connected -> "Aktif"
                        is TunnelStatus.Connecting -> "Bağlanıyor"
                        is TunnelStatus.Error -> "Hata"
                        TunnelStatus.Disconnected -> "Hazır"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = PerdeColors.TextPrimary,
                )
            }
        }

        Spacer(Modifier.height(28.dp))

        // Hero Shield Ring Button (animates ONLY on state change — battery friendly)
        Box(
            modifier = Modifier
                .size(236.dp)
                .scale(buttonScale),
            contentAlignment = Alignment.Center,
        ) {
            // Outer radial ambient halo
            Box(
                modifier = Modifier
                    .size(236.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                glowColor.copy(alpha = 0.75f),
                                PerdeColors.ObsidianCanvas.copy(alpha = 0f),
                            ),
                        ),
                    ),
            )
            // Tactile ring
            Box(
                modifier = Modifier
                    .size(184.dp)
                    .clip(CircleShape)
                    .background(PerdeColors.SurfaceCard)
                    .border(
                        width = if (isConnected) 3.dp else 2.dp,
                        color = accentColor,
                        shape = CircleShape,
                    )
                    .clickable {
                        when (status) {
                            is TunnelStatus.Connected -> onDisconnect()
                            is TunnelStatus.Connecting -> onCancelConnecting()
                            TunnelStatus.Disconnected, is TunnelStatus.Error -> onConnect()
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (isConnecting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(44.dp),
                            color = PerdeColors.AmberConnecting,
                            trackColor = PerdeColors.SurfaceElevated,
                            strokeWidth = 3.5.dp,
                        )
                    } else {
                        Icon(
                            imageVector = if (isConnected) Icons.Rounded.Shield else Icons.Rounded.PowerSettingsNew,
                            contentDescription = "Bağlantıyı aç/kapat",
                            tint = if (isConnected) PerdeColors.EmeraldBright else PerdeColors.TextPrimary,
                            modifier = Modifier.size(48.dp),
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = when (status) {
                            is TunnelStatus.Connected -> "KORUNUYOR"
                            is TunnelStatus.Connecting -> "BAĞLANIYOR"
                            is TunnelStatus.Error -> "TEKRAR DENE"
                            TunnelStatus.Disconnected -> "BAĞLAN"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = if (isConnected) PerdeColors.EmeraldBright else PerdeColors.TextPrimary,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = when (status) {
                            is TunnelStatus.Connected -> "Kesmek için dokun"
                            is TunnelStatus.Connecting -> "İptal için dokun"
                            else -> "Trafiği gizle"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = PerdeColors.TextSecondary,
                    )
                }
            }
        }

        // Dynamic status subtitle / connecting progress / error card
        when (status) {
            is TunnelStatus.Connecting -> {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = status.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = PerdeColors.AmberConnecting,
                    textAlign = TextAlign.Center,
                )
            }

            is TunnelStatus.Connected -> {
                val uptimeSec = ((nowMs - status.connectedAtEpochMs) / 1000L).coerceAtLeast(0L)
                val durationSuffix = if (status.connectDurationMs > 0L) " • ${status.connectDurationMs} ms" else ""
                val boostSuffix = if (status.activeSpeedBoost != SpeedBoostPreset.OFF) {
                    " • ${speedBoostPresetLabel(status.activeSpeedBoost)}"
                } else {
                    ""
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "${formatDuration(uptimeSec)} • ${status.activeEndpoint}$durationSuffix$boostSuffix",
                    style = MaterialTheme.typography.labelSmall,
                    color = PerdeColors.TextSecondary,
                )
            }

            is TunnelStatus.Error -> {
                Spacer(Modifier.height(12.dp))
                ErrorBanner(
                    message = status.message,
                    suggestImport = status.suggestImportFallback,
                    canLowerDataSaver = tunnelState.isBuiltinWarp &&
                        settings.dataSaverPreset.maxDpiPreset < DpiPreset.AGGRESSIVE,
                    canTryAggressiveDpi = tunnelState.isBuiltinWarp &&
                        settings.dpiPreset != DpiPreset.AGGRESSIVE &&
                        settings.dataSaverPreset.maxDpiPreset >= DpiPreset.AGGRESSIVE,
                    showAlwaysOnWarning = tunnelState.isAlwaysOn != true,
                    onRetry = onConnect,
                    onLowerDataSaver = onLowerDataSaverAndRetry,
                    onTryAggressiveDpi = onTryAggressiveDpiAndRetry,
                    onOpenProfiles = onOpenProfiles,
                    onOpenVpnSettings = {
                        runCatching {
                            context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS))
                        }
                    },
                )
            }

            TunnelStatus.Disconnected -> {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Sunucusuz, şifreli ve yüksek hızlı koruma hazır",
                    style = MaterialTheme.typography.bodySmall,
                    color = PerdeColors.TextMuted,
                    textAlign = TextAlign.Center,
                )
            }
        }

        Spacer(Modifier.height(22.dp))

        // Live Privacy Verification & Traffic Card
        PrivacyVerificationCard(
            tunnelState = tunnelState,
            revealIp = revealIp,
            onToggleRevealIp = { revealIp = !revealIp },
            onCopyIp = { ip ->
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("Perde IP", ip))
                onCopyMessage("Maskelenmiş IP kopyalandı.")
            },
            onRefreshVerification = onRefreshVerification,
            onMeasureLiveRtt = onMeasureLiveRtt,
            onFindLowestPingRoute = onFindLowestPingRoute,
            onCancelPingOptimization = onCancelPingOptimization,
        )

        Spacer(Modifier.height(14.dp))

        // Quick Action Chips Grid
        val tuning = settings.effectiveTuning()
        val effectiveDpi = settings.effectiveDpiPreset()
        val dpiChipValue = when {
            !tunnelState.isBuiltinWarp -> "Özel Profil"
            effectiveDpi != settings.dpiPreset -> "${dpiPresetLabel(settings.dpiPreset)} → ${dpiPresetLabel(effectiveDpi)}"
            else -> dpiPresetLabel(settings.dpiPreset)
        }
        val dnsChipValue = when {
            !tunnelState.isBuiltinWarp -> "Özel Profil"
            tuning.dnsOverriddenByDataSaver -> "AdGuard (Tasarruf)"
            tuning.dnsOverriddenBySpeedBoost -> "1.1.1.1 (Hızlandırma)"
            else -> dnsPresetShortLabel(settings.dnsPreset)
        }
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                QuickChipCard(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Rounded.Speed,
                    label = "Hızlandırma",
                    value = speedBoostPresetLabel(settings.speedBoostPreset),
                    enabled = true,
                    onClick = { showSpeedBoostDialog = true },
                )
                QuickChipCard(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Rounded.DataSaverOn,
                    label = "Veri Tasarrufu",
                    value = dataSaverPresetLabel(settings.dataSaverPreset),
                    enabled = true,
                    onClick = { showDataSaverDialog = true },
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                QuickChipCard(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Rounded.Bolt,
                    label = "DPI Modu",
                    value = dpiChipValue,
                    enabled = tunnelState.isBuiltinWarp,
                    onClick = { if (tunnelState.isBuiltinWarp) showDpiDialog = true },
                )
                QuickChipCard(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Rounded.Dns,
                    label = "DNS",
                    value = dnsChipValue,
                    enabled = tunnelState.isBuiltinWarp,
                    onClick = { if (tunnelState.isBuiltinWarp) showDnsDialog = true },
                )
            }
            val splitLabel = if (settings.appSplitMode == AppSplitMode.INCLUDE) "Yalnızca Seçililer" else "Hariç Tutulanlar"
            val splitValue = if (settings.appSplitMode == AppSplitMode.INCLUDE) {
                if (settings.includedPackages.isEmpty()) "Tüm uygulamalar" else "${settings.includedPackages.size} uygulama tünelde"
            } else {
                "${settings.excludedPackages.size} uygulama hariç"
            }
            QuickChipCard(
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Rounded.Apps,
                label = splitLabel,
                value = splitValue,
                enabled = true,
                onClick = onOpenExcludedApps,
            )
        }

        Spacer(Modifier.height(16.dp))
    }

    if (showSpeedBoostDialog) {
        SpeedBoostPickerDialog(
            current = settings.speedBoostPreset,
            dataSaverActive = settings.dataSaverPreset != DataSaverPreset.OFF,
            onDismiss = { showSpeedBoostDialog = false },
            onSelect = {
                onSelectSpeedBoostPreset(it)
                showSpeedBoostDialog = false
            },
        )
    }

    if (showDataSaverDialog) {
        DataSaverPickerDialog(
            current = settings.dataSaverPreset,
            onDismiss = { showDataSaverDialog = false },
            onSelect = {
                onSelectDataSaverPreset(it)
                showDataSaverDialog = false
            },
        )
    }

    if (showDpiDialog) {
        DpiQuickPickerDialog(
            current = settings.dpiPreset,
            maxAllowed = settings.dataSaverPreset.maxDpiPreset,
            onDismiss = { showDpiDialog = false },
            onSelect = {
                onSelectDpiPreset(it)
                showDpiDialog = false
            },
        )
    }

    if (showDnsDialog) {
        DnsQuickPickerDialog(
            current = settings.dnsPreset,
            overriddenByDataSaver = settings.isDnsOverriddenByDataSaver(),
            overriddenBySpeedBoost = settings.isDnsOverriddenBySpeedBoost(),
            onDismiss = { showDnsDialog = false },
            onSelect = { preset ->
                onSelectDnsPreset(preset, settings.customDns)
                showDnsDialog = false
            },
        )
    }
}

@Composable
private fun PrivacyVerificationCard(
    tunnelState: TunnelUiState,
    revealIp: Boolean,
    onToggleRevealIp: () -> Unit,
    onCopyIp: (String) -> Unit,
    onRefreshVerification: () -> Unit,
    onMeasureLiveRtt: () -> Unit,
    onFindLowestPingRoute: () -> Unit,
    onCancelPingOptimization: () -> Unit,
) {
    val isConnected = tunnelState.status is TunnelStatus.Connected
    val trace = tunnelState.trace

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(PerdeColors.SurfaceCard)
            .border(1.dp, PerdeColors.HairlineBorder, RoundedCornerShape(18.dp))
            .padding(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = if (isConnected) PerdeColors.EmeraldBright else PerdeColors.TextMuted,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = when {
                        !isConnected -> "Gizlilik Durumu"
                        !tunnelState.isBuiltinWarp -> "Özel Tünel Aktif"
                        trace?.warpState == WarpTraceState.PLUS -> "WARP+ Şifreli"
                        trace?.warpState == WarpTraceState.ON -> "WARP Şifreli"
                        tunnelState.traceLoading -> "Doğrulanıyor..."
                        else -> "Şifreli Tünel Aktif"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = PerdeColors.TextPrimary,
                )
            }

            if (isConnected) {
                if (trace != null && trace.colo.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(PerdeColors.EmeraldGlow.copy(alpha = 0.55f))
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = "${trace.colo} • ${trace.loc.ifBlank { "CF" }}",
                            style = MaterialTheme.typography.labelSmall,
                            color = PerdeColors.EmeraldBright,
                        )
                    }
                } else if (!tunnelState.traceLoading) {
                    TextButton(onClick = onRefreshVerification) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("IP'yi Kontrol Et", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        if (isConnected && trace != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(PerdeColors.SurfaceElevated)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Görünen IP Adresin",
                        style = MaterialTheme.typography.bodySmall,
                        color = PerdeColors.TextMuted,
                    )
                    Text(
                        text = if (revealIp) trace.ip else WarpParsers.maskIp(trace.ip),
                        style = MaterialTheme.typography.titleMedium,
                        color = PerdeColors.TextPrimary,
                    )
                }
                Row {
                    IconButton(onClick = onToggleRevealIp) {
                        Icon(
                            imageVector = if (revealIp) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = "IP Göster/Gizle",
                            tint = PerdeColors.TextSecondary,
                        )
                    }
                    IconButton(onClick = { onCopyIp(trace.ip) }) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "IP Kopyala",
                            tint = PerdeColors.TextSecondary,
                        )
                    }
                }
            }
        } else {
            Text(
                text = when {
                    !isConnected -> "Bağlandığında gerçek IP adresin maskelenir ve tüm cihaz trafiğin şifrelenir."
                    tunnelState.traceLoading -> "Tünel üzerinden şifreli çıkış doğrulanıyor..."
                    else -> "Özel profil bağlı. İstersen yukarıdan manuel IP doğrulaması yapabilirsin."
                },
                style = MaterialTheme.typography.bodySmall,
                color = PerdeColors.TextSecondary,
            )
        }

        Spacer(Modifier.height(12.dp))
        HorizontalDivider(color = PerdeColors.HairlineBorder)
        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TrafficStatBlock(
                label = "İndirme (↓)",
                total = formatBytes(tunnelState.stats.rxBytes),
                speed = "${formatBytes(tunnelState.rxBytesPerSec)}/sn",
                accent = PerdeColors.EmeraldBright,
            )
            TrafficStatBlock(
                label = "Yükleme (↑)",
                total = formatBytes(tunnelState.stats.txBytes),
                speed = "${formatBytes(tunnelState.txBytesPerSec)}/sn",
                accent = PerdeColors.TextPrimary,
            )
        }

        if (isConnected && tunnelState.isBuiltinWarp) {
            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = PerdeColors.HairlineBorder)
            Spacer(Modifier.height(10.dp))

            val rtt = tunnelState.rtt
            val pingOpt = tunnelState.pingOptimization
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when {
                            rtt != null -> {
                                val pop = rtt.colo.ifBlank { "CF" }
                                "Cloudflare ($pop) gecikmesi: ${rtt.medianMs} ms · ±${rtt.jitterMs} ms"
                            }
                            tunnelState.rttLoading -> "Tünel gecikmesi ölçülüyor..."
                            else -> "Cloudflare tünel gecikmesi ölçülmedi"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (rtt != null) PerdeColors.EmeraldBright else PerdeColors.TextSecondary,
                    )
                    if (rtt != null) {
                        Text(
                            text = "Gerçek oyun pingi = bu değer + Cloudflare → oyun sunucusu mesafesi",
                            style = MaterialTheme.typography.labelSmall,
                            color = PerdeColors.TextMuted,
                        )
                    }
                }
                if (pingOpt == null) {
                    TextButton(
                        enabled = !tunnelState.rttLoading,
                        onClick = onMeasureLiveRtt,
                    ) {
                        Text(
                            text = if (tunnelState.rttLoading) "Ölçülüyor" else "Ping Ölç",
                            style = MaterialTheme.typography.labelMedium,
                            color = PerdeColors.EmeraldBright,
                        )
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
            if (pingOpt != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(PerdeColors.SurfaceElevated)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = PerdeColors.EmeraldBright,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Yol taranıyor (${pingOpt.currentIndex}/${pingOpt.totalCandidates}) • ${pingOpt.testingEndpoint}",
                            style = MaterialTheme.typography.labelSmall,
                            color = PerdeColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    TextButton(onClick = onCancelPingOptimization) {
                        Text("İptal", style = MaterialTheme.typography.labelMedium, color = PerdeColors.AmberConnecting)
                    }
                }
            } else {
                OutlinedButton(
                    enabled = !tunnelState.rttLoading,
                    onClick = onFindLowestPingRoute,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Speed,
                        contentDescription = null,
                        tint = PerdeColors.EmeraldBright,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "En Düşük Pingli Yolu Bul (Maç Öncesi)",
                        style = MaterialTheme.typography.labelMedium,
                        color = PerdeColors.TextPrimary,
                    )
                }
            }
        }
    }
}

@Composable
private fun TrafficStatBlock(
    label: String,
    total: String,
    speed: String,
    accent: Color,
) {
    Column {
        Text(text = label, style = MaterialTheme.typography.bodySmall, color = PerdeColors.TextMuted)
        Spacer(Modifier.height(2.dp))
        Text(
            text = total,
            style = MaterialTheme.typography.titleMedium,
            color = accent,
            fontWeight = FontWeight.SemiBold,
        )
        Text(text = speed, style = MaterialTheme.typography.labelSmall, color = PerdeColors.TextSecondary)
    }
}

@Composable
private fun QuickChipCard(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    label: String,
    value: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(PerdeColors.SurfaceCard)
            .border(1.dp, PerdeColors.HairlineBorder, RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) PerdeColors.EmeraldBright else PerdeColors.TextMuted,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.height(6.dp))
        Text(text = label, style = MaterialTheme.typography.bodySmall, color = PerdeColors.TextMuted)
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = if (enabled) PerdeColors.TextPrimary else PerdeColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ErrorBanner(
    message: String,
    suggestImport: Boolean,
    canLowerDataSaver: Boolean,
    canTryAggressiveDpi: Boolean,
    showAlwaysOnWarning: Boolean,
    onRetry: () -> Unit,
    onLowerDataSaver: () -> Unit,
    onTryAggressiveDpi: () -> Unit,
    onOpenProfiles: () -> Unit,
    onOpenVpnSettings: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(PerdeColors.CrimsonGlow.copy(alpha = 0.5f))
            .border(1.dp, PerdeColors.CrimsonError.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = PerdeColors.CrimsonError,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = PerdeColors.TextPrimary,
            )
        }
        if (showAlwaysOnWarning) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Her Zaman Açık VPN kapalıysa bağlantı kurulamadığında cihaz trafiği şifresiz akabilir.",
                style = MaterialTheme.typography.labelSmall,
                color = PerdeColors.AmberConnecting,
            )
        }
        Spacer(Modifier.height(10.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = onRetry,
                colors = ButtonDefaults.buttonColors(containerColor = PerdeColors.EmeraldPrimary),
            ) {
                Text("Tekrar Dene", color = PerdeColors.ObsidianCanvas)
            }
            if (canLowerDataSaver) {
                OutlinedButton(onClick = onLowerDataSaver) {
                    Text("Veri Tasarrufunu Düşür", color = PerdeColors.EmeraldBright)
                }
            }
            if (canTryAggressiveDpi) {
                OutlinedButton(onClick = onTryAggressiveDpi) {
                    Text("Agresif DPI Dene", color = PerdeColors.EmeraldBright)
                }
            }
            if (suggestImport) {
                OutlinedButton(onClick = onOpenProfiles) {
                    Text(".conf İçe Aktar", color = PerdeColors.TextPrimary)
                }
            }
            if (showAlwaysOnWarning) {
                OutlinedButton(onClick = onOpenVpnSettings) {
                    Text("VPN Ayarları", color = PerdeColors.AmberConnecting)
                }
            }
        }
    }
}

@Composable
fun SpeedBoostPickerDialog(
    current: SpeedBoostPreset,
    dataSaverActive: Boolean,
    onDismiss: () -> Unit,
    onSelect: (SpeedBoostPreset) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PerdeColors.SurfaceCard,
        title = { Text("İnternet Hızlandırma Profili", color = PerdeColors.TextPrimary) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                SpeedBoostPreset.entries.forEach { preset ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSelect(preset) }
                            .padding(vertical = 6.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        RadioButton(
                            selected = preset == current,
                            onClick = { onSelect(preset) },
                            colors = RadioButtonDefaults.colors(selectedColor = PerdeColors.EmeraldPrimary),
                        )
                        Spacer(Modifier.width(6.dp))
                        Column(modifier = Modifier.padding(top = 6.dp)) {
                            Text(
                                text = speedBoostPresetLabel(preset),
                                color = PerdeColors.TextPrimary,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = speedBoostPresetDescription(preset),
                                style = MaterialTheme.typography.bodySmall,
                                color = PerdeColors.TextSecondary,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (dataSaverActive) {
                        "Not: Veri Tasarrufu açıkken DNS (AdGuard), DPI tavanı ve keepalive önceliği Veri Tasarrufu'nda kalır. Oyun oynarken AdGuard bazı oyun giriş/anti-cheat alanlarını engelleyebilir, Maksimum tasarruf ise keepalive'ı kapattığı için lobide beklerken bağlantıyı düşürebilir."
                    } else {
                        "Not: Gerçek ağ parametrelerini optimize eder. Doğrudan ISP rotası daha hızlı olan oyunlarda en düşük doğal ping için oyunu 'Uygulama Yönlendirme' ile tünel dışında bırakabilirsin."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = PerdeColors.TextMuted,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Kapat", color = PerdeColors.EmeraldBright) }
        },
    )
}

@Composable
fun DataSaverPickerDialog(
    current: DataSaverPreset,
    onDismiss: () -> Unit,
    onSelect: (DataSaverPreset) -> Unit,
) {
    val supportsMeteredFlag = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PerdeColors.SurfaceCard,
        title = { Text("Veri Tasarrufu Seviyesi", color = PerdeColors.TextPrimary) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                DataSaverPreset.entries.forEach { preset ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSelect(preset) }
                            .padding(vertical = 6.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        RadioButton(
                            selected = preset == current,
                            onClick = { onSelect(preset) },
                            colors = RadioButtonDefaults.colors(selectedColor = PerdeColors.EmeraldPrimary),
                        )
                        Spacer(Modifier.width(6.dp))
                        Column(modifier = Modifier.padding(top = 6.dp)) {
                            Text(
                                text = "Tasarruf: ${dataSaverPresetLabel(preset)}",
                                color = PerdeColors.TextPrimary,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = dataSaverPresetDescription(preset, supportsMeteredFlag),
                                style = MaterialTheme.typography.bodySmall,
                                color = PerdeColors.TextSecondary,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Not: DPI ve keepalive sınırı yalnızca Otomatik WARP için uygulanır. Özel .conf profillerinin kendi ayarları korunur.",
                    style = MaterialTheme.typography.labelSmall,
                    color = PerdeColors.TextMuted,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Kapat", color = PerdeColors.EmeraldBright) }
        },
    )
}

@Composable
fun DpiQuickPickerDialog(
    current: DpiPreset,
    maxAllowed: DpiPreset = DpiPreset.AGGRESSIVE,
    onDismiss: () -> Unit,
    onSelect: (DpiPreset) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PerdeColors.SurfaceCard,
        title = { Text("DPI Gizleme Seviyesi", color = PerdeColors.TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                DpiPreset.entries.forEach { preset ->
                    val aboveCap = preset.ordinal > maxAllowed.ordinal
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = !aboveCap) { onSelect(preset) }
                            .padding(vertical = 6.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = preset == current,
                            enabled = !aboveCap,
                            onClick = { onSelect(preset) },
                            colors = RadioButtonDefaults.colors(selectedColor = PerdeColors.EmeraldPrimary),
                        )
                        Spacer(Modifier.width(6.dp))
                        Column {
                            Text(
                                text = dpiPresetLabel(preset),
                                color = if (aboveCap) PerdeColors.TextMuted else PerdeColors.TextPrimary,
                            )
                            Text(
                                text = if (aboveCap) {
                                    "${dpiPresetDescription(preset)} • Veri Tasarrufu sınırı (${dpiPresetLabel(maxAllowed)}) üstünde"
                                } else {
                                    dpiPresetDescription(preset)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (aboveCap) PerdeColors.TextMuted else PerdeColors.TextSecondary,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Kapat", color = PerdeColors.EmeraldBright) }
        },
    )
}

@Composable
private fun DnsQuickPickerDialog(
    current: DnsPreset,
    overriddenByDataSaver: Boolean,
    overriddenBySpeedBoost: Boolean,
    onDismiss: () -> Unit,
    onSelect: (DnsPreset) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PerdeColors.SurfaceCard,
        title = { Text("DNS Sunucusu", color = PerdeColors.TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (overriddenByDataSaver) {
                    Text(
                        text = "Veri Tasarrufu aktifken reklam engelleme için AdGuard DNS kullanılır. Kendi Özel DNS'ini Ayarlar'dan tanımlarsan korunur.",
                        style = MaterialTheme.typography.bodySmall,
                        color = PerdeColors.EmeraldBright,
                    )
                    Spacer(Modifier.height(4.dp))
                } else if (overriddenBySpeedBoost) {
                    Text(
                        text = "Hızlandırma profili aktifken en düşük gecikme için Cloudflare 1.1.1.1 DNS önceliklenir. Özel DNS tanımlarsan korunur.",
                        style = MaterialTheme.typography.bodySmall,
                        color = PerdeColors.EmeraldBright,
                    )
                    Spacer(Modifier.height(4.dp))
                }
                listOf(
                    DnsPreset.CLOUDFLARE_FAST to "Cloudflare 1.1.1.1 (En Hızlı)",
                    DnsPreset.CLOUDFLARE_SECURITY to "Cloudflare Güvenlik (Zararlı Engel)",
                    DnsPreset.ADGUARD to "AdGuard (Reklam & İzleyici Engel)",
                ).forEach { (preset, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSelect(preset) }
                            .padding(vertical = 6.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = preset == current,
                            onClick = { onSelect(preset) },
                            colors = RadioButtonDefaults.colors(selectedColor = PerdeColors.EmeraldPrimary),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(label, color = PerdeColors.TextPrimary)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Kapat", color = PerdeColors.EmeraldBright) }
        },
    )
}

fun speedBoostPresetLabel(preset: SpeedBoostPreset): String = when (preset) {
    SpeedBoostPreset.OFF -> "Kapalı"
    SpeedBoostPreset.BALANCED -> "Dengeli"
    SpeedBoostPreset.FAST -> "Hızlı"
    SpeedBoostPreset.TURBO -> "Turbo"
    SpeedBoostPreset.GAMING -> "Oyun"
}

fun speedBoostPresetSummary(preset: SpeedBoostPreset): String = when (preset) {
    SpeedBoostPreset.OFF -> "Varsayılan zamanlama ve ayarlar"
    SpeedBoostPreset.BALANCED -> "1.1.1.1 DNS + hızlı el sıkışma kontrolü"
    SpeedBoostPreset.FAST -> "1.1.1.1 + hafif DPI başlangıcı + hızlı geçiş"
    SpeedBoostPreset.TURBO -> "En hızlı geçiş + 15sn sıcak keepalive"
    SpeedBoostPreset.GAMING -> "Stabil minimum ping • düşük rekey jitter + maç koruma"
}

fun speedBoostPresetDescription(preset: SpeedBoostPreset): String = when (preset) {
    SpeedBoostPreset.OFF ->
        "Standart zaman aşımı (4.5 sn), ağ geçiş kontrolü ve kullanıcının seçtiği DNS/DPI ayarları."

    SpeedBoostPreset.BALANCED ->
        "Cloudflare 1.1.1.1 DNS önceliği + daha hızlı yanıt denetimi (4.0 sn / 200 ms) ve 1.2 sn ağ geçiş tepkisi."

    SpeedBoostPreset.FAST ->
        "1.1.1.1 DNS + önce Hafif DPI (Jc=4) ile düşük ek yüklü bağlantı dener, operatör engellerse otomatik yükseltir. 3.5 sn zaman aşımı, 1.0 sn geçiş tepkisi."

    SpeedBoostPreset.TURBO ->
        "En agresif tepki süreleri (3.0 sn zaman aşımı, 0.75 sn ağ geçişi), Hafif DPI başlangıcı, 1.1.1.1 DNS ve 15 sn keepalive ile mobil/NAT kopma gecikmelerini azaltır."

    SpeedBoostPreset.GAMING ->
        "Oyun içi 2 dakikalık anahtar yenileme (rekey) ping sıçramalarını önlemek için Hafif DPI (Jc=4) ile başlar, 1.1.1.1 DNS ve 15 sn keepalive kullanır, kısa ağ dalgalanmalarında maç ortası gereksiz kopmayı önler (2.5 sn eşik). Bağlanınca gecikme ve jitter'ı ölçer; ana ekrandan 'En Düşük Pingli Yolu Bul' ile en yakın Cloudflare (örn. IST) aralığı seçilebilir."
}

fun dataSaverPresetLabel(preset: DataSaverPreset): String = when (preset) {
    DataSaverPreset.OFF -> "Kapalı"
    DataSaverPreset.LIGHT -> "Hafif"
    DataSaverPreset.BALANCED -> "Dengeli"
    DataSaverPreset.AGGRESSIVE -> "Agresif"
    DataSaverPreset.ULTRA -> "Maksimum"
}

fun dataSaverPresetSummary(
    preset: DataSaverPreset,
    supportsMeteredFlag: Boolean = true,
): String = when (preset) {
    DataSaverPreset.OFF -> "Tam performans, kısıtlama yok"
    DataSaverPreset.LIGHT -> "Reklam & izleyici DNS engeli"
    DataSaverPreset.BALANCED -> if (supportsMeteredFlag) {
        "Tarifeli ağ + AdGuard + DPI ≤ Dengeli"
    } else {
        "AdGuard + DPI ≤ Dengeli"
    }

    DataSaverPreset.AGGRESSIVE -> if (supportsMeteredFlag) {
        "Tarifeli ağ + AdGuard + DPI ≤ Hafif"
    } else {
        "AdGuard + DPI ≤ Hafif"
    }

    DataSaverPreset.ULTRA -> "Agresif + keepalive kapalı (pil & boşta daha az ek yük)"
}

fun dataSaverPresetDescription(
    preset: DataSaverPreset,
    supportsMeteredFlag: Boolean = true,
): String = when (preset) {
    DataSaverPreset.OFF ->
        "Standart kullanım. Wi-Fi sınırsız, mobil veri kendi ayarında kalır; DPI ve keepalive kısıtlanmaz."

    DataSaverPreset.LIGHT ->
        "AdGuard DNS ile reklam ve izleyicileri engeller (~%10–30 web/uygulama tasarrufu). Özel DNS korunur, DPI kısıtlanmaz."

    DataSaverPreset.BALANCED -> if (supportsMeteredFlag) {
        "AdGuard reklam engeli + VPN tarifeli (kotalı) ağ bildirilir (Wi-Fi dahil yedek/güncellemeleri kısar) + WARP DPI tavanı Dengeli."
    } else {
        "AdGuard reklam engeli + WARP DPI tavanı Dengeli. (Tarifeli ağ bildirimi Android 10+ gerektirir.)"
    }

    DataSaverPreset.AGGRESSIVE -> if (supportsMeteredFlag) {
        "Tarifeli ağ + AdGuard + WARP DPI gürültü paketleri Hafif (Jc=4) ile sınırlanır. Sıkı operatör DPI ağlarında bağlanma zorlaşabilir."
    } else {
        "AdGuard reklam engeli + WARP DPI gürültü paketleri Hafif (Jc=4) ile sınırlanır. Sıkı operatör DPI ağlarında bağlanma zorlaşabilir."
    }

    DataSaverPreset.ULTRA ->
        "Agresif + WARP keepalive kapatılır (boşta gereksiz yeniden el sıkışmaları keser, pil ve arka plan ek yükünü azaltır). Boşta bildirimler gecikebilir."
}

fun dpiPresetLabel(preset: DpiPreset): String = when (preset) {
    DpiPreset.OFF -> "Kapalı"
    DpiPreset.LIGHT -> "Hafif"
    DpiPreset.BALANCED -> "Dengeli"
    DpiPreset.AGGRESSIVE -> "Agresif"
}

fun dpiPresetDescription(preset: DpiPreset): String = when (preset) {
    DpiPreset.OFF -> "Standart WireGuard, ekstra gürültü paketi yok"
    DpiPreset.LIGHT -> "En düşük gecikme (Jc=4)"
    DpiPreset.BALANCED -> "Türkiye ağları için ideal hız/gizleme dengesi (Jc=40)"
    DpiPreset.AGGRESSIVE -> "Sıkı operatör DPI kısıtlamaları için (Jc=120)"
}

fun dnsPresetShortLabel(preset: DnsPreset): String = when (preset) {
    DnsPreset.CLOUDFLARE_FAST -> "1.1.1.1"
    DnsPreset.CLOUDFLARE_SECURITY -> "1.1.1.2"
    DnsPreset.ADGUARD -> "AdGuard"
    DnsPreset.CUSTOM -> "Özel"
}

fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return "%.1f KB".format(kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return "%.2f MB".format(mb)
    val gb = mb / 1024.0
    return "%.2f GB".format(gb)
}

fun formatDuration(seconds: Long): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) "%02d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}
