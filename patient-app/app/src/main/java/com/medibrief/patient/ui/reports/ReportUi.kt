package com.medibrief.patient.ui.reports

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.medibrief.patient.data.Report
import com.medibrief.patient.ui.components.BigButton
import java.io.File

/**
 * Three ways to add a document: take a photo, choose a photo, or choose a PDF. A photo can be of
 * a report, a prescription, or a medicine strip / bottle: the AI works out which one it is.
 */
@Composable
fun ReportUploadButtons(enabled: Boolean,
                        onMultiplePicked: ((List<Uri>) -> Unit)? = null, onPicked: (Uri) -> Unit) {
    val context = LocalContext.current
    var cameraUri by remember { mutableStateOf<Uri?>(null) }

    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        if (saved) cameraUri?.let(onPicked)
    }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let(onPicked)
    }
    val pickPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(onPicked)
    }
    val pickDocuments = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { documents ->
        if (documents.isNotEmpty()) onMultiplePicked?.invoke(documents)
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BigButton("📷  Take a photo", enabled = enabled, onClick = {
            val uri = shareableUri(context, File(sharedDir(context), "photo-${System.currentTimeMillis()}.jpg"))
            cameraUri = uri
            takePhoto.launch(uri)
        })
        if (onMultiplePicked != null) {
            BigButton("Choose files", secondary = true, enabled = enabled,
                onClick = { pickDocuments.launch(arrayOf("image/*", "application/pdf")) })
        } else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                BigButton("🖼  From gallery", secondary = true, enabled = enabled, onClick = {
                    pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                })
            }
            Column(Modifier.weight(1f)) {
                BigButton("📑  PDF file", secondary = true, enabled = enabled, onClick = {
                    pickPdf.launch(arrayOf("application/pdf"))
                })
            }
        }
    }
}

/** One report in a list: type, date, whether the AI has read it, and whether it is saved on this phone. */
@Composable
fun ReportRow(
    report: Report,
    savedOnPhone: Boolean = false,
    trailing: @Composable () -> Unit = {},
    below: @Composable () -> Unit = {},
    onClick: () -> Unit,
) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(reportTitle(report), style = MaterialTheme.typography.titleMedium)
                    Text(report.reportDate ?: report.uploadedAt.take(10), style = MaterialTheme.typography.bodyMedium)
                    Text(statusText(report), style = MaterialTheme.typography.bodySmall,
                        color = if (report.extractionStatus == "FAILED") MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.secondary)
                    if (savedOnPhone) {
                        Text("📱 Saved on this phone", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary)
                    }
                }
                trailing()
            }
            below()
        }
    }
}

fun reportTitle(report: Report): String = when (report.reportType) {
    "LAB_REPORT" -> "Lab report"
    "PRESCRIPTION" -> "Prescription"
    "MEDICINE" -> "Medicine photo"
    "IMAGING" -> "Scan / X-ray report"
    "DISCHARGE_SUMMARY" -> "Discharge summary"
    null -> if (report.isPdf) "PDF document" else "Photo"
    else -> "Other document"
}

private fun statusText(report: Report) = when (report.extractionStatus) {
    "PENDING" -> "⏳ Reading it…"
    "DONE" -> "✓ Ready"
    else -> "⚠ Could not read it. The doctor can still see the original."
}

/** Opens a downloaded PDF in the phone's PDF viewer. Returns false if there is none. */
fun openPdf(context: Context, file: File): Boolean {
    val intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(shareableUri(context, file), "application/pdf")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    return try {
        context.startActivity(intent)
        true
    } catch (e: ActivityNotFoundException) {
        false
    }
}

private fun sharedDir(context: Context) = File(context.cacheDir, "shared").apply { mkdirs() }

private fun shareableUri(context: Context, file: File): Uri =
    FileProvider.getUriForFile(context, "${context.packageName}.files", file)
