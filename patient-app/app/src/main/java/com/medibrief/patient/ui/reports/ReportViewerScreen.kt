package com.medibrief.patient.ui.reports

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import com.medibrief.patient.data.LocalReports
import com.medibrief.patient.ui.components.ErrorMessage
import com.medibrief.patient.ui.components.ScreenScaffold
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

/** Phone photos can be very large; shrink them so they don't use too much memory. */
private fun decodeScaled(file: File, maxSide: Int = 2048): android.graphics.Bitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
    return BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
        ?: error("Not an image")
}
