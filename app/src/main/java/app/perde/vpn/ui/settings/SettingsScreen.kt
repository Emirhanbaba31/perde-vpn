package app.perde.vpn.ui.settings

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DataSaverOn
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.perde.vpn.core.tunnel.AppSettings
import app.perde.vpn.core.tunnel.AppSplitMode
import app.perde.vpn.core.tunnel.DataSaverPreset
import app.perde.vpn.core.tunnel.DnsPreset
import app.perde.vpn.core.tunnel.DpiPreset
import app.perde.vpn.core.tunnel.SpeedBoostPreset
import app.perde.vpn.core.tunnel.TunnelStatus
import app.perde.vpn.core.tunnel.TunnelUiState
import app.perde.vpn.core.tunnel.WarpIdentity
import app.perde.vpn.core.tunnel.WorkingEndpointRecord
import app.perde.vpn.ui.home.DataSaverPickerDialog
import app.perde.vpn.ui.home.DpiQuickPickerDialog
import app.perde.vpn.ui.home.SpeedBoostPickerDialog
import app.perde.vpn.ui.home.dataSaverPresetLabel
import app.perde.vpn.ui.home.dataSaverPresetSummary
import app.perde.vpn.ui.home.dnsPresetShortLabel
import app.perde.vpn.ui.home.dpiPresetDescription
import app.perde.vpn.ui.home.dpiPresetLabel
import app.perde.vpn.ui.home.speedBoostPresetLabel
import app.perde.vpn.ui.home.speedBoostPresetSummary
import app.perde.vpn.ui.theme.PerdeColors

@Composable
fun SettingsScreen(
    tunnelState: TunnelUiState,
    settings: AppSettings,
    warpIdentity: WarpIdentity?,
    networkMemory: Map<String, WorkingEndpointRecord>,
    onOpenExcludedApps: () -> Unit,
    onOpenLogs: () -> Unit,
    onSelectDpiPreset: (DpiPreset) -> Unit,
    onSelectDataSaverPreset: (DataSaverPreset) -> Unit,
    onSelectSpeedBoostPreset: (SpeedBoostPreset) -> Unit,
    onSelectDns: (DnsPreset, String) -> Unit,
    onToggleLanBypass: (Boolean) -> Unit,
    onClearNetworkMemory: () -> Unit,
    onRefreshWarpIdentity: () -> Unit,
    onApplyWarpPlusLicense: (String) -> Unit,
) {
    val context = LocalContext.current
    var showDnsDialog by remember { mutableStateOf(false) }
    var showDpiDialog by remember { mutableStateOf(false) }
    var showDataSaverDialog by remember { mutableStateOf(false) }
    var showSpeedBoostDialog by remember { mutableStateOf(false) }
    var showLicenseDialog by remember { mutableStateOf(false) }
    var showResetConfirm by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = "Ayarlar",
            style = MaterialTheme.typography.headlineSmall,
            color = PerdeColors.TextPrimary,
            fontWeight = FontWeight.Bold,
        )

        // Section 1: Tunnel & Routing
        SettingsSectionCard(title = "TÜNEL VE YÖNLENDİRME") {
            val appRoutingSubtitle = if (settings.appSplitMode == AppSplitMode.INCLUDE) {
                if (settings.includedPackages.isEmpty()) {
                    "Yalnızca Seçililer modu • Henüz seçim yok (tüm cihaz tünelde)"
                } else {
                    "Yalnızca seçilen ${settings.includedPackages.size} uygulama VPN tünelinden geçer"
                }
            } else {
                "Banka, e-Devlet veya oyunları tünel dışında bırak (${settings.excludedPackages.size} seçili)"
            }
            SettingsRow(
                icon = Icons.Rounded.Apps,
                title = "Uygulama Yönlendirme",
                subtitle = appRoutingSubtitle,
                onClick = onOpenExcludedApps,
            )
            SectionDivider()
            val tuning = settings.effectiveTuning()
            val dnsSubtitle = when {
                tuning.dnsOverriddenByDataSaver ->
                    "AdGuard (Veri Tasarrufu) • ${tuning.dnsServers.joinToString(", ")}"
                tuning.dnsOverriddenBySpeedBoost ->
                    "1.1.1.1 (Hızlandırma) • ${tuning.dnsServers.joinToString(", ")}"
                else ->
                    "${dnsPresetShortLabel(settings.dnsPreset)} (${tuning.dnsServers.joinToString(", ")})"
            }
            SettingsRow(
                icon = Icons.Rounded.Dns,
                title = "DNS Sunucusu",
                subtitle = dnsSubtitle,
                onClick = { showDnsDialog = true },
            )
            SectionDivider()
            val effectiveDpi = settings.effectiveDpiPreset()
            val dpiSubtitle = if (effectiveDpi != settings.dpiPreset) {
                "${dpiPresetLabel(settings.dpiPreset)} → ${dpiPresetLabel(effectiveDpi)} (Veri Tasarrufu sınırı)"
            } else {
                "${dpiPresetLabel(settings.dpiPreset)} • ${dpiPresetDescription(settings.dpiPreset)}"
            }
            SettingsRow(
                icon = Icons.Rounded.Bolt,
                title = "DPI Gizleme Seviyesi",
                subtitle = dpiSubtitle,
                onClick = { showDpiDialog = true },
            )
            SectionDivider()
            SettingsRow(
                icon = Icons.Rounded.Speed,
                title = "İnternet Hızlandırma",
                subtitle = "${speedBoostPresetLabel(settings.speedBoostPreset)} • ${speedBoostPresetSummary(settings.speedBoostPreset)}",
                onClick = { showSpeedBoostDialog = true },
            )
            SectionDivider()
            SettingsRow(
                icon = Icons.Rounded.DataSaverOn,
                title = "Veri Tasarrufu",
                subtitle = "${dataSaverPresetLabel(settings.dataSaverPreset)} • ${
                    dataSaverPresetSummary(
                        preset = settings.dataSaverPreset,
                        supportsMeteredFlag = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q,
                    )
                }",
                onClick = { showDataSaverDialog = true },
            )
            SectionDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lan,
                    contentDescription = null,
                    tint = PerdeColors.EmeraldBright,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Yerel Ağ (LAN) İstisnası", color = PerdeColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Ev modemi, yazıcı ve Chromecast erişimini açık tut",
                        color = PerdeColors.TextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(
                    checked = settings.lanBypassEnabled,
                    onCheckedChange = onToggleLanBypass,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = PerdeColors.ObsidianCanvas,
                        checkedTrackColor = PerdeColors.EmeraldPrimary,
                    ),
                )
            }
        }

        // Section 2: Real Android OS Kill Switch Guide
        SettingsSectionCard(title = "SIZINTI KORUMASI (ANDROİD SİSTEM)") {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = PerdeColors.EmeraldBright,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "Her Zaman Açık VPN & Kilitli Mod",
                        style = MaterialTheme.typography.titleMedium,
                        color = PerdeColors.TextPrimary,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Gerçek ve sızıntısız Kill Switch yalnızca Android işletim sistemi seviyesinde garanti edilir. Aynı zamanda telefon yeniden başladığında Perde'yi otomatik başlatır:",
                    style = MaterialTheme.typography.bodySmall,
                    color = PerdeColors.TextSecondary,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "1. Aşağıdaki düğmeyle Android VPN ayarlarını açın ve Perde'nin yanındaki dişliye dokunun.\n2. \"Her zaman açık VPN\" ve \"VPN olmadan bağlantıları engelle\" seçeneklerini açın.",
                    style = MaterialTheme.typography.bodySmall,
                    color = PerdeColors.TextPrimary,
                )
                Spacer(Modifier.height(10.dp))

                val liveStatusText = if (tunnelState.status is TunnelStatus.Connected) {
                    val ao = when (tunnelState.isAlwaysOn) {
                        true -> "Açık"
                        false -> "Kapalı"
                        null -> "Bilinmiyor"
                    }
                    val lk = when (tunnelState.isLockdown) {
                        true -> "Açık"
                        false -> "Kapalı"
                        null -> "Bilinmiyor"
                    }
                    "Canlı Sistem Durumu: Her Zaman Açık ($ao) • Kilitli Mod ($lk)"
                } else {
                    "Canlı sistem durumunu görmek için bağlanın veya doğrudan ayarları açın."
                }
                Text(
                    text = liveStatusText,
                    style = MaterialTheme.typography.labelSmall,
                    color = PerdeColors.EmeraldBright,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        runCatching {
                            context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS))
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Android VPN Ayarlarını Aç", color = PerdeColors.EmeraldBright)
                }
            }
        }

        // Section 3: Network Memory & WARP Identity
        SettingsSectionCard(title = "AĞ HAFIZASI VE WARP KİMLİĞİ") {
            SettingsRow(
                icon = Icons.Rounded.Memory,
                title = "Ağ Hafızasını Temizle",
                subtitle = if (networkMemory.isEmpty()) {
                    "Henüz kayıtlı ağ yolu yok"
                } else {
                    "${networkMemory.size} ağ için en hızlı yol hatırlanıyor"
                },
                onClick = onClearNetworkMemory,
            )
            SectionDivider()
            SettingsRow(
                icon = Icons.Rounded.Key,
                title = "WARP+ Lisans Anahtarı (İsteğe Bağlı)",
                subtitle = if (warpIdentity?.warpPlus == true) {
                    "WARP+ etkin"
                } else {
                    "Mevcut bir WARP+ anahtarın varsa buradan bağla"
                },
                onClick = { showLicenseDialog = true },
            )
            SectionDivider()
            SettingsRow(
                icon = Icons.Rounded.Refresh,
                title = "WARP Kimliğini Yenile",
                subtitle = "Yeni anahtar çiftiyle anonim kayıt al (eski kimlik güvenli kalır)",
                onClick = { showResetConfirm = true },
            )
        }

        // Section 4: Diagnostics
        SettingsSectionCard(title = "TANI") {
            SettingsRow(
                icon = Icons.Rounded.Terminal,
                title = "Bağlantı Günlüğü",
                subtitle = "Özel anahtar ve token'lar otomatik maskelenir • Sıfır analitik",
                onClick = onOpenLogs,
            )
        }

        Spacer(Modifier.height(12.dp))
    }

    if (showDnsDialog) {
        DnsSettingsDialog(
            currentPreset = settings.dnsPreset,
            currentCustomDns = settings.customDns,
            overriddenByDataSaver = settings.isDnsOverriddenByDataSaver(),
            overriddenBySpeedBoost = settings.isDnsOverriddenBySpeedBoost(),
            onDismiss = { showDnsDialog = false },
            onSave = { preset, custom ->
                onSelectDns(preset, custom)
                showDnsDialog = false
            },
        )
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

    if (showLicenseDialog) {
        var licenseInput by remember { mutableStateOf(warpIdentity?.licenseKey.orEmpty()) }
        AlertDialog(
            onDismissRequest = { showLicenseDialog = false },
            containerColor = PerdeColors.SurfaceCard,
            title = { Text("WARP+ Lisans Anahtarı", color = PerdeColors.TextPrimary) },
            text = {
                OutlinedTextField(
                    value = licenseInput,
                    onValueChange = { licenseInput = it },
                    label = { Text("Örn: xxxxxxxx-xxxxxxxx-xxxxxxxx") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onApplyWarpPlusLicense(licenseInput)
                        showLicenseDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PerdeColors.EmeraldPrimary),
                ) {
                    Text("Uygula", color = PerdeColors.ObsidianCanvas)
                }
            },
            dismissButton = {
                TextButton(onClick = { showLicenseDialog = false }) { Text("İptal", color = PerdeColors.TextSecondary) }
            },
        )
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            containerColor = PerdeColors.SurfaceCard,
            title = { Text("WARP Kimliğini Yenile", color = PerdeColors.TextPrimary) },
            text = {
                Text(
                    "Cihazda yeni bir Curve25519 anahtar çifti üretilip Cloudflare'dan taze anonim WARP kaydı alınacak. İşlem başarısız olursa mevcut kimliğin korunur.",
                    color = PerdeColors.TextSecondary,
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRefreshWarpIdentity()
                        showResetConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PerdeColors.EmeraldPrimary),
                ) {
                    Text("Yenile", color = PerdeColors.ObsidianCanvas)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) { Text("İptal", color = PerdeColors.TextSecondary) }
            },
        )
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            color = PerdeColors.TextMuted,
            modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(PerdeColors.SurfaceCard)
                .border(1.dp, PerdeColors.HairlineBorder, RoundedCornerShape(16.dp)),
        ) {
            content()
        }
    }
}

@Composable
private fun SettingsRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = PerdeColors.EmeraldBright,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = PerdeColors.TextPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = PerdeColors.TextSecondary)
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = PerdeColors.TextMuted,
        )
    }
}

@Composable
private fun SectionDivider() {
    HorizontalDivider(
        color = PerdeColors.HairlineBorder,
        modifier = Modifier.padding(horizontal = 14.dp),
    )
}

@Composable
private fun DnsSettingsDialog(
    currentPreset: DnsPreset,
    currentCustomDns: String,
    overriddenByDataSaver: Boolean,
    overriddenBySpeedBoost: Boolean,
    onDismiss: () -> Unit,
    onSave: (DnsPreset, String) -> Unit,
) {
    var selected by remember { mutableStateOf(currentPreset) }
    var customInput by remember { mutableStateOf(currentCustomDns) }
    val customValid = selected != DnsPreset.CUSTOM || customInput
        .split(",", ";", " ")
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .let { it.isNotEmpty() && it.all(AppSettings::isLikelyIpLiteral) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PerdeColors.SurfaceCard,
        title = { Text("DNS Sunucusu", color = PerdeColors.TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (overriddenByDataSaver) {
                    Text(
                        text = "Veri Tasarrufu aktifken reklam engelleme için AdGuard DNS uygulanır; Özel DNS seçersen kendi DNS'in korunur.",
                        style = MaterialTheme.typography.bodySmall,
                        color = PerdeColors.EmeraldBright,
                    )
                    Spacer(Modifier.height(4.dp))
                } else if (overriddenBySpeedBoost) {
                    Text(
                        text = "İnternet Hızlandırma aktifken en düşük gecikme için Cloudflare 1.1.1.1 DNS önceliklenir; Özel DNS seçersen korunur.",
                        style = MaterialTheme.typography.bodySmall,
                        color = PerdeColors.EmeraldBright,
                    )
                    Spacer(Modifier.height(4.dp))
                }
                listOf(
                    DnsPreset.CLOUDFLARE_FAST to "Cloudflare 1.1.1.1 (En Hızlı)",
                    DnsPreset.CLOUDFLARE_SECURITY to "Cloudflare Güvenlik (1.1.1.2)",
                    DnsPreset.ADGUARD to "AdGuard Reklam Engelleyici",
                    DnsPreset.CUSTOM to "Özel DNS (IPv4 / IPv6)",
                ).forEach { (preset, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selected = preset }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = selected == preset,
                            onClick = { selected = preset },
                            colors = RadioButtonDefaults.colors(selectedColor = PerdeColors.EmeraldPrimary),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(label, color = PerdeColors.TextPrimary)
                    }
                }
                if (selected == DnsPreset.CUSTOM) {
                    OutlinedTextField(
                        value = customInput,
                        onValueChange = { customInput = it },
                        label = { Text("Örn: 9.9.9.9, 149.112.112.112") },
                        isError = !customValid,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = customValid,
                onClick = { onSave(selected, customInput) },
                colors = ButtonDefaults.buttonColors(containerColor = PerdeColors.EmeraldPrimary),
            ) {
                Text("Kaydet", color = PerdeColors.ObsidianCanvas)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("İptal", color = PerdeColors.TextSecondary) }
        },
    )
}
