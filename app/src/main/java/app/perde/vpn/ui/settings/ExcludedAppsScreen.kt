package app.perde.vpn.ui.settings

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.perde.vpn.core.tunnel.AppSplitMode
import app.perde.vpn.ui.PerdeViewModel
import app.perde.vpn.ui.theme.PerdeColors

@Composable
fun ExcludedAppsScreen(
    viewModel: PerdeViewModel,
    appSplitMode: AppSplitMode,
    excludedPackages: Set<String>,
    includedPackages: Set<String>,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val apps by viewModel.installedApps.collectAsStateWithLifecycle()
    val loading by viewModel.appsLoading.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    var showSystemApps by remember { mutableStateOf(false) }

    val initialSnapshot = remember { Triple(appSplitMode, excludedPackages, includedPackages) }
    val exitScreen = {
        val changed = Triple(appSplitMode, excludedPackages, includedPackages) != initialSnapshot
        if (changed) {
            viewModel.applyAppSplitChangesIfConnected()
        }
        onBack()
    }
    BackHandler(onBack = exitScreen)

    val activeSelection = if (appSplitMode == AppSplitMode.INCLUDE) includedPackages else excludedPackages

    LaunchedEffect(Unit) {
        viewModel.loadInstalledApps(context)
    }

    val filtered = remember(apps, query, showSystemApps, activeSelection) {
        val q = query.trim().lowercase()
        apps.filter { app ->
            (showSystemApps || !app.isSystemApp || activeSelection.contains(app.packageName)) &&
                (q.isEmpty() || app.label.lowercase().contains(q) || app.packageName.lowercase().contains(q))
        }.sortedWith(
            compareByDescending<app.perde.vpn.ui.InstalledAppItem> { activeSelection.contains(it.packageName) }
                .thenBy { it.label.lowercase() },
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = exitScreen) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Geri",
                    tint = PerdeColors.TextPrimary,
                )
            }
            Column {
                Text(
                    text = "Uygulama Yönlendirme",
                    style = MaterialTheme.typography.titleMedium,
                    color = PerdeColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = if (appSplitMode == AppSplitMode.INCLUDE) {
                        if (includedPackages.isEmpty()) {
                            "En az 1 uygulama seçilene kadar tüm cihaz tünelden geçer"
                        } else {
                            "Yalnızca seçilenler VPN tünelinden geçer (${includedPackages.size} seçili)"
                        }
                    } else {
                        "Seçilenler doğrudan internetten çıkar (${excludedPackages.size} seçili)"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = PerdeColors.TextSecondary,
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // Mode switcher: Exclude vs Include-only
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(PerdeColors.SurfaceCard)
                .border(1.dp, PerdeColors.HairlineBorder, RoundedCornerShape(12.dp))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SplitModePill(
                modifier = Modifier.weight(1f),
                label = "Hariç Tut",
                selected = appSplitMode == AppSplitMode.EXCLUDE,
                onClick = { viewModel.setAppSplitMode(AppSplitMode.EXCLUDE) },
            )
            SplitModePill(
                modifier = Modifier.weight(1f),
                label = "Yalnızca Seçililer",
                selected = appSplitMode == AppSplitMode.INCLUDE,
                onClick = { viewModel.setAppSplitMode(AppSplitMode.INCLUDE) },
            )
        }

        Spacer(Modifier.height(10.dp))

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Uygulama ara (örn: Garanti, e-Devlet)...") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Sistem uygulamalarını göster",
                style = MaterialTheme.typography.bodyMedium,
                color = PerdeColors.TextSecondary,
            )
            Switch(
                checked = showSystemApps,
                onCheckedChange = { showSystemApps = it },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = PerdeColors.ObsidianCanvas,
                    checkedTrackColor = PerdeColors.EmeraldPrimary,
                ),
            )
        }

        Spacer(Modifier.height(8.dp))

        if (loading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = PerdeColors.EmeraldPrimary)
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(filtered, key = { it.packageName }) { app ->
                    val checked = activeSelection.contains(app.packageName)
                    val onToggle = {
                        if (appSplitMode == AppSplitMode.INCLUDE) {
                            viewModel.toggleIncludedApp(app.packageName, context.packageName)
                        } else {
                            viewModel.toggleExcludedApp(app.packageName, context.packageName)
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(PerdeColors.SurfaceCard)
                            .border(
                                1.dp,
                                if (checked) PerdeColors.EmeraldPrimary.copy(alpha = 0.55f) else PerdeColors.HairlineBorder,
                                RoundedCornerShape(12.dp),
                            )
                            .clickable(onClick = onToggle)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = app.label,
                                style = MaterialTheme.typography.bodyMedium,
                                color = PerdeColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = app.packageName,
                                style = MaterialTheme.typography.labelSmall,
                                color = PerdeColors.TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { onToggle() },
                            colors = CheckboxDefaults.colors(
                                checkedColor = PerdeColors.EmeraldPrimary,
                                checkmarkColor = PerdeColors.ObsidianCanvas,
                            ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SplitModePill(
    modifier: Modifier = Modifier,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) PerdeColors.EmeraldPrimary else PerdeColors.SurfaceCard)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) PerdeColors.ObsidianCanvas else PerdeColors.TextSecondary,
            textAlign = TextAlign.Center,
        )
    }
}
