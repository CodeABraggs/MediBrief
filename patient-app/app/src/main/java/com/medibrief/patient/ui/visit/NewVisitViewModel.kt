package com.medibrief.patient.ui.visit

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.medibrief.patient.data.AppException
import com.medibrief.patient.data.Doctor
import com.medibrief.patient.data.DraftAudio
import com.medibrief.patient.data.GuidedVisitDraft
import com.medibrief.patient.data.HealthHistoryVersion
import com.medibrief.patient.data.HealthProfile
import com.medibrief.patient.data.IntakeCategory
import com.medibrief.patient.data.MAX_VISIT_AUDIO_TOTAL_BYTES
import com.medibrief.patient.data.PreviousIntake
import com.medibrief.patient.data.Report
import com.medibrief.patient.data.Repository
import com.medibrief.patient.data.Visit
import com.medibrief.patient.ui.components.RecorderController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.UUID

internal enum class NewVisitStep { DOCTOR, AUDIO, REPORTS, MEDICINES, HISTORY, SENDING }
internal enum class DescriptionSource { AUDIO, TYPE, PREVIOUS }

internal class NewVisitViewModel(private val repository: Repository, context: Context) : ViewModel() {
    private val store = checkNotNull(repository.intakeDraftStore())
    private val restored = store.load()
    private var draftId by mutableStateOf(restored?.id ?: UUID.randomUUID().toString())
    private val saveLock = Mutex()
    val recorder = RecorderController(context, store.directory)

    var step by mutableStateOf(restored?.step?.let { saved -> NewVisitStep.entries.find { it.name == saved } }
        ?.let { if (it == NewVisitStep.SENDING) NewVisitStep.HISTORY else it } ?: NewVisitStep.DOCTOR)
        private set
    var doctors by mutableStateOf<List<Doctor>?>(null)
        private set
    var doctor by mutableStateOf(restored?.doctor)
        private set
    var descriptionSource by mutableStateOf(DescriptionSource.entries.find { it.name == restored?.source } ?: DescriptionSource.AUDIO)
        private set
    var typedText by mutableStateOf(restored?.typedText.orEmpty())
    var audioFiles by mutableStateOf(restored?.audioFiles.orEmpty().filter { store.file(it.fileName) != null })
        private set
    var previousIntakes by mutableStateOf<List<PreviousIntake>?>(null)
        private set
    var selectedIntake by mutableStateOf(restored?.previousIntake)
    var reports by mutableStateOf<List<Report>?>(null)
        private set
    var selectedReports by mutableStateOf(restored?.reportIds.orEmpty())
        private set
    private var documentSections by mutableStateOf(restored?.documentSections.orEmpty())
    private var reportsLoaded by mutableStateOf(restored?.reportsLoaded == true)
    var currentProfile by mutableStateOf<HealthProfile?>(null)
        private set
    var includeCurrentProfile by mutableStateOf(restored?.includeCurrentProfile ?: false)
    var history by mutableStateOf<List<HealthHistoryVersion>?>(null)
        private set
    var selectedHistory by mutableStateOf(restored?.historyIds.orEmpty())
        private set
    var historyDraft by mutableStateOf(restored?.historyDraft)
    var historyLabel by mutableStateOf(restored?.historyLabel.orEmpty())
    private var loadingSteps by mutableStateOf(setOf<NewVisitStep>())
    val loading get() = step in loadingSteps
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    init {
        store.file(restored?.recordingName)?.let { recorder.restore(it, restored?.recordingSeconds ?: 0) }
        loadStep(step)
    }

    private val autosave = viewModelScope.launch {
        snapshotFlow { draftSnapshot() }.collect { draft -> if (draft != null) saveDraft(draft) }
    }

    val audioBytes get() = audioFiles.sumOf { it.bytes } + (recorder.recordedFile?.length() ?: 0L)
    val canAdvance get() = !busy && !recorder.isRecording && when (step) {
        NewVisitStep.DOCTOR -> doctor != null
        NewVisitStep.AUDIO -> when (descriptionSource) {
            DescriptionSource.AUDIO -> audioBytes in 1..MAX_VISIT_AUDIO_TOTAL_BYTES
            DescriptionSource.TYPE -> typedText.isNotBlank()
            DescriptionSource.PREVIOUS -> selectedIntake != null
        }
        NewVisitStep.REPORTS, NewVisitStep.MEDICINES -> !loading
        NewVisitStep.HISTORY -> !loading && historyDraft == null
        NewVisitStep.SENDING -> false
    }

    fun loadDoctors() = load { doctors = repository.doctors() }

    fun chooseDoctor(value: Doctor) {
        doctor = value
        show(NewVisitStep.AUDIO)
    }

    fun next(onResult: (Visit) -> Unit) {
        if (!canAdvance) return
        if (step == NewVisitStep.HISTORY) send(onResult)
        else show(NewVisitStep.entries[step.ordinal + 1])
    }

    fun back(onExit: () -> Unit) {
        if (busy || recorder.isRecording || step == NewVisitStep.SENDING) return
        if (step == NewVisitStep.DOCTOR) leave(onExit)
        else if (step == NewVisitStep.HISTORY && historyDraft != null) closeHistoryEditor()
        else show(NewVisitStep.entries[step.ordinal - 1])
    }

    fun leave(onExit: () -> Unit) {
        if (busy || recorder.isRecording || step == NewVisitStep.SENDING) return
        recorder.stopPlaying()
        update {
            val draft = draftSnapshot()
            autosave.cancelAndJoin()
            if (draft == null || saveDraft(draft)) {
                onExit()
            }
        }
    }

    private fun show(destination: NewVisitStep) {
        recorder.stopPlaying()
        error = null
        step = destination
        loadStep(destination)
    }

    private fun loadStep(destination: NewVisitStep) {
        when (destination) {
            NewVisitStep.DOCTOR -> if (doctors == null) loadDoctors()
            NewVisitStep.AUDIO -> if (descriptionSource == DescriptionSource.PREVIOUS && previousIntakes == null) loadPastVisits()
            NewVisitStep.REPORTS, NewVisitStep.MEDICINES -> if (reports == null) loadReports()
            NewVisitStep.HISTORY -> if (history == null) loadHealth()
            NewVisitStep.SENDING -> Unit
        }
    }

    fun chooseSource(source: DescriptionSource) {
        if (busy || recorder.isRecording) return
        recorder.stopPlaying()
        descriptionSource = source
        error = null
        if (source == DescriptionSource.PREVIOUS && previousIntakes == null) loadPastVisits()
    }

    fun loadPastVisits() = load { previousIntakes = repository.previousIntakes() }

    fun addAudioFiles(uris: List<Uri>) {
        if (busy || uris.isEmpty()) return
        update {
            val failures = mutableListOf<String>()
            for (uri in uris.distinct()) {
                try {
                    val audio = repository.importVisitAudio(uri)
                    if (audio.size + audioBytes > MAX_VISIT_AUDIO_TOTAL_BYTES) {
                        failures += "Skipped ${audio.name}. The combined audio exceeds 60 MB."
                    } else {
                        audioFiles = audioFiles + withContext(Dispatchers.IO) { store.addAudio(audio) }
                    }
                } catch (e: AppException) {
                    failures += e.message.orEmpty()
                }
            }
            error = failures.distinct().takeIf { it.isNotEmpty() }?.joinToString("\n")
        }
    }

    fun removeAudioFile(file: DraftAudio) {
        audioFiles = audioFiles - file
        viewModelScope.launch(Dispatchers.IO) { store.file(file.fileName)?.delete() }
        error = null
    }

    fun audioForPreview(file: DraftAudio) = store.file(file.fileName)

    fun loadReports() = load {
        val existing = repository.reports()
        val marked = repository.localReports.nextVisitIds()
        reports = existing
        if (!reportsLoaded) selectedReports = existing.map { it.id }.filter { it in marked }.toSet()
        reportsLoaded = true
    }

    fun documentSection(report: Report) = documentSections[report.id] ?: report.visitCategory

    fun selectedDocuments(category: IntakeCategory) = reports?.filter {
        it.id in selectedReports && documentSection(it) == category
    }

    fun skipDocuments(category: IntakeCategory, onResult: (Visit) -> Unit) {
        if (!canAdvance) return
        val documents = selectedDocuments(category) ?: return
        val ids = documents.map { it.id }.toSet()
        selectedReports = selectedReports - ids
        documentSections = documentSections - ids
        next(onResult)
    }

    fun toggleReport(report: Report, category: IntakeCategory) {
        if (report.id in selectedReports && documentSection(report) == category) {
            selectedReports = selectedReports - report.id
            documentSections = documentSections - report.id
        } else {
            selectedReports = selectedReports + report.id
            documentSections = if (category == report.visitCategory) documentSections - report.id
                else documentSections + (report.id to category)
        }
    }

    fun uploadDocuments(uris: List<Uri>, category: IntakeCategory) {
        if (busy || uris.isEmpty()) return
        update {
            val failures = mutableListOf<String>()
            for (uri in uris.distinct()) {
                try {
                    val report = repository.uploadReport(uri, category)
                    selectedReports = selectedReports + report.id
                    reports = listOf(report) + reports.orEmpty()
                } catch (e: AppException) {
                    failures += e.message.orEmpty()
                }
            }
            error = failures.distinct().takeIf { it.isNotEmpty() }?.joinToString("\n")
        }
    }

    fun loadHealth() = load {
        val (profile, versions) = coroutineScope {
            val profile = async { repository.healthProfile() }
            val versions = async { repository.healthHistory() }
            profile.await() to versions.await()
        }
        currentProfile = profile
        if (restored?.includeCurrentProfile == null) includeCurrentProfile = profile.hasDetails()
        history = versions
    }

    fun toggleHistory(id: Long) {
        selectedHistory = toggle(selectedHistory, id)
    }

    fun skipHealthHistory(onResult: (Visit) -> Unit) {
        if (!canAdvance) return
        includeCurrentProfile = false
        selectedHistory = emptySet()
        next(onResult)
    }

    fun closeHistoryEditor() {
        historyLabel = ""
        historyDraft = null
        error = null
    }

    fun saveHistory() {
        val draft = historyDraft ?: return
        if (busy || historyLabel.isBlank() || !draft.hasDetails()) return
        update {
            val saved = repository.saveHealthHistory(historyLabel.trim(), draft)
            history = listOf(saved) + history.orEmpty()
            selectedHistory = selectedHistory + saved.id
            closeHistoryEditor()
        }
    }

    private fun send(onResult: (Visit) -> Unit) {
        val chosen = doctor ?: return
        val draft = draftSnapshot() ?: return
        step = NewVisitStep.SENDING
        update {
            try {
                saveDraft(draft)
                val audio = descriptionSource == DescriptionSource.AUDIO
                val files = if (audio) audioFiles.map { metadata ->
                    store.audio(metadata) ?: throw AppException("An audio file is missing. Remove it and choose it again.")
                } else emptyList()
                val visit = repository.createVisit(
                    doctorId = chosen.id,
                    audio = recorder.recordedFile.takeIf { audio },
                    importedAudio = files,
                    description = typedText.takeIf { descriptionSource == DescriptionSource.TYPE },
                    reportIds = selectedReports.toList(),
                    previousVisitId = selectedIntake?.visitId.takeIf { descriptionSource == DescriptionSource.PREVIOUS },
                    includeCurrentProfile = includeCurrentProfile,
                    healthHistoryIds = selectedHistory.toList(),
                    clientDraftId = draft.id,
                )
                if (visit.status == "FAILED" && !visit.canRetry) {
                    step = NewVisitStep.AUDIO
                    error = visit.failureReason ?: "Could not process your description."
                    repository.discardVisitDraft(visit.id)
                    draftId = UUID.randomUUID().toString()
                } else {
                    repository.localReports.clearForNextVisit(selectedReports)
                    autosave.cancelAndJoin()
                    withContext(Dispatchers.IO) { store.discard() }
                    onResult(visit)
                }
            } catch (e: AppException) {
                step = NewVisitStep.HISTORY
                throw e
            }
        }
    }

    private fun draftSnapshot(): GuidedVisitDraft? = doctor?.let { chosen ->
        GuidedVisitDraft(draftId, chosen, step.name, descriptionSource.name, typedText, selectedIntake,
            audioFiles, recorder.recordedFile?.name, if (recorder.recordedFile == null) 0 else recorder.seconds,
            selectedReports, reportsLoaded, includeCurrentProfile.takeIf { currentProfile != null || restored?.includeCurrentProfile != null },
            selectedHistory, historyDraft, historyLabel, documentSections)
    }

    private suspend fun saveDraft(draft: GuidedVisitDraft): Boolean = saveLock.withLock {
        try {
            withContext(Dispatchers.IO) { store.save(draft) }
            true
        } catch (e: IOException) {
            error = "Could not save the draft on this device."
            false
        }
    }

    private fun load(block: suspend () -> Unit) {
        val destination = step
        if (destination in loadingSteps) return
        loadingSteps = loadingSteps + destination
        error = null
        viewModelScope.launch {
            try { block() } catch (e: AppException) {
                if (step == destination) error = e.message
            } finally {
                loadingSteps = loadingSteps - destination
            }
        }
    }

    private fun update(block: suspend () -> Unit) {
        busy = true
        error = null
        viewModelScope.launch {
            try { block() } catch (e: AppException) {
                error = e.message
            } finally {
                busy = false
            }
        }
    }

    override fun onCleared() {
        recorder.release()
    }
}

private fun toggle(ids: Set<Long>, id: Long) = if (id in ids) ids - id else ids + id
