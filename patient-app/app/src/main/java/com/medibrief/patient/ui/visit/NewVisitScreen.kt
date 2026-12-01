package com.medibrief.patient.ui.visit

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.medibrief.patient.data.AppException
import com.medibrief.patient.data.Doctor
import com.medibrief.patient.data.Report
import com.medibrief.patient.data.Repository
import com.medibrief.patient.data.Visit
import com.medibrief.patient.ui.components.BigButton
import com.medibrief.patient.ui.components.ErrorMessage
import com.medibrief.patient.ui.components.InfoCard
import com.medibrief.patient.ui.components.RecorderController
import com.medibrief.patient.ui.components.ScreenScaffold
import com.medibrief.patient.ui.components.SecondaryText
import com.medibrief.patient.ui.components.StepIndicator
import com.medibrief.patient.ui.components.VoiceRecorderPanel
import com.medibrief.patient.ui.components.Waiting
import com.medibrief.patient.ui.reports.ReportRow
import com.medibrief.patient.ui.reports.ReportUploadButtons
import kotlinx.coroutines.launch

/** The three steps of starting a visit, then sending it. */
enum class NewVisitStep { DOCTOR, DESCRIBE, REPORTS, SENDING }

class NewVisitViewModel(private val repository: Repository, context: Context) : ViewModel() {
    val recorder = RecorderController(context)

    var step by mutableStateOf(NewVisitStep.DOCTOR)
    var doctors by mutableStateOf<List<Doctor>?>(null)
        private set
    var doctor by mutableStateOf<Doctor?>(null)
    var typing by mutableStateOf(false)
    var typedText by mutableStateOf("")
    var reports by mutableStateOf<List<Report>?>(null)
        private set
    var selectedReports by mutableStateOf(setOf<Long>())
    /** How many reports were ticked because the patient marked them "Add to my next visit". */
    var preselectedCount by mutableStateOf(0)
        private set
    var uploading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)

    init {
        viewModelScope.launch {
            try {
                doctors = repository.doctors()
                val all = repository.reports()
                reports = all
                // Reports marked "Add to my next visit" in My reports start ticked.
                val marked = repository.localReports.nextVisitIds()
                selectedReports = all.map { it.id }.filter { it in marked }.toSet()
                preselectedCount = selectedReports.size
            } catch (e: AppException) {
                error = e.message
            }
        }
    }

    fun isSaved(report: Report) = repository.localReports.isSaved(report)

    val hasDescription get() = if (typing) typedText.isNotBlank() else recorder.recordedFile != null

    fun toggleReport(id: Long) {
        selectedReports = if (id in selectedReports) selectedReports - id else selectedReports + id
    }

    /** A report uploaded here is attached to this visit straight away. */
    fun upload(uri: Uri) = viewModelScope.launch {
        uploading = true
        error = null
        try {
            val report = repository.uploadReport(uri)
            selectedReports = selectedReports + report.id
            reports = repository.reports()
        } catch (e: AppException) {
            error = e.message
        } finally {
            uploading = false
        }
    }

    fun send(onResult: (Visit) -> Unit) {
        val chosen = doctor ?: return
        step = NewVisitStep.SENDING
        error = null
        viewModelScope.launch {
            try {
                val visit = repository.createVisit(
                    doctorId = chosen.id,
                    audio = if (typing) null else recorder.recordedFile,
                    description = if (typing) typedText else null,
                    reportIds = selectedReports.toList(),
                )
                if (visit.status == "FAILED") {
                    error = visit.failureReason ?: "Something went wrong. Please try again."
                    step = NewVisitStep.DESCRIBE
                } else {
                    // These reports are now part of a visit: no longer "for the next visit".
                    repository.localReports.clearForNextVisit(selectedReports)
                    onResult(visit)
                }
            } catch (e: AppException) {
                error = e.message
                step = NewVisitStep.REPORTS
            }
        }
    }

    override fun onCleared() = recorder.release()
}

@Composable
fun NewVisitScreen(repository: Repository, onBack: () -> Unit, onSent: (Visit) -> Unit) {
    val context = LocalContext.current.applicationContext
    val vm: NewVisitViewModel = viewModel { NewVisitViewModel(repository, context) }

    val back: () -> Unit = {
        when (vm.step) {
            NewVisitStep.DOCTOR -> onBack()
            NewVisitStep.DESCRIBE -> vm.step = NewVisitStep.DOCTOR
            NewVisitStep.REPORTS -> vm.step = NewVisitStep.DESCRIBE
            NewVisitStep.SENDING -> Unit
        }
    }

    ScreenScaffold(title = "New visit", onBack = if (vm.step == NewVisitStep.SENDING) null else back) {
        when (vm.step) {
            NewVisitStep.DOCTOR -> ChooseDoctor(vm)
            NewVisitStep.DESCRIBE -> Describe(vm)
            NewVisitStep.REPORTS -> ChooseReports(vm, onSent)
            NewVisitStep.SENDING -> {
                StepIndicator(4)
                Text("Preparing your questions…", style = MaterialTheme.typography.headlineSmall)
                Waiting("Reading what you said and your documents, like your doctor would. This can take up to a minute.")
                SecondaryText("Please keep the app open.")
            }
        }
        vm.error?.let { ErrorMessage(it) }
    }
}

@Composable
private fun ChooseDoctor(vm: NewVisitViewModel) {
    // Static safety note required by the plan (no emergency detection logic in the app).
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Text("If your symptoms are severe or sudden, go to the emergency department instead of waiting for OPD.",
            color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.padding(16.dp),
            style = MaterialTheme.typography.bodyLarge)
    }
    StepIndicator(1)
    Text("Choose your doctor", style = MaterialTheme.typography.titleLarge)
    val doctors = vm.doctors
    if (doctors == null) {
        if (vm.error == null) Waiting("Loading doctors…")
        return
    }
    doctors.forEach { d ->
        val selected = vm.doctor?.id == d.id
        Card(
            onClick = { vm.doctor = d; vm.step = NewVisitStep.DESCRIBE },
            colors = CardDefaults.cardColors(
                containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(d.fullName, style = MaterialTheme.typography.titleMedium)
                Text(listOfNotNull(d.specialization, d.hospitalName).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun Describe(vm: NewVisitViewModel) {
    StepIndicator(2)
    Text("Describe your problem", style = MaterialTheme.typography.titleLarge)
    InfoCard("Tell us what you feel, since when, and any medicines you are taking.")
    if (vm.typing) {
        OutlinedTextField(vm.typedText, { vm.typedText = it.take(5000) }, label = { Text("Your problem") },
            minLines = 5, modifier = Modifier.fillMaxWidth())
        TextButton(onClick = { vm.typing = false }) { Text("🎤 Record by voice instead") }
    } else {
        VoiceRecorderPanel(vm.recorder, vm.viewModelScope)
        TextButton(onClick = { vm.recorder.discard(); vm.typing = true }) { Text("⌨ Type instead") }
    }
    BigButton("Next: add documents", onClick = { vm.step = NewVisitStep.REPORTS },
        enabled = vm.hasDescription && !vm.recorder.isRecording)
}

@Composable
private fun ChooseReports(vm: NewVisitViewModel, onSent: (Visit) -> Unit) {
    StepIndicator(3)
    Text("Add your documents", style = MaterialTheme.typography.titleLarge)
    SecondaryText("Lab reports, prescriptions, or photos of the medicines you take (the strip, bottle or box). " +
        "We match medicine photos to your prescription. If you have nothing, just continue.")
    if (vm.preselectedCount > 0) {
        InfoCard("${vm.preselectedCount} report${if (vm.preselectedCount == 1) " you" else "s you"} added for this visit " +
            "${if (vm.preselectedCount == 1) "is" else "are"} already ticked.")
    }
    val reports = vm.reports
    when {
        reports == null -> Waiting("Loading your reports…")
        reports.isEmpty() -> SecondaryText("You have no documents yet. You can add one below.")
        else -> reports.forEach { r ->
            ReportRow(r, savedOnPhone = vm.isSaved(r), trailing = {
                Checkbox(checked = r.id in vm.selectedReports, onCheckedChange = { vm.toggleReport(r.id) })
            }) { vm.toggleReport(r.id) }
        }
    }
    Text("Add a new document", style = MaterialTheme.typography.titleMedium)
    ReportUploadButtons(enabled = !vm.uploading, onPicked = vm::upload)
    if (vm.uploading) Waiting("Uploading…")
    val count = vm.selectedReports.size
    // Documents are optional: with none ticked the button says so, and the visit goes on.
    BigButton(
        if (count == 0) "I have no documents, continue"
        else "Next: questions ($count document${if (count == 1) "" else "s"})",
        onClick = { vm.send(onSent) },
        enabled = !vm.uploading,
    )
}
