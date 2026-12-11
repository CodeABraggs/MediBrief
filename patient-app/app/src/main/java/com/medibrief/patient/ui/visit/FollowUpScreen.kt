package com.medibrief.patient.ui.visit

import android.content.Context
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.medibrief.patient.data.AppException
import com.medibrief.patient.data.PendingAnswerDraft
import com.medibrief.patient.data.Repository
import com.medibrief.patient.data.Visit
import com.medibrief.patient.ui.components.BigButton
import com.medibrief.patient.ui.components.ErrorMessage
import com.medibrief.patient.ui.components.RecorderController
import com.medibrief.patient.ui.components.ScreenScaffold
import com.medibrief.patient.ui.components.SecondaryText
import com.medibrief.patient.ui.components.StepIndicator
import com.medibrief.patient.ui.components.VoiceRecorderPanel
import com.medibrief.patient.ui.components.Waiting
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * One follow-up question at a time. The patient answers by typing or by voice;
 * the backend then returns the next question, or finishes the visit.
 */
class FollowUpViewModel(private val repository: Repository, private val visitId: Long, context: Context) : ViewModel() {
    private val drafts = repository.intakeDraftStore()?.stages(visitId)
    val recorder = RecorderController(context, drafts?.recordings ?: context.cacheDir)
    private var restored by mutableStateOf(false)

    var visit by mutableStateOf<Visit?>(null)
        private set
    var typing by mutableStateOf(false)
    var answerText by mutableStateOf("")
    var sending by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    init {
        // Load the visit; while the backend is still working on it, check again every 3 seconds.
        viewModelScope.launch {
            while (true) {
                try {
                    val latest = repository.visit(visitId)
                    if (!restored && !latest.isProcessing) {
                        val draft = withContext(Dispatchers.IO) { drafts?.answer?.load() }
                        if (draft != null && latest.pendingQuestion == draft.question && latest.questionsAsked == draft.questionsAsked
                            && latest.intakeClarification == draft.clarification) {
                            typing = draft.typing
                            answerText = draft.text
                            drafts?.recording(draft.recordingName)?.let { recorder.restore(it, draft.recordingSeconds) }
                        }
                        restored = true
                    }
                    visit = latest
                } catch (e: AppException) {
                    error = e.message
                }
                if (visit?.isProcessing != true) break
                delay(3000)
            }
        }
        viewModelScope.launch {
            snapshotFlow {
                val current = visit
                val question = current?.pendingQuestion
                if (restored && current != null && question != null && current.isWaitingForAnswer) {
                    val recording = recorder.recordedFile
                    PendingAnswerDraft(question, current.questionsAsked, current.intakeClarification, typing,
                        answerText, recording?.name, if (recording == null) 0 else recorder.seconds)
                } else null
            }.collect { draft ->
                if (restored) try {
                    withContext(Dispatchers.IO) {
                        if (draft == null) drafts?.answer?.remove() else drafts?.answer?.save(draft)
                    }
                } catch (_: IOException) {
                    error = "Could not save this answer draft on this device."
                }
            }
        }
    }

    val canSend get() = !sending && !recorder.isRecording &&
        (if (typing) answerText.isNotBlank() else recorder.recordedFile != null)

    fun send() {
        val audio = recorder.recordedFile
        sending = true
        error = null
        viewModelScope.launch {
            try {
                visit = if (typing) repository.answerByText(visitId, answerText)
                else repository.answerByVoice(visitId, audio!!)
                answerText = ""
                recorder.discard()
            } catch (e: AppException) {
                error = e.message
            } finally {
                sending = false
            }
        }
    }

    /** "Try again" after the AI failed: the backend continues from where it stopped. */
    fun retry() {
        sending = true
        error = null
        viewModelScope.launch {
            try {
                visit = repository.retryVisit(visitId)
            } catch (e: AppException) {
                error = e.message
            } finally {
                sending = false
            }
        }
    }

    override fun onCleared() = recorder.release()
}

@Composable
fun FollowUpScreen(repository: Repository, visitId: Long, onBack: () -> Unit, onDone: (Visit) -> Unit) {
    val context = LocalContext.current.applicationContext
    val vm: FollowUpViewModel = viewModel(key = "followUp-$visitId") { FollowUpViewModel(repository, visitId, context) }
    val visit = vm.visit

    LaunchedEffect(visit?.status) {
        // All questions answered (REVIEW) or already sent (READY): go to the next page.
        if (visit != null && (visit.isWaitingForReview || visit.status == "READY")) onDone(visit)
    }

    ScreenScaffold(title = if (visit?.intakeClarification == true) "Intake details" else "Follow-up questions", onBack = if (vm.sending) null else onBack) {
        StepIndicator(6)
        when {
            visit == null -> if (vm.error == null) Waiting("Loading…")
            vm.sending && visit.status == "FAILED" -> Waiting("Retrying the AI summary…")
            vm.sending -> {
                Text("Thank you", style = MaterialTheme.typography.headlineSmall)
                Waiting("Saving your answer and preparing the next question…")
            }
            visit.status == "FAILED" -> {
                ErrorMessage("Sorry, something went wrong while preparing your information.")
                visit.failureReason?.let { SecondaryText(it) }
                if (visit.canRetry) {
                    BigButton("Retry AI summary", onClick = vm::retry)
                    SecondaryText("Your visit details are saved.")
                } else {
                    SecondaryText("Please start a new visit, or tell the hospital staff.")
                }
            }
            visit.isProcessing -> Waiting("Preparing your information for the doctor…")
            visit.isWaitingForAnswer -> Question(vm, visit)
            else -> SecondaryText("This visit is not waiting for any answers.")
        }
        vm.error?.let { ErrorMessage(it) }
    }
}

@Composable
private fun Question(vm: FollowUpViewModel, visit: Visit) {
    val number = visit.questionsAsked
    Text(if (visit.intakeClarification) "Clarifying your intake" else "Follow-up $number of up to ${visit.maxQuestions}", style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.secondary)
    SecondaryText("Your doctor's assistant has read what you said and your documents, and needs a few more details.")

    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        modifier = Modifier.fillMaxWidth()) {
        Text(visit.pendingQuestion.orEmpty(), style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.padding(20.dp))
    }

    if (vm.typing) {
        OutlinedTextField(vm.answerText, { vm.answerText = it.take(2000) }, label = { Text("Your answer") },
            minLines = 3, modifier = Modifier.fillMaxWidth())
        TextButton(onClick = { vm.typing = false }) { Text("🎤 Answer by voice instead") }
    } else {
        VoiceRecorderPanel(vm.recorder, vm.viewModelScope, recordLabel = "🎤  Tap to answer")
        TextButton(onClick = { vm.recorder.discard(); vm.typing = true }) { Text("⌨ Type the answer instead") }
    }
    BigButton("Send answer", onClick = vm::send, enabled = vm.canSend)
    SecondaryText("If you don't know, you can say or type \"I don't know\". " +
        "You can check and change every answer on the last page.")
}
