package app.perde.vpn.service

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import app.perde.vpn.core.tunnel.PcWarpBundleEntry
import java.io.File

/**
 * Writes ephemeral `.conf` files into app-private `cacheDir/pc_export/` and shares them via
 * AndroidX [FileProvider] (`ACTION_SEND_MULTIPLE`), ideal for Quick Share or USB transfer.
 */
object PcBundleShareHelper {

    private const val EXPORT_SUBDIR = "pc_export"

    fun shareBundle(context: Context, entries: List<PcWarpBundleEntry>): Result<Unit> = runCatching {
        require(entries.isNotEmpty()) { "Dışa aktarılacak profil yok." }
        val exportDir = File(context.cacheDir, EXPORT_SUBDIR)
        clearExportDir(exportDir)
        exportDir.mkdirs()

        val authority = "${context.packageName}.fileprovider"
        val uris = ArrayList<Uri>(entries.size)
        for (entry in entries) {
            val file = File(exportDir, entry.fileName)
            file.writeText(entry.confText + "\n", Charsets.UTF_8)
            uris += FileProvider.getUriForFile(context, authority, file)
        }

        val shareIntent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "text/plain"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            putExtra(Intent.EXTRA_SUBJECT, "Kadife PC WARP Profilleri (3 adet)")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            Intent.createChooser(shareIntent, "PC WARP Paketini Paylaş (Quick Share / USB önerilir)"),
        )
    }

    /** Returns true if any temporary exported `.conf` files currently exist in app cache. */
    fun hasCachedExports(context: Context): Boolean {
        val exportDir = File(context.cacheDir, EXPORT_SUBDIR)
        return exportDir.exists() && (exportDir.listFiles()?.isNotEmpty() == true)
    }

    /** Removes any previously exported temporary `.conf` files from app cache. */
    fun clearCachedExports(context: Context) {
        runCatching {
            clearExportDir(File(context.cacheDir, EXPORT_SUBDIR))
        }
    }

    /** Removes exported `.conf` files older than [maxAgeMs] so active async shares are not cut off. */
    fun clearStaleCachedExports(context: Context, maxAgeMs: Long = 10 * 60_000L): Boolean {
        val exportDir = File(context.cacheDir, EXPORT_SUBDIR)
        if (!exportDir.exists()) return false
        val cutoff = System.currentTimeMillis() - maxAgeMs
        var deletedAny = false
        exportDir.listFiles()?.forEach { file ->
            if (file.lastModified() <= cutoff) {
                if (runCatching { file.delete() }.getOrDefault(false)) {
                    deletedAny = true
                }
            }
        }
        return deletedAny
    }

    private fun clearExportDir(dir: File) {
        if (!dir.exists()) return
        dir.listFiles()?.forEach { runCatching { it.delete() } }
    }
}
