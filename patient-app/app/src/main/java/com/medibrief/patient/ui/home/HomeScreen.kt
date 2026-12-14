package com.medibrief.patient.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.medibrief.patient.data.AppException
import com.medibrief.patient.data.GuidedVisitDraft
import com.medibrief.patient.data.Repository
import com.medibrief.patient.data.Visit
import com.medibrief.patient.ui.components.BigButton
import com.medibrief.patient.ui.components.ErrorMessage
import com.medibrief.patient.ui.components.PatientBanner
import com.medibrief.patient.ui.components.ScreenScaffold
import com.medibrief.patient.ui.components.SecondaryText
import com.medibrief.patient.ui.visit.visitDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun HomeScreen(
    name: String,
    repository: Repository,
    onNewVisit: () -> Unit,
    onContinueDraft: (Visit) -> Unit,
    onReports: () -> Unit,
    onVisits: () -> Unit,
    onHealthProfile: () -> Unit,
    onLogout: () -> Unit,
) {
    val store = remember(repository) { repository.intakeDraftStore() }
    val scope = rememberCoroutineScope()
    var local by remember { mutableStateOf<GuidedVisitDraft?>(null) }
    var online by remember { mutableStateOf<List<Visit>>(emptyList()) }
    var matchingDraft by remember { mutableStateOf<Long?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var loadedLocal by remember { mutableStateOf(false) }
    var discard by remember { mutableStateOf<DraftToDiscard?>(null) }
    var discarding by remember { mutableStateOf(false) }

    LaunchedEffect(reload) {
        error = null
        local = withContext(Dispatchers.IO) { store?.load() }
        loadedLocal = true
        try {
            val visits = repository.visits()
            val key = local?.id
            val matched = key?.let { id -> visits.firstOrNull { it.clientDraftId == id } }
            matchingDraft = matched?.id
            if (matched != null && (matched.submitted || matched.status != "FAILED" || matched.canRetry)) {
                withContext(Dispatchers.IO) { store?.discard() }
                local = null
                matchingDraft = null
            }
            online = visits.filter { !it.submitted && it.id != matchingDraft }
        } catch (e: AppException) {
            error = e.message ?: "Could not load online drafts."
        }
    }

    ScreenScaffold(title = "MediBrief", actions = { TextButton(onClick = onLogout) { Text("Log out") } }) {
        PatientBanner("Hello, $name") {
            if (local == null) BigButton("Start a new visit", enabled = loadedLocal && !discarding, onClick = onNewVisit)
        }
        if (local != null || online.isNotEmpty()) {
            Text("Visit drafts", style = MaterialTheme.typography.titleLarge)
            local?.let { draft ->
                DraftCard(draft.doctor.fullName, localDraftStage(draft.step), !discarding,
                    onContinue = onNewVisit,
                    onDiscard = { discard = DraftToDiscard(matchingDraft, isLocal = true) })
            }
            online.forEach { visit ->
                DraftCard(visit.doctorName ?: "Doctor", "${onlineDraftStage(visit)} · ${visitDate(visit.createdAt)}",
                    !discarding, onContinue = { onContinueDraft(visit) },
                    onDiscard = { discard = DraftToDiscard(visit.id, isLocal = false) })
            }
        }
        error?.let {
            ErrorMessage(it)
            TextButton(enabled = !discarding, onClick = { reload++ }) { Text("Refresh drafts") }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PortalLink("My visits", "Visit history and summaries", onVisits)
            PortalLink("My reports", "Lab reports and documents", onReports)
            PortalLink("Health profile", "Medical and family history", onHealthProfile)
        }
    }

    discard?.let { target ->
        AlertDialog(
            onDismissRequest = { if (!discarding) discard = null },
            title = { Text("Discard this visit draft?") },
            text = { Text("Your progress on this visit will be removed. Reports you already added to My reports will stay there.") },
            confirmButton = {
                TextButton(enabled = !discarding, onClick = {
                    discarding = true
                    error = null
                    scope.launch {
                        try {
                            target.id?.let { id ->
                                repository.discardVisitDraft(id)
                                withContext(Dispatchers.IO) { store?.stages(id)?.discard() }
                            }
                            if (target.isLocal) {
                                withContext(Dispatchers.IO) { store?.discard() }
                                local = null
                                matchingDraft = null
                            } else online = online.filter { it.id != target.id }
                        } catch (e: AppException) {
                            error = e.message ?: "Could not discard this draft."
                        } finally {
                            discarding = false
                            discard = null
                        }
                    }
                }) { Text("Discard") }
            },
            dismissButton = { TextButton(enabled = !discarding, onClick = { discard = null }) { Text("Keep draft") } },
        )
    }
}

private data class DraftToDiscard(val id: Long?, val isLocal: Boolean)

@Composable
private fun DraftCard(doctor: String, stage: String, enabled: Boolean, onContinue: () -> Unit, onDiscard: () -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(doctor, style = MaterialTheme.typography.titleMedium)
            SecondaryText(stage)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(enabled = enabled, onClick = onContinue) { Text("Continue") }
                TextButton(enabled = enabled, onClick = onDiscard) { Text("Discard") }
            }
        }
    }
}

private fun localDraftStage(step: String) = when (step) {
    "REPORTS" -> "Reports"
    "MEDICINES" -> "Prescriptions and medicines"
    "HISTORY", "SENDING" -> "Health history"
    "DOCTOR" -> "Choose a doctor"
    else -> "Visit description"
}

private fun onlineDraftStage(visit: Visit) = when {
    visit.isWaitingForReview -> "Review and submit"
    visit.isWaitingForAnswer -> "Follow-up questions"
    visit.status == "FAILED" -> "Intake interrupted"
    else -> "Preparing intake"
}

@Composable
private fun PortalLink(title: String, detail: String, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth(),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 15.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
            }
            Text("›", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clearAndSetSemantics {})
        }
    }
}
