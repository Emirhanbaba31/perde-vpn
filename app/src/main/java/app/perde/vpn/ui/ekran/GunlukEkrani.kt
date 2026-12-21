package app.perde.vpn.ui.ekran

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.perde.vpn.BuildConfig
import app.perde.vpn.ui.PerdeViewModel
import app.perde.vpn.ui.kadife.KadifeRenk
import app.perde.vpn.ui.kadife.KadifeYazi
import app.perde.vpn.ui.kadife.SatinDugme

@Composable
fun GunlukEkrani(
    viewModel: PerdeViewModel,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val logs by viewModel.logs.collectAsStateWithLifecycle()

    Column(
        modifier = modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SatinDugme(
                yazi = "Paylaş",
                onClick = {
                    if (logs.isEmpty()) {
                        viewModel.showMessage("Paylaşılacak kayıt yok.")
                        return@SatinDugme
                    }
                    val metin = hazirlaPaylasimMetni(logs)
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "Kadife v${BuildConfig.VERSION_NAME} günlüğü")
                        putExtra(Intent.EXTRA_TEXT, metin)
                    }
                    runCatching {
                        context.startActivity(Intent.createChooser(intent, "Günlüğü paylaş"))
                    }.onFailure {
                        viewModel.showMessage("Paylaşılamadı: ${it.message ?: "Hata"}")
                    }
                },
                modifier = Modifier.weight(1f),
            )
            SatinDugme(
                yazi = "Kopyala",
                onClick = {
                    if (logs.isEmpty()) {
                        viewModel.showMessage("Kopyalanacak kayıt yok.")
                        return@SatinDugme
                    }
                    val pano = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    pano.setPrimaryClip(ClipData.newPlainText("Kadife Günlüğü", hazirlaPaylasimMetni(logs)))
                    viewModel.showMessage("Günlük kopyalandı.")
                },
                koyu = true,
                modifier = Modifier.weight(1f),
            )
            SatinDugme(
                yazi = "Temizle",
                onClick = {
                    if (logs.isEmpty()) {
                        viewModel.showMessage("Temizlenecek kayıt yok.")
                    } else {
                        viewModel.clearLogs()
                        viewModel.showMessage("Günlük temizlendi.")
                    }
                },
                koyu = true,
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(Modifier.height(14.dp))
        Text(
            text = "Özel anahtar ve token bilgileri otomatik maskelenir.",
            style = KadifeYazi.kucuk,
        )
        Spacer(Modifier.height(12.dp))
        HorizontalDivider(thickness = 1.dp, color = KadifeRenk.line)

        if (logs.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Henüz kayıt yok.",
                    style = KadifeYazi.govde.copy(color = KadifeRenk.dim),
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(top = 6.dp, bottom = 60.dp),
            ) {
                itemsIndexed(logs, key = { index, _ -> index }) { _, satir ->
                    Text(
                        text = satir,
                        style = KadifeYazi.kucuk.copy(
                            color = KadifeRenk.altYazi,
                            lineHeight = 18.sp,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 10.dp),
                    )
                    HorizontalDivider(thickness = 1.dp, color = KadifeRenk.line)
                }
            }
        }
    }
}

private fun hazirlaPaylasimMetni(logs: List<String>): String = buildString {
    appendLine("Kadife v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}), Android API ${Build.VERSION.SDK_INT}")
    appendLine("Not: Özel anahtarlar ve token bilgileri otomatik maskelenmiştir.")
    appendLine("---")
    logs.forEach { appendLine(it) }
}.trimEnd()
