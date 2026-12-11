package com.medibrief.patient.ui.visit

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewModelScope
import com.medibrief.patient.data.HealthProfile
import com.medibrief.patient.data.IntakeCategory
import com.medibrief.patient.data.MAX_VISIT_AUDIO_TOTAL_BYTES
import com.medibrief.patient.data.Report
import com.medibrief.patient.data.Repository
import com.medibrief.patient.data.Visit
import com.medibrief.patient.ui.components.BigButton
import com.medibrief.patient.ui.components.AudioPreview
import com.medibrief.patient.ui.components.AudioPreviewDialog
import com.medibrief.patient.ui.components.ErrorMessage
import com.medibrief.patient.ui.components.ScreenScaffold
import com.medibrief.patient.ui.components.SecondaryText
import com.medibrief.patient.ui.components.StepIndicator
import com.medibrief.patient.ui.components.VoiceRecorderPanel
import com.medibrief.patient.ui.components.Waiting
import com.medibrief.patient.ui.home.HealthProfileFields
import com.medibrief.patient.ui.reports.ReportUploadButtons
import com.medibrief.patient.ui.reports.ReportPreviewDialog

@Composable
fun NewVisitScreen(repository: Repository, onBack: () -> Unit, onSent: (Visit) -> Unit) {
    val context = LocalContext.current.applicationContext
    val vm: NewVisitViewModel = viewModel { NewVisitViewModel(repository, context) }
    val back = { vm.back(onBack) }
    val category = when (vm.step) {
        NewVisitStep.REPORTS -> IntakeCategory.REPORT
        NewVisitStep.MEDICINES -> IntakeCategory.PRESCRIPTION_OR_MEDICINE
        else -> null
    }
    val noDocumentsSelected = vm.selectedReports.isEmpty() || category?.let(vm::selectedDocuments)?.isEmpty() == true
    val sharingHistory = vm.includeCurrentProfile || vm.selectedHistory.isNotEmpty()
    val nextLabel = when (vm.step) {
        NewVisitStep.AUDIO -> "Next: reports"
        NewVisitStep.REPORTS -> if (noDocumentsSelected) "Continue without reports"
            else "Next: prescriptions and medicines"
        NewVisitStep.MEDICINES -> if (noDocumentsSelected) "Continue without prescriptions or medicines"
            else "Next: health history"
        NewVisitStep.HISTORY -> if (sharingHistory) "Continue to follow-up" else "Continue without health history"
        else -> null
    }
    BackHandler(enabled = vm.step != NewVisitStep.DOCTOR, onBack = back)

    key(vm.step, vm.historyDraft != null) {
        ScreenScaffold(
            title = "New visit",
            onBack = back.takeUnless { vm.busy || vm.recorder.isRecording || vm.step == NewVisitStep.SENDING },
            actions = {
                if (vm.step != NewVisitStep.DOCTOR && vm.step != NewVisitStep.SENDING) {
                    TextButton(enabled = !vm.busy && !vm.recorder.isRecording, onClick = { vm.leave(onBack) }) {
                        Text("Save & exit")
                    }
                }
            },
            bottomBar = {
                if (nextLabel != null && (vm.step != NewVisitStep.HISTORY || vm.historyDraft == null)) {
                    Surface(tonalElevation = 2.dp) {
                        Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center) {
                            Box(Modifier.widthIn(max = 600.dp)) {
                                BigButton(nextLabel, enabled = vm.canAdvance, onClick = { vm.next(onSent) })
                            }
                        }
                    }
                }
            },
        ) {
            StepIndicator(vm.step.ordinal + 1)
            vm.error?.let { ErrorMessage(it) }
            when (vm.step) {
                NewVisitStep.DOCTOR -> ChooseDoctor(vm)
                NewVisitStep.AUDIO -> Describe(vm, repository)
                NewVisitStep.REPORTS, NewVisitStep.MEDICINES -> {
                    val documentCategory = checkNotNull(category)
                    ChooseDocuments(vm, repository, documentCategory) { vm.skipDocuments(documentCategory, onSent) }
                }
                NewVisitStep.HISTORY -> ChooseHealthHistory(vm) { vm.skipHealthHistory(onSent) }
                NewVisitStep.SENDING -> Waiting("Sending your intake and preparing follow-up questions…")
            }
        }
    }
}

@Composable
private fun ChooseDoctor(vm: NewVisitViewModel) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Text("If your symptoms are severe or sudden, go to the emergency department instead of waiting for OPD.",
            color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.padding(16.dp),
            style = MaterialTheme.typography.bodyLarge)
    }
    val doctors = vm.doctors
    when {
        vm.loading -> Waiting("Loading doctors…")
        doctors == null -> TextButton(onClick = vm::loadDoctors) { Text("Retry loading doctors") }
        doctors.isEmpty() -> SecondaryText("No doctors are available.")
        else -> doctors.forEach { doctor ->
            Card(onClick = { vm.chooseDoctor(doctor) },
                colors = CardDefaults.cardColors(containerColor = if (vm.doctor?.id == doctor.id)
                    MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(doctor.fullName, style = MaterialTheme.typography.titleMedium)
                    val detail = listOfNotNull(doctor.specialization, doctor.hospitalName).joinToString(" · ")
                    if (detail.isNotEmpty()) SecondaryText(detail)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Describe(vm: NewVisitViewModel, repository: Repository) {
    var preview by remember { mutableStateOf<AudioPreview?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), vm::addAudioFiles)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val labels = listOf(DescriptionSource.AUDIO to "Audio", DescriptionSource.TYPE to "Type",
            DescriptionSource.PREVIOUS to "Past visits")
        labels.forEach { (source, label) ->
            FilterChip(selected = vm.descriptionSource == source, enabled = !vm.recorder.isRecording && !vm.busy,
                onClick = { vm.chooseSource(source) }, label = { Text(label) })
        }
    }
    when (vm.descriptionSource) {
        DescriptionSource.AUDIO -> {
            SecondaryText("Record a description or select audio files up to 15 MB each.")
            VoiceRecorderPanel(vm.recorder, vm.viewModelScope, recordLabel = "Record a description", enabled = !vm.busy)
            if (vm.recorder.recordedFile != null) {
                TextButton(enabled = !vm.busy, onClick = vm.recorder::discard) { Text("Remove microphone recording") }
            }
            BigButton("Add audio files", secondary = true, enabled = !vm.busy && !vm.recorder.isRecording,
                onClick = { picker.launch(arrayOf("audio/*", "application/ogg")) })
            vm.audioFiles.forEach { file ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                        Text(file.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        Row {
                            val audio = vm.audioForPreview(file)
                            TextButton(enabled = audio != null && !vm.busy && !vm.recorder.isRecording, onClick = {
                                vm.recorder.stopPlaying()
                                audio?.let { preview = AudioPreview.Local(file.name, it) }
                            }) { Text("Listen") }
                            TextButton(enabled = !vm.busy, onClick = { vm.removeAudioFile(file) }) { Text("Remove") }
                        }
                    }
                }
            }
            if (vm.busy) Waiting("Reading your audio files…")
            if (vm.audioBytes > MAX_VISIT_AUDIO_TOTAL_BYTES) ErrorMessage("Remove an audio file to stay within 60 MB.")
        }
        DescriptionSource.TYPE -> OutlinedTextField(vm.typedText, { vm.typedText = it.take(5000) },
            label = { Text("Your symptoms") }, minLines = 5, modifier = Modifier.fillMaxWidth())
        DescriptionSource.PREVIOUS -> PreviousIntakePicker(vm) { preview = it }
    }
    preview?.let { AudioPreviewDialog(repository, it, onClose = { preview = null }) }
}

@Composable
private fun PreviousIntakePicker(vm: NewVisitViewModel, onPreview: (AudioPreview.Visit) -> Unit) {
    val intakes = vm.previousIntakes
    when {
        vm.loading -> Waiting("Loading past visits…")
        intakes == null -> TextButton(onClick = vm::loadPastVisits) { Text("Retry loading past visits") }
        intakes.isEmpty() -> SecondaryText("No earlier recordings or descriptions are available.")
        else -> {
            SecondaryText("Choose a recording or description that still applies to this visit.")
            intakes.forEach { intake ->
                val selected = vm.selectedIntake?.visitId == intake.visitId
                Card(onClick = { vm.selectedIntake = intake }, modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surface)) {
                    Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RadioButton(selected = selected, onClick = null)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            val kind = if (intake.hasRecording) "Recording" else "Description"
                            Text(listOf(kind, visitDate(intake.createdAt)).joinToString(" · "),
                                style = MaterialTheme.typography.titleMedium)
                            if (intake.description.isNotBlank()) {
                                Text(intake.description, style = MaterialTheme.typography.bodyMedium,
                                    maxLines = if (selected) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
                            }
                            if (intake.availableRecordings > 0) {
                                TextButton(onClick = { onPreview(AudioPreview.Visit(intake.visitId, intake.availableRecordings)) }) {
                                    Text(if (intake.availableRecordings == 1) "Listen to recording" else "Listen to recordings")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChooseDocuments(vm: NewVisitViewModel, repository: Repository, category: IntakeCategory, onSkip: () -> Unit) {
    val medicines = category == IntakeCategory.PRESCRIPTION_OR_MEDICINE
    var showOtherFiles by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<Report?>(null) }
    SecondaryText(if (medicines) "Add prescriptions as images or PDFs, and photos of medicine packaging. This step is optional."
        else "Add lab results or other medical reports as images or PDFs. This step is optional.")
    vm.selectedDocuments(category)?.let { selected ->
        SecondaryText(if (selected.isEmpty()) "No files selected" else "${selected.size} selected")
        if (selected.isNotEmpty()) {
            TextButton(enabled = vm.canAdvance, onClick = onSkip) {
                Text(if (medicines) "Continue without prescriptions or medicines" else "Continue without reports")
            }
        }
    }
    ReportUploadButtons(enabled = !vm.busy && !vm.loading,
        onPicked = { uri -> vm.uploadDocuments(listOf(uri), category) },
        onMultiplePicked = { uris -> vm.uploadDocuments(uris, category) })
    if (vm.busy) Waiting("Uploading documents…")

    val documents = vm.reports
    when {
        vm.loading -> Waiting("Loading saved documents…")
        documents == null -> TextButton(onClick = vm::loadReports) { Text("Retry loading saved documents") }
        documents.isNotEmpty() -> {
            val here = documents.filter { vm.documentSection(it) == category }
            val other = documents.filter { vm.documentSection(it) != category }
            Text("Saved files", style = MaterialTheme.typography.titleMedium)
            here.forEach { document ->
                IntakeDocument(document, document.id in vm.selectedReports, inThisSection = true,
                    onSelect = { vm.toggleReport(document, category) }, onPreview = { preview = document })
            }
            if (other.isNotEmpty()) {
                if (here.isNotEmpty()) {
                    TextButton(onClick = { showOtherFiles = !showOtherFiles }) {
                        Text(if (showOtherFiles) "Hide other saved files" else "Browse other saved files")
                    }
                }
                if (showOtherFiles || here.isEmpty()) other.forEach { document ->
                    IntakeDocument(document, document.id in vm.selectedReports, inThisSection = false,
                        onSelect = { vm.toggleReport(document, category) }, onPreview = { preview = document })
                }
            }
        }
    }
    preview?.let { ReportPreviewDialog(repository, it, onClose = { preview = null }) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IntakeDocument(report: Report, selected: Boolean, inThisSection: Boolean,
                           onSelect: () -> Unit, onPreview: () -> Unit) {
    val attachedHere = selected && inThisSection
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = if (attachedHere)
        MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
            Text(report.originalFilename, style = MaterialTheme.typography.titleMedium, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
            SecondaryText(visitDate(report.uploadedAt))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onPreview) { Text("Preview") }
                TextButton(onClick = onSelect) {
                    Text(when {
                        attachedHere -> "Remove"
                        selected -> "Move here"
                        else -> "Add"
                    })
                }
            }
        }
    }
}

@Composable
private fun ChooseHealthHistory(vm: NewVisitViewModel, onSkip: () -> Unit) {
    val draft = vm.historyDraft
    if (draft != null) {
        Text("New health history version", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(vm.historyLabel, { vm.historyLabel = it.take(100) }, enabled = !vm.busy,
            label = { Text("Version name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        HealthProfileFields(draft, vm.busy) { vm.historyDraft = it }
        BigButton(if (vm.busy) "Saving…" else "Save version", enabled = !vm.busy && vm.historyLabel.isNotBlank() && draft.hasDetails(),
            onClick = vm::saveHistory)
        TextButton(enabled = !vm.busy, onClick = vm::closeHistoryEditor) { Text("Cancel") }
        return
    }

    SecondaryText("Health history is optional. Choose what you want to share with this doctor.")
    val selectedCount = vm.selectedHistory.size + if (vm.includeCurrentProfile) 1 else 0
    SecondaryText(if (selectedCount == 0) "No health history selected" else "$selectedCount selected")
    if (selectedCount > 0) {
        TextButton(enabled = vm.canAdvance, onClick = onSkip) { Text("Continue without health history") }
    }
    val versions = vm.history
    when {
        vm.loading -> Waiting("Loading your health history…")
        versions == null -> TextButton(onClick = vm::loadHealth) { Text("Retry loading health history") }
        else -> {
            val profile = vm.currentProfile
            if (profile?.hasDetails() == true) {
                SelectionCard("Current health profile", historyPreview(profile), vm.includeCurrentProfile) {
                    vm.includeCurrentProfile = !vm.includeCurrentProfile
                }
            }
            versions.forEach { version ->
                SelectionCard(version.label, listOf(visitDate(version.createdAt), historyPreview(version.profile)).joinToString(" · "),
                    version.id in vm.selectedHistory) { vm.toggleHistory(version.id) }
            }
            if (profile?.hasDetails() != true && versions.isEmpty()) SecondaryText("No health history is saved yet.")
            BigButton("Add a health history version", secondary = true, onClick = { vm.historyDraft = HealthProfile() })
        }
    }
}

private fun historyPreview(profile: HealthProfile) =
    listOfNotNull(profile.knownConditions, profile.medicalHistory, profile.familyHistory, profile.otherHealthInfo, profile.place)
        .filter { it.isNotBlank() }.joinToString(" · ")

@Composable
private fun SelectionCard(title: String, detail: String, selected: Boolean, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surface)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Checkbox(checked = selected, onCheckedChange = null)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(detail, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
