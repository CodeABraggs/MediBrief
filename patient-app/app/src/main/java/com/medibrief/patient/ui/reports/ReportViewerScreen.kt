package com.medibrief.patient.ui.reports

import android.graphics.BitmapFactory
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.medibrief.patient.data.LocalReports
import com.medibrief.patient.data.AppException
import com.medibrief.patient.data.Report
import com.medibrief.patient.data.Repository
import com.medibrief.patient.ui.components.ErrorMessage
import com.medibrief.patient.ui.components.ScreenScaffold
import com.medibrief.patient.ui.components.SecondaryText
import com.medibrief.patient.ui.components.Waiting
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Shows the original photo of a report, from the copy kept on this phone. */
@Composable
fun ReportViewerScreen(reportId: Long, onBack: () -> Unit) {
    val context = LocalContext.current
    val image = produceState<Result<ImageBitmap>?>(null, reportId) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val file = LocalReports(context.applicationContext).imageFile(reportId)
                decodeScaled(file).asImageBitmap()
            }
        }
    }.value

    ScreenScaffold(title = "Report", onBack = onBack) {
        when {
            image == null -> Waiting("Loading…")
            image.isFailure -> ErrorMessage("Could not show this report.")
            else -> Image(image.getOrThrow(), contentDescription = "Original report",
                contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** Previews the original attachment and returns to the draft with the selection intact. */
@Composable
internal fun ReportPreviewDialog(repository: Repository, report: Report, onClose: () -> Unit) {
    var retry by remember(report.id) { mutableIntStateOf(0) }
    val result by produceState<Result<File>?>(null, report.id, retry) {
        value = null
        value = try {
            Result.success(repository.reportFile(report))
        } catch (e: AppException) {
            Result.failure(e)
        }
    }
    val state = result

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            ScreenScaffold(title = "Document preview", onBack = onClose) {
                SecondaryText(report.originalFilename)
                when {
                    state == null -> Waiting("Loading document…")
                    state.isFailure -> {
                        ErrorMessage("Could not open this document.")
                        TextButton(onClick = { retry++ }) { Text("Try again") }
                    }
                    report.isPdf -> PdfPreview(state.getOrThrow())
                    else -> PhotoPreview(state.getOrThrow())
                }
            }
        }
    }
}

@Composable
private fun PhotoPreview(file: File) {
    val result by produceState<Result<ImageBitmap>?>(null, file) {
        value = withContext(Dispatchers.IO) { runCatching { decodeScaled(file).asImageBitmap() } }
    }
    val image = result
    when {
        image == null -> Waiting("Loading image…")
        image.isFailure -> ErrorMessage("Could not show this image.")
        else -> Image(image.getOrThrow(), contentDescription = "Original document",
            contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxWidth())
    }
}

private data class PdfPagePreview(val count: Int, val image: ImageBitmap)

@Composable
private fun PdfPreview(file: File) {
    var page by remember(file) { mutableIntStateOf(0) }
    val result by produceState<Result<PdfPagePreview>?>(null, file, page) {
        value = null
        value = withContext(Dispatchers.IO) { runCatching { renderPdfPage(file, page) } }
    }
    val rendered = result
    when {
        rendered == null -> Waiting("Loading PDF page…")
        rendered.isFailure -> ErrorMessage("Could not show this PDF.")
        else -> {
            val preview = rendered.getOrThrow()
            if (preview.count > 1) {
                SecondaryText("Page ${page + 1} of ${preview.count}")
                Row {
                    TextButton(enabled = page > 0, onClick = { page-- }) { Text("Previous") }
                    TextButton(enabled = page + 1 < preview.count, onClick = { page++ }) { Text("Next") }
                }
            }
            Image(preview.image, contentDescription = "Page ${page + 1}", contentScale = ContentScale.FillWidth,
                modifier = Modifier.fillMaxWidth())
        }
    }
}

private fun renderPdfPage(file: File, index: Int): PdfPagePreview {
    val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    val renderer = try { PdfRenderer(descriptor) } catch (e: Exception) {
        descriptor.close()
        throw e
    }
    return renderer.use { pdf ->
        pdf.openPage(index).use { page ->
            val scale = 1600f / maxOf(page.width, page.height)
            val image = Bitmap.createBitmap((page.width * scale).toInt().coerceAtLeast(1),
                (page.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            image.eraseColor(Color.WHITE)
            page.render(image, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            PdfPagePreview(pdf.pageCount, image.asImageBitmap())
        }
    }
}

/** Phone photos can be very large; shrink them so they don't use too much memory. */
private fun decodeScaled(file: File, maxSide: Int = 2048): android.graphics.Bitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
    return BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
        ?: error("Not an image")
}
