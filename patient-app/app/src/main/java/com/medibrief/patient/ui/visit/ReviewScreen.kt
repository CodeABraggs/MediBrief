package com.medibrief.patient.ui.visit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.medibrief.patient.data.AnswerChange
import com.medibrief.patient.data.AppException
import com.medibrief.patient.data.Repository
import com.medibrief.patient.data.Report
import com.medibrief.patient.data.Review
import com.medibrief.patient.data.ReviewEdits
import com.medibrief.patient.data.SubmitRequest
import com.medibrief.patient.data.Visit
import com.medibrief.patient.ui.components.BigButton
import com.medibrief.patient.ui.components.AudioPreview
import com.medibrief.patient.ui.components.AudioPreviewDialog
import com.medibrief.patient.ui.components.ErrorMessage
import com.medibrief.patient.ui.components.ScreenScaffold
import com.medibrief.patient.ui.components.SecondaryText
import com.medibrief.patient.ui.components.StepIndicator
import com.medibrief.patient.ui.components.Waiting
import com.medibrief.patient.ui.reports.ReportPreviewDialog
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * The last page: the patient sees everything they told us (their description, their documents
 * and every answer), can change any of it, and then submits it to the doctor.
 */
class ReviewViewModel(private val repository: Repository, private val visitId: Long) : ViewModel() {
    private val drafts = repository.intakeDraftStore()?.stages(visitId)
    var review by mutableStateOf<Review?>(null)
        private set
    var visit by mutableStateOf<Visit?>(null)
        private set
    var description by mutableStateOf("")
    /** question number -> the answer as the patient has it now */
    val answers = mutableStateMapOf<Int, String>()
    var submitting by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    init {
        load()
        viewModelScope.launch {
            snapshotFlow {
                val submitted = visit?.submitted == true
                val edits = if (review?.editable == true && !submitted) ReviewEdits(description, answers.toMap()) else null
                submitted to edits
            }.collect { (submitted, edits) ->
                try {
                    withContext(Dispatchers.IO) {
                        if (edits != null) drafts?.review?.save(edits)
                        else if (submitted) drafts?.discard()
                    }
                } catch (_: IOException) {
                    error = "Could not save your review edits on this device."
                }
            }
        }
    }

    fun load() = viewModelScope.launch {
        error = null
        try {
            var latest = repository.visit(visitId)
            visit = latest
            while (latest.status == "FORMATTING") {
                delay(3000)
                latest = repository.visit(visitId)
                visit = latest
            }
            val r = repository.review(visitId)
            val edits = withContext(Dispatchers.IO) {
                if (r.editable && !latest.submitted) drafts?.review?.load() else null
            }
            description = edits?.description ?: r.description
            answers.clear()
            r.answers.forEach { answers[it.number] = edits?.answers?.get(it.number) ?: it.answer.orEmpty() }
            review = r
        } catch (e: AppException) {
            error = e.message
        }
    }

    val canSubmit get() = !submitting && description.isNotBlank()

    fun submit() {
        val original = review ?: return
        submitting = true
        error = null
        viewModelScope.launch {
            try {
                // Send only what changed; the backend records each change as a correction.
                val changed = original.answers.mapNotNull { a ->
                    val now = answers[a.number].orEmpty().trim()
                    if (now.isNotEmpty() && now != a.answer.orEmpty().trim()) AnswerChange(a.number, now) else null
                }
                val newDescription = description.trim().takeIf { it != original.description.trim() }
                visit = repository.submit(visitId, SubmitRequest(newDescription, changed))
            } catch (e: AppException) {
                error = e.message
            } finally {
                submitting = false
            }
        }
    }

    /** "Try again" if preparing the summary failed after submitting. */
    fun retry() {
        submitting = true
        error = null
        viewModelScope.launch {
            try {
                visit = repository.retryVisit(visitId)
            } catch (e: AppException) {
                error = e.message
            } finally {
                submitting = false
            }
        }
    }
}

@Composable
fun ReviewScreen(repository: Repository, visitId: Long, onBack: () -> Unit, onSubmitted: (Visit) -> Unit) {
    val vm: ReviewViewModel = viewModel(key = "review-$visitId") { ReviewViewModel(repository, visitId) }
    val visit = vm.visit
    val review = vm.review

    LaunchedEffect(visit?.status) {
        if (visit?.status == "READY") onSubmitted(visit)
    }

    ScreenScaffold(
        title = "Check and submit",
        onBack = if (vm.submitting) null else onBack,
        bottomBar = {
            if (review?.editable == true && visit?.isWaitingForReview == true && !vm.submitting) {
                Surface(tonalElevation = 2.dp) {
                    Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center) {
                        Box(Modifier.widthIn(max = 600.dp)) {
                            BigButton("Submit to ${review.doctorName ?: "the doctor"}",
                                onClick = vm::submit, enabled = vm.canSubmit)
                        }
                    }
                }
            }
        },
    ) {
        StepIndicator(7)
        when {
            vm.submitting -> {
                Text("Sending to your doctor…", style = MaterialTheme.typography.headlineSmall)
                Waiting("Preparing a summary in your doctor's format. This can take up to a minute.")
                SecondaryText("Please keep the app open.")
            }
            visit?.status == "FORMATTING" -> Waiting("Preparing the summary for your doctor…")
            visit?.status == "FAILED" -> {
                ErrorMessage("Sorry, something went wrong while preparing the summary.")
                visit.failureReason?.let { SecondaryText(it) }
                if (visit.canRetry) BigButton("Retry AI summary", onClick = vm::retry)
            }
            review == null -> if (vm.error == null) Waiting("Loading…")
            !review.editable -> SecondaryText("This visit has already been sent to the doctor.")
            else -> ReviewForm(vm, review, repository)
        }
        vm.error?.let { ErrorMessage(it) }
    }
}

@Composable
private fun ReviewForm(vm: ReviewViewModel, review: Review, repository: Repository) {
    var documentPreview by remember { mutableStateOf<Report?>(null) }
    var audioPreview by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Sending to ${review.doctorName ?: "your doctor"}", style = MaterialTheme.typography.titleMedium)
            Text("Symptom description")
            Text("Attached files (${review.reports.size})")
            Text("Shared health history (${review.sharedHealthHistory.size})")
            Text("Answers (${vm.answers.values.count { it.isNotBlank() }})")
        }
    }

    SectionTitle("What you told us")
    EditableText(label = "Your problem", value = vm.description, minLines = 4,
        onChange = { if (it.length <= maxOf(5000, review.description.length)) vm.description = it })
    if (review.recordingCount > 0) {
        TextButton(onClick = { audioPreview = true }) {
            Text(if (review.recordingCount == 1) "Listen to recording" else "Listen to recordings")
        }
    }

    SectionTitle("Your documents (${review.reports.size})")
    if (review.reports.isEmpty()) {
        SecondaryText("No documents added.")
    } else {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                review.reports.forEach { r ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(r.originalFilename, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        TextButton(onClick = { documentPreview = r }) { Text("Preview") }
                    }
                }
            }
        }
    }

    if (review.sharedHealthHistory.isNotEmpty()) {
        SectionTitle("Shared health history")
        review.sharedHealthHistory.forEach { SecondaryText(it) }
    }

    SectionTitle("Your answers (${review.answers.size})")
    if (review.answers.isEmpty()) SecondaryText("No extra questions were needed.")
    review.answers.forEach { a ->
        EditableText(label = "Q${a.number}. ${a.question}", value = vm.answers[a.number].orEmpty(), minLines = 2,
            onChange = { vm.answers[a.number] = it.take(2000) })
    }

    documentPreview?.let { ReportPreviewDialog(repository, it, onClose = { documentPreview = null }) }
    if (audioPreview) AudioPreviewDialog(repository, AudioPreview.Visit(review.visitId, review.recordingCount),
        onClose = { audioPreview = false })
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge)
}

/** Shows a value as text with a "Change" button; tapping it turns it into a text field. */
@Composable
private fun EditableText(label: String, value: String, minLines: Int, onChange: (String) -> Unit) {
    var editing by androidx.compose.runtime.saveable.rememberSaveable(label) { mutableStateOf(false) }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            if (editing) {
                OutlinedTextField(value, onChange, minLines = minLines, modifier = Modifier.fillMaxWidth())
            } else {
                Text(value.ifBlank { "(no answer)" }, style = MaterialTheme.typography.bodyLarge)
            }
            TextButton(onClick = { editing = !editing }) { Text(if (editing) "Done" else "Change") }
        }
    }
}
