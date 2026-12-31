package com.dony.habitflow.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dony.habitflow.BuildConfig
import com.dony.habitflow.sync.UpdateInfo
import java.io.File
import java.util.Locale

private fun fmtMb(b: Long): String = String.format(Locale.US, "%.1f MB", b / (1024.0 * 1024.0))

@Composable
fun UpdateDialog(
    info: UpdateInfo,
    downloading: Boolean,
    downloadedBytes: Long,
    totalBytes: Long,
    downloadedFile: File?,
    needsPermission: Boolean,
    errorMsg: String?,
    onDownload: () -> Unit,
    onInstall: () -> Unit,
    onSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val ready = downloadedFile != null && downloadedFile.exists()
    AlertDialog(
        onDismissRequest = { if (!downloading) onDismiss() },
        title = { Text("Update Available · v${info.versionName}", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("v${BuildConfig.VERSION_NAME} → v${info.versionName}", color = MaterialTheme.colorScheme.primary)
                if (info.notes.isNotBlank()) Text(info.notes, style = MaterialTheme.typography.bodySmall)
                if (downloading) {
                    if (totalBytes > 0L) {
                        val frac = (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                        LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)))
                        Text("${fmtMb(downloadedBytes)} / ${fmtMb(totalBytes)} (${(frac * 100).toInt()}%)", style = MaterialTheme.typography.labelSmall)
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text("Downloaded ${fmtMb(downloadedBytes)}...", style = MaterialTheme.typography.labelSmall)
                    }
                }
                if (ready && needsPermission) {
                    Text("Allow 'Install unknown apps' for HabitFlow, then tap Install.", style = MaterialTheme.typography.bodySmall)
                }
                if (!errorMsg.isNullOrBlank()) {
                    Text(errorMsg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            when {
                downloading -> TextButton(onClick = {}, enabled = false) { Text("Downloading...") }
                ready && needsPermission -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = onSettings) { Text("Settings") }
                    Button(onClick = onInstall) { Text("Install") }
                }
                ready -> Button(onClick = onInstall) { Text("Install Now") }
                else -> Button(onClick = onDownload) { Text(if (errorMsg != null) "Retry" else "Update Now") }
            }
        },
        dismissButton = { if (!downloading) TextButton(onClick = onDismiss) { Text("Later") } }
    )
}
