package app.perde.vpn.ui.profiles

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.perde.vpn.core.tunnel.BUILTIN_WARP_ID
import app.perde.vpn.core.tunnel.CustomProfile
import app.perde.vpn.core.tunnel.ImportResult
import app.perde.vpn.core.tunnel.PcWarpBundleEntry
import app.perde.vpn.core.tunnel.WarpIdentity
import app.perde.vpn.service.PcBundleShareHelper
import app.perde.vpn.service.QrCodeHelper
import app.perde.vpn.ui.theme.PerdeColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException

private const val MAX_CONF_IMPORT_BYTES = 64 * 1024

@Composable
fun ProfilesScreen(
    activeProfileId: String,
    warpIdentity: WarpIdentity?,
    pcWarpIdentity: WarpIdentity?,
    pcBundleLoading: Boolean,
    customProfiles: List<CustomProfile>,
    onSelectProfile: (String) -> Unit,
    onImportConfig: (String, String?) -> ImportResult,
    onDeleteProfile: (String) -> Unit,
    onBuildExportConf: (String) -> Pair<String, String>?,
    onPreparePcBundle: ((List<PcWarpBundleEntry>) -> Unit) -> Unit,
    onRefreshPcIdentity: () -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var showPasteDialog by remember { mutableStateOf(false) }
    var qrExportPayload by remember { mutableStateOf<Triple<String, String, Boolean>?>(null) }
    var pcBundleReady by remember { mutableStateOf<List<PcWarpBundleEntry>?>(null) }
    var showRefreshPcConfirm by remember { mutableStateOf(false) }
    var hasCachedPcExport by remember { mutableStateOf(PcBundleShareHelper.hasCachedExports(context)) }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                PcBundleShareHelper.clearStaleCachedExports(context)
                hasCachedPcExport = PcBundleShareHelper.hasCachedExports(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val openConfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(4096)
                        var total = 0
                        while (true) {
                            val read = input.read(buf)
                            if (read < 0) break
                            total += read
                            if (total > MAX_CONF_IMPORT_BYTES) {
                                throw IOException("Dosya çok büyük (en fazla 64 KB .conf dosyası desteklenir).")
                            }
                            out.write(buf, 0, read)
                        }
                        out.toByteArray()
                    } ?: throw IOException("Dosya açılamadı.")
                    val content = bytes.toString(Charsets.UTF_8)
                    val fileName = uri.lastPathSegment?.substringAfterLast("/")?.removeSuffix(".conf")
                    content to fileName
                }
            }
            result.onSuccess { (content, fileName) ->
                onImportConfig(content, fileName)
            }.onFailure {
                onShowMessage("Dosya okunamadı: ${it.message}")
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        Text(
            text = "Profiller",
            style = MaterialTheme.typography.headlineSmall,
            color = PerdeColors.TextPrimary,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "Sunucusuz otomatik WARP veya kendi WireGuard / AmneziaWG yapılandırman",
            style = MaterialTheme.typography.bodySmall,
            color = PerdeColors.TextSecondary,
        )

        Spacer(Modifier.height(16.dp))

        // Import Action Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ImportActionChip(
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.FileOpen,
                label = ".conf Dosya",
                onClick = { openConfLauncher.launch(arrayOf("text/*", "application/octet-stream", "*/*")) },
            )
            ImportActionChip(
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.QrCodeScanner,
                label = "QR Tara",
                onClick = {
                    val activity = context as? Activity
                    if (activity == null) {
                        onShowMessage("QR tarayıcı açılamadı.")
                    } else {
                        QrCodeHelper.scanQrCode(
                            activity = activity,
                            onResult = { raw -> onImportConfig(raw, null) },
                            onUnavailable = {
                                onShowMessage("Bu cihazda Google QR servisi yok; .conf dosyası veya yapıştırma kullanabilirsin.")
                                showPasteDialog = true
                            },
                            onError = onShowMessage,
                        )
                    }
                },
            )
            ImportActionChip(
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.ContentPaste,
                label = "Yapıştır",
                onClick = { showPasteDialog = true },
            )
        }

        Spacer(Modifier.height(16.dp))

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Built-in WARP Card
            item {
                val selected = activeProfileId == BUILTIN_WARP_ID
                ProfileCard(
                    title = if (warpIdentity?.warpPlus == true) "Otomatik WARP+" else "Otomatik WARP",
                    subtitle = if (warpIdentity != null) {
                        "Cloudflare Anycast • AmneziaWG DPI Korumalı"
                    } else {
                        "İlk bağlantıda otomatik anonim kayıt oluşturulur"
                    },
                    isBuiltin = true,
                    selected = selected,
                    onClick = { onSelectProfile(BUILTIN_WARP_ID) },
                    onShare = {
                        val exported = onBuildExportConf(BUILTIN_WARP_ID)
                        if (exported == null) {
                            onShowMessage("Dışa aktarmak için önce WARP'a bir kez bağlanın.")
                        } else {
                            onShowMessage("Not: Bu kimlik telefonla ortak; aynı anda iki cihazda kullanma. PC için aşağıdaki PC Paketini kullan.")
                            shareConfText(context, exported.first, exported.second)
                        }
                    },
                    onShowQr = {
                        val exported = onBuildExportConf(BUILTIN_WARP_ID)
                        if (exported == null) {
                            onShowMessage("QR oluşturmak için önce WARP'a bir kez bağlanın.")
                        } else {
                            qrExportPayload = Triple(exported.first, exported.second, true)
                        }
                    },
                    onDelete = null,
                )
            }

            // Dedicated Windows PC Bundle Card (Zero-Admin Option A1)
            item {
                PcWarpBundleCard(
                    hasPcIdentity = pcWarpIdentity != null,
                    hasCachedExport = hasCachedPcExport,
                    loading = pcBundleLoading,
                    onCreateAndShare = {
                        onPreparePcBundle { entries ->
                            pcBundleReady = entries
                        }
                    },
                    onRefreshPcIdentity = { showRefreshPcConfirm = true },
                    onClearCachedExport = {
                        PcBundleShareHelper.clearCachedExports(context)
                        hasCachedPcExport = PcBundleShareHelper.hasCachedExports(context)
                        onShowMessage("Geçici PC .conf dosyaları önbellekten temizlendi.")
                    },
                )
            }

            if (customProfiles.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "ÖZEL PROFİLLER (${customProfiles.size})",
                        style = MaterialTheme.typography.labelSmall,
                        color = PerdeColors.TextMuted,
                    )
                }
            }

            items(customProfiles, key = { it.id }) { profile ->
                ProfileCard(
                    title = profile.name,
                    subtitle = "WireGuard / AmneziaWG özel yapılandırma",
                    isBuiltin = false,
                    selected = activeProfileId == profile.id,
                    onClick = { onSelectProfile(profile.id) },
                    onShare = {
                        onBuildExportConf(profile.id)?.let { (name, conf) ->
                            shareConfText(context, name, conf)
                        }
                    },
                    onShowQr = {
                        onBuildExportConf(profile.id)?.let { (name, conf) ->
                            qrExportPayload = Triple(name, conf, false)
                        }
                    },
                    onDelete = { onDeleteProfile(profile.id) },
                )
            }
        }
    }

    if (showPasteDialog) {
        PasteConfDialog(
            onDismiss = { showPasteDialog = false },
            onImport = { name, raw ->
                val res = onImportConfig(raw, name)
                if (res is ImportResult.Valid) {
                    showPasteDialog = false
                }
            },
        )
    }

    qrExportPayload?.let { (fileName, confText, isBuiltinWarpExport) ->
        QrExportDialog(
            title = fileName,
            confText = confText,
            showSharedPhoneIdentityWarning = isBuiltinWarpExport,
            onDismiss = { qrExportPayload = null },
            onShareText = { shareConfText(context, fileName, confText) },
        )
    }

    pcBundleReady?.let { entries ->
        PcBundleReadyDialog(
            entries = entries,
            onDismiss = { pcBundleReady = null },
            onShareFiles = {
                PcBundleShareHelper.shareBundle(context, entries)
                    .onSuccess {
                        hasCachedPcExport = PcBundleShareHelper.hasCachedExports(context)
                    }
                    .onFailure { onShowMessage("Paket paylaşılamadı: ${it.message}") }
            },
        )
    }

    if (showRefreshPcConfirm) {
        AlertDialog(
            onDismissRequest = { showRefreshPcConfirm = false },
            containerColor = PerdeColors.SurfaceCard,
            title = { Text("PC WARP Kimliğini Yenile", color = PerdeColors.TextPrimary) },
            text = {
                Text(
                    "Yalnızca bilgisayar (PC) paketi için yeni bir WARP anahtar çifti oluşturulur. Telefonunun aktif WARP kimliği ve bağlantısı etkilenmez.",
                    color = PerdeColors.TextSecondary,
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showRefreshPcConfirm = false
                        onRefreshPcIdentity()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PerdeColors.EmeraldPrimary),
                ) {
                    Text("Yenile", color = PerdeColors.ObsidianCanvas)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRefreshPcConfirm = false }) {
                    Text("İptal", color = PerdeColors.TextSecondary)
                }
            },
        )
    }
}

@Composable
private fun ImportActionChip(
    modifier: Modifier = Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(PerdeColors.SurfaceCard)
            .border(1.dp, PerdeColors.HairlineBorder, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = PerdeColors.EmeraldBright,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = PerdeColors.TextPrimary,
        )
    }
}

@Composable
private fun ProfileCard(
    title: String,
    subtitle: String,
    isBuiltin: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onShare: () -> Unit,
    onShowQr: () -> Unit,
    onDelete: (() -> Unit)?,
) {
    val borderColor = if (selected) PerdeColors.EmeraldPrimary else PerdeColors.HairlineBorder

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(PerdeColors.SurfaceCard)
            .border(if (selected) 1.5.dp else 1.dp, borderColor, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(
                        if (selected) PerdeColors.EmeraldGlow.copy(alpha = 0.65f)
                        else PerdeColors.SurfaceElevated,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isBuiltin) Icons.Rounded.Shield else Icons.Rounded.VpnKey,
                    contentDescription = null,
                    tint = if (selected) PerdeColors.EmeraldBright else PerdeColors.TextSecondary,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = PerdeColors.TextPrimary,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = PerdeColors.TextSecondary,
                )
            }
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Seçili",
                    tint = PerdeColors.EmeraldPrimary,
                    modifier = Modifier.size(22.dp),
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onShowQr) {
                Icon(
                    imageVector = Icons.Rounded.QrCode2,
                    contentDescription = "QR Göster",
                    tint = PerdeColors.TextSecondary,
                )
            }
            IconButton(onClick = onShare) {
                Icon(
                    imageVector = Icons.Rounded.Share,
                    contentDescription = ".conf Paylaş",
                    tint = PerdeColors.TextSecondary,
                )
            }
            if (onDelete != null) {
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Sil",
                        tint = PerdeColors.CrimsonError,
                    )
                }
            }
        }
    }
}

@Composable
private fun PasteConfDialog(
    onDismiss: () -> Unit,
    onImport: (String?, String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var rawText by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PerdeColors.SurfaceCard,
        title = { Text(".conf Yapıştır", color = PerdeColors.TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Profil Adı (isteğe bağlı)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = rawText,
                    onValueChange = { rawText = it },
                    label = { Text("[Interface] ... [Peer] ...") },
                    minLines = 5,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onImport(name.takeIf { it.isNotBlank() }, rawText) },
                colors = ButtonDefaults.buttonColors(containerColor = PerdeColors.EmeraldPrimary),
            ) {
                Text("İçe Aktar", color = PerdeColors.ObsidianCanvas)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("İptal", color = PerdeColors.TextSecondary) }
        },
    )
}

@Composable
private fun PcWarpBundleCard(
    hasPcIdentity: Boolean,
    hasCachedExport: Boolean,
    loading: Boolean,
    onCreateAndShare: () -> Unit,
    onRefreshPcIdentity: () -> Unit,
    onClearCachedExport: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(PerdeColors.SurfaceCard)
            .border(1.dp, PerdeColors.HairlineBorder, RoundedCornerShape(16.dp))
            .padding(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(PerdeColors.EmeraldGlow.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Computer,
                    contentDescription = null,
                    tint = PerdeColors.EmeraldBright,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "PC için WARP Paketi (En Düşük Risk)",
                    style = MaterialTheme.typography.titleMedium,
                    color = PerdeColors.TextPrimary,
                )
                Text(
                    text = if (hasPcIdentity) {
                        "Ayrı PC kimliği hazır • Resmi imzalı AmneziaWG for Windows için 3 yedekli profil"
                    } else {
                        "Telefon kimliğinden ayrı PC kimliği oluşturur; PC'ye imzasız uygulama kurmadan resmi AmneziaWG ile kullan"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = PerdeColors.TextSecondary,
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                enabled = !loading,
                onClick = onCreateAndShare,
                colors = ButtonDefaults.buttonColors(containerColor = PerdeColors.EmeraldPrimary),
                modifier = Modifier.weight(1f),
            ) {
                if (loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = PerdeColors.ObsidianCanvas,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Hazırlanıyor...", color = PerdeColors.ObsidianCanvas)
                } else {
                    Text(
                        text = if (hasPcIdentity) "3 Profili Paylaş" else "PC Paketi Oluştur",
                        color = PerdeColors.ObsidianCanvas,
                    )
                }
            }
            if (hasPcIdentity) {
                OutlinedButton(
                    enabled = !loading,
                    onClick = onRefreshPcIdentity,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "PC Kimliğini Yenile",
                        tint = PerdeColors.TextSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Yenile", color = PerdeColors.TextSecondary)
                }
            }
        }
        if (hasCachedExport) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = onClearCachedExport,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = null,
                    tint = PerdeColors.AmberConnecting,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Paylaşılan Geçici .conf Dosyalarını Sil",
                    color = PerdeColors.AmberConnecting,
                )
            }
        }
    }
}

@Composable
private fun PcBundleReadyDialog(
    entries: List<PcWarpBundleEntry>,
    onDismiss: () -> Unit,
    onShareFiles: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PerdeColors.SurfaceCard,
        title = { Text("PC WARP Paketi Hazır (3 Profil)", color = PerdeColors.TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Telefon kimliğinden tamamen ayrı bir PC kimliğiyle 3 farklı yol üretildi:",
                    style = MaterialTheme.typography.bodySmall,
                    color = PerdeColors.TextSecondary,
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(PerdeColors.SurfaceElevated)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    entries.forEach { e ->
                        Text(
                            text = "• ${e.fileName} (${e.endpoint})",
                            style = MaterialTheme.typography.labelSmall,
                            color = PerdeColors.EmeraldBright,
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(PerdeColors.AmberGlow.copy(alpha = 0.45f))
                        .border(1.dp, PerdeColors.AmberConnecting.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                        .padding(10.dp),
                ) {
                    Text(
                        text = "Güvenlik Uyarısı: Bu .conf dosyaları düz metin gizli anahtar (PrivateKey) içerir. Yalnızca Quick Share veya USB kullan; aktarım bitince geçici dosyaları sil.",
                        style = MaterialTheme.typography.labelSmall,
                        color = PerdeColors.AmberConnecting,
                    )
                }
                Text(
                    text = "1. PC'ye resmi imzalı AmneziaWG for Windows'u kur.\n" +
                        "2. Dosyaları Quick Share veya USB ile aktar (WhatsApp, e-posta veya bulut kullanma).\n" +
                        "3. AmneziaWG'de 3 .conf dosyasını içe aktar, sonra İndirilenler'deki .conf dosyalarını sil.\n" +
                        "4. Perde-1 10 sn içinde bağlanmazsa Perde-2 veya Perde-3'ü aç (aynı anda sadece 1 tünel açık olsun).\n" +
                        "5. Tam tünel (0.0.0.0/0) sayesinde Windows Kill Switch ve DNS koruması otomatik açık; bağlıyken yerel yazıcı/NAS erişimi kapalı olur.",
                    style = MaterialTheme.typography.bodySmall,
                    color = PerdeColors.TextPrimary,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onShareFiles,
                colors = ButtonDefaults.buttonColors(containerColor = PerdeColors.EmeraldPrimary),
            ) {
                Text("Dosyaları Paylaş", color = PerdeColors.ObsidianCanvas)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Kapat", color = PerdeColors.TextSecondary) }
        },
    )
}

@Composable
private fun QrExportDialog(
    title: String,
    confText: String,
    showSharedPhoneIdentityWarning: Boolean,
    onDismiss: () -> Unit,
    onShareText: () -> Unit,
) {
    val qrBitmap = remember(confText) {
        runCatching { QrCodeHelper.generateQrBitmap(confText, 512) }.getOrNull()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PerdeColors.SurfaceCard,
        title = { Text("QR Dışa Aktarma ($title)", color = PerdeColors.TextPrimary) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (qrBitmap != null) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White)
                            .padding(12.dp),
                    ) {
                        Image(
                            bitmap = qrBitmap.asImageBitmap(),
                            contentDescription = "Config QR Kodu",
                            modifier = Modifier.size(220.dp),
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = if (showSharedPhoneIdentityWarning) {
                            "Uyarı: Bu kimlik telefonla ortaktır; aynı anda iki cihazda kullanma. Bilgisayar için 'PC için WARP Paketi'ni kullan."
                        } else {
                            "Başka bir cihazda AmneziaWG / WireGuard ile tarayabilirsin."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (showSharedPhoneIdentityWarning) PerdeColors.AmberConnecting else PerdeColors.TextSecondary,
                    )
                } else {
                    Text(
                        text = "Bu profil QR kapasitesini aşıyor; .conf metni olarak paylaşabilirsin.",
                        style = MaterialTheme.typography.bodySmall,
                        color = PerdeColors.AmberConnecting,
                    )
                }
            }
        },
        confirmButton = {
            OutlinedButton(onClick = onShareText) {
                Text(".conf Paylaş", color = PerdeColors.EmeraldBright)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Kapat", color = PerdeColors.TextSecondary) }
        },
    )
}

private fun shareConfText(context: android.content.Context, fileName: String, content: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, fileName)
        putExtra(Intent.EXTRA_TEXT, content)
    }
    context.startActivity(Intent.createChooser(intent, "Profili Paylaş ($fileName)"))
}
