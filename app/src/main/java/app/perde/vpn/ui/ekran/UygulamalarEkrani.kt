package app.perde.vpn.ui.ekran

import android.app.Activity
import android.content.pm.PackageManager
import android.util.LruCache
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.perde.vpn.core.tunnel.AppSplitMode
import app.perde.vpn.ui.InstalledAppItem
import app.perde.vpn.ui.PerdeViewModel
import app.perde.vpn.ui.kadife.DikisKademe
import app.perde.vpn.ui.kadife.Dugum
import app.perde.vpn.ui.kadife.KadifeAnahtar
import app.perde.vpn.ui.kadife.KadifeRenk
import app.perde.vpn.ui.kadife.KadifeYazi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

private val TrLocale: Locale = Locale.forLanguageTag("tr-TR")

@Composable
fun UygulamalarEkrani(
    viewModel: PerdeViewModel,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val apps by viewModel.installedApps.collectAsStateWithLifecycle()
    val yukleniyor by viewModel.appsLoading.collectAsStateWithLifecycle()

    var arama by remember { mutableStateOf("") }
    var sistemGoster by remember { mutableStateOf(false) }
    var acikPaket by remember { mutableStateOf<String?>(null) }

    val simgeOnbellek = remember { LruCache<String, ImageBitmap>(120) }
    val packageManager = remember(context) { context.packageManager }
    val selfPkg = context.packageName

    val baslangicDurum = remember {
        Triple(settings.appSplitMode, settings.excludedPackages, settings.includedPackages)
    }
    val guncelAyar by rememberUpdatedState(settings)

    DisposableEffect(Unit) {
        onDispose {
            val son = Triple(
                guncelAyar.appSplitMode,
                guncelAyar.excludedPackages,
                guncelAyar.includedPackages,
            )
            if (son != baslangicDurum && (context as? Activity)?.isChangingConfigurations != true) {
                viewModel.applyAppSplitChangesIfConnected()
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.loadInstalledApps(context)
    }

    val aktifSecim = if (settings.appSplitMode == AppSplitMode.INCLUDE) {
        settings.includedPackages
    } else {
        settings.excludedPackages
    }
    val muaf = settings.filter.muaf

    val liste = remember(apps, arama, sistemGoster, aktifSecim, muaf) {
        val q = arama.trim().lowercase(TrLocale)
        apps.filter { app ->
            val degisti = app.packageName in aktifSecim || app.packageName in muaf
            (sistemGoster || !app.isSystemApp || degisti) &&
                (q.isEmpty() ||
                    app.label.lowercase(TrLocale).contains(q) ||
                    app.packageName.lowercase(TrLocale).contains(q))
        }.sortedWith(
            compareByDescending<InstalledAppItem> {
                it.packageName in aktifSecim || it.packageName in muaf
            }.thenBy { it.label.lowercase(TrLocale) },
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp),
    ) {
        MetinAlani(
            deger = arama,
            onDegis = { arama = it },
            ipucu = "Uygulama ara",
            modifier = Modifier.fillMaxWidth(),
            tekSatir = true,
        )

        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 56.dp)
                .toggleable(
                    value = sistemGoster,
                    role = Role.Switch,
                    onValueChange = { sistemGoster = it },
                )
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Sistem uygulamaları",
                    style = KadifeYazi.govde,
                )
                Text(
                    text = "Gömülü servisleri listede göster",
                    style = KadifeYazi.kucuk,
                )
            }
            Spacer(Modifier.width(12.dp))
            KadifeAnahtar(acik = sistemGoster)
        }

        HorizontalDivider(thickness = 1.dp, color = KadifeRenk.line)
        Spacer(Modifier.height(14.dp))

        DikisKademe(
            secenekler = listOf("Hepsi tünelde", "Yalnız seçilenler"),
            secili = if (settings.appSplitMode == AppSplitMode.INCLUDE) 1 else 0,
            onSec = { indeks ->
                viewModel.setAppSplitMode(
                    if (indeks == 1) AppSplitMode.INCLUDE else AppSplitMode.EXCLUDE,
                )
            },
        )

        Text(
            text = if (settings.appSplitMode == AppSplitMode.INCLUDE) {
                if (settings.includedPackages.isEmpty()) {
                    "En az bir uygulama seç; şimdilik hepsi tünelde."
                } else {
                    "${settings.includedPackages.size} uygulama tünelde."
                }
            } else {
                if (settings.excludedPackages.isEmpty()) {
                    "Bütün uygulamalar tünelde."
                } else {
                    "${settings.excludedPackages.size} uygulama tünel dışında."
                }
            },
            style = KadifeYazi.kucuk,
            modifier = Modifier.padding(top = 6.dp, bottom = 10.dp),
        )

        HorizontalDivider(thickness = 1.dp, color = KadifeRenk.line)

        when {
            yukleniyor -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(
                            color = KadifeRenk.ink,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(28.dp),
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "Uygulamalar yükleniyor",
                            style = KadifeYazi.kucuk,
                        )
                    }
                }
            }

            liste.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (arama.isBlank()) "Uygulama yok" else "Sonuç bulunamadı",
                        style = KadifeYazi.govde.copy(color = KadifeRenk.dim),
                    )
                }
            }

            else -> {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(bottom = 60.dp),
                ) {
                    items(liste, key = { it.packageName }) { app ->
                        val pkg = app.packageName
                        val tunelde = if (settings.appSplitMode == AppSplitMode.INCLUDE) {
                            pkg in settings.includedPackages
                        } else {
                            pkg !in settings.excludedPackages
                        }
                        val suzuluyor = pkg !in muaf
                        val durumIndeks = when {
                            !tunelde -> 2
                            suzuluyor -> 0
                            else -> 1
                        }
                        val durumYazi = when (durumIndeks) {
                            0 -> "Tünelde, süzülüyor"
                            1 -> "Tünelde, süzme kapalı"
                            else -> "Tünel dışında"
                        }
                        val acik = acikPaket == pkg

                        UygulamaSatiri(
                            app = app,
                            durumYazi = durumYazi,
                            durumIndeks = durumIndeks,
                            acik = acik,
                            packageManager = packageManager,
                            simgeOnbellek = simgeOnbellek,
                            onSatirDokun = {
                                acikPaket = if (acik) null else pkg
                            },
                            onDurumSec = { hedef ->
                                when (hedef) {
                                    0 -> {
                                        if (settings.appSplitMode == AppSplitMode.INCLUDE) {
                                            if (pkg !in settings.includedPackages) {
                                                viewModel.toggleIncludedApp(pkg, selfPkg)
                                            }
                                        } else {
                                            if (pkg in settings.excludedPackages) {
                                                viewModel.toggleExcludedApp(pkg, selfPkg)
                                            }
                                        }
                                        if (pkg in muaf) {
                                            viewModel.setAppFiltered(pkg, true)
                                        }
                                    }

                                    1 -> {
                                        if (settings.appSplitMode == AppSplitMode.INCLUDE) {
                                            if (pkg !in settings.includedPackages) {
                                                viewModel.toggleIncludedApp(pkg, selfPkg)
                                            }
                                        } else {
                                            if (pkg in settings.excludedPackages) {
                                                viewModel.toggleExcludedApp(pkg, selfPkg)
                                            }
                                        }
                                        if (pkg !in muaf) {
                                            viewModel.setAppFiltered(pkg, false)
                                        }
                                    }

                                    else -> {
                                        if (settings.appSplitMode == AppSplitMode.INCLUDE) {
                                            if (pkg in settings.includedPackages) {
                                                viewModel.toggleIncludedApp(pkg, selfPkg)
                                            }
                                        } else {
                                            if (pkg !in settings.excludedPackages) {
                                                viewModel.toggleExcludedApp(pkg, selfPkg)
                                            }
                                        }
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UygulamaSatiri(
    app: InstalledAppItem,
    durumYazi: String,
    durumIndeks: Int,
    acik: Boolean,
    packageManager: PackageManager,
    simgeOnbellek: LruCache<String, ImageBitmap>,
    onSatirDokun: () -> Unit,
    onDurumSec: (Int) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 64.dp)
                .clickable(role = Role.Button, onClick = onSatirDokun)
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            UygulamaSimgesi(
                paket = app.packageName,
                packageManager = packageManager,
                onbellek = simgeOnbellek,
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = app.label,
                    style = KadifeYazi.govde.copy(
                        fontWeight = if (durumIndeks == 2) FontWeight.Normal else FontWeight.Medium,
                        color = if (durumIndeks == 2) KadifeRenk.altYazi else KadifeRenk.ink,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = durumYazi,
                    style = KadifeYazi.kucuk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 1.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            if (durumIndeks == 0) {
                Dugum(engelli = false)
            } else if (durumIndeks == 2) {
                Dugum(engelli = true)
            }
        }

        AnimatedVisibility(visible = acik) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 14.dp),
            ) {
                DikisKademe(
                    secenekler = listOf("Süzülür", "Süzme yok", "Tünel dışı"),
                    secili = durumIndeks,
                    onSec = onDurumSec,
                )
            }
        }

        HorizontalDivider(thickness = 1.dp, color = KadifeRenk.line)
    }
}

@Composable
private fun UygulamaSimgesi(
    paket: String,
    packageManager: PackageManager,
    onbellek: LruCache<String, ImageBitmap>,
) {
    val boyutPx = with(LocalDensity.current) { 36.dp.roundToPx() }.coerceAtLeast(36)
    val bitmap by produceState<ImageBitmap?>(
        initialValue = onbellek.get(paket),
        key1 = paket,
    ) {
        if (value == null) {
            val yuklenen = withContext(Dispatchers.IO) {
                runCatching {
                    val drawable = packageManager.getApplicationIcon(paket)
                    drawable.toBitmap(boyutPx, boyutPx).asImageBitmap()
                }.getOrNull()
            }
            if (yuklenen != null) {
                onbellek.put(paket, yuklenen)
                value = yuklenen
            }
        }
    }

    val bmp = bitmap
    if (bmp != null) {
        Image(
            bitmap = bmp,
            contentDescription = null,
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(8.dp)),
        )
    } else {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF1E1A18)),
        )
    }
}
