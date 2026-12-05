package app.perde.vpn.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.perde.vpn.BuildConfig
import app.perde.vpn.ui.theme.PerdeColors

@Composable
fun LogsScreen(
    logs: List<String>,
    onClear: () -> Unit,
    onShowMessage: (String) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Geri",
                        tint = PerdeColors.TextPrimary,
                    )
                }
                Text(
                    text = "Bağlantı Günlüğü",
                    style = MaterialTheme.typography.titleMedium,
                    color = PerdeColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                )
            }
            Row {
                IconButton(
                    onClick = {
                        if (logs.isEmpty()) {
                            onShowMessage("Paylaşılacak günlük kaydı yok.")
                            return@IconButton
                        }
                        val payload = buildShareableLogText(logs)
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "Perde v${BuildConfig.VERSION_NAME} Bağlantı Günlüğü (Maskelenmiş)")
                            putExtra(Intent.EXTRA_TEXT, payload)
                        }
                        runCatching {
                            context.startActivity(Intent.createChooser(intent, "Bağlantı Günlüğünü Paylaş"))
                        }.onFailure {
                            onShowMessage("Günlük paylaşılamadı: ${it.message}")
                        }
                    },
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = "Günlüğü Paylaş", tint = PerdeColors.EmeraldBright)
                }
                IconButton(
                    onClick = {
                        if (logs.isEmpty()) {
                            onShowMessage("Kopyalanacak günlük kaydı yok.")
                            return@IconButton
                        }
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("Perde Logs", buildShareableLogText(logs)))
                        onShowMessage("Maskelenmiş bağlantı günlüğü kopyalandı.")
                    },
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = "Kopyala", tint = PerdeColors.TextSecondary)
                }
                IconButton(onClick = onClear) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Temizle", tint = PerdeColors.TextSecondary)
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(14.dp))
                .background(PerdeColors.SurfaceCard)
                .border(1.dp, PerdeColors.HairlineBorder, RoundedCornerShape(14.dp))
                .padding(12.dp),
        ) {
            if (logs.isEmpty()) {
                Text(
                    text = "Henüz günlük kaydı yok.",
                    style = MaterialTheme.typography.bodySmall,
                    color = PerdeColors.TextMuted,
                    modifier = Modifier.align(Alignment.Center),
                )
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(logs) { entry ->
                        Text(
                            text = entry,
                            style = MaterialTheme.typography.labelSmall,
                            color = PerdeColors.TextSecondary,
                        )
                    }
                }
            }
        }
    }
}

private fun buildShareableLogText(logs: List<String>): String = buildString {
    appendLine("Perde v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) • Android API ${Build.VERSION.SDK_INT}")
    appendLine("Not: Özel anahtarlar ve token bilgileri otomatik maskelenmiştir.")
    appendLine("---")
    logs.forEach { appendLine(it) }
}.trimEnd()
