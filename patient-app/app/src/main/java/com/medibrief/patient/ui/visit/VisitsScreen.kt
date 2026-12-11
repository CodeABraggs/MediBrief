package com.medibrief.patient.ui.visit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.medibrief.patient.data.AppException
import com.medibrief.patient.data.Repository
import com.medibrief.patient.data.Visit
import com.medibrief.patient.ui.components.BigButton
import com.medibrief.patient.ui.components.ErrorMessage
import com.medibrief.patient.ui.components.ScreenScaffold
import com.medibrief.patient.ui.components.SecondaryText
import com.medibrief.patient.ui.components.Waiting
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Past visits and their status. A visit waiting for answers or for the review can be continued. */
@Composable
fun VisitsScreen(repository: Repository, onBack: () -> Unit, onContinue: (Visit) -> Unit, onSummary: (Long) -> Unit) {
    var visits by remember { mutableStateOf<List<Visit>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        try {
            visits = repository.visits().filter { it.submitted }
        } catch (e: AppException) {
            error = e.message
        }
    }

    ScreenScaffold(title = "My visits", onBack = onBack) {
        error?.let { ErrorMessage(it) }
        val list = visits
        when {
            list == null -> if (error == null) Waiting("Loading…")
            list.isEmpty() -> SecondaryText("You have no visits yet.")
            else -> list.forEach { v ->
                val action: (() -> Unit)? = when {
                    v.status == "READY" -> ({ onSummary(v.id) })
                    v.isWaitingForAnswer || v.isWaitingForReview || v.isProcessing || v.canRetry -> ({ onContinue(v) })
                    else -> null
                }
                val content: @Composable () -> Unit = { VisitHistoryItem(v) }
                val colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                if (action == null) Card(Modifier.fillMaxWidth(), colors = colors) { content() }
                else Card(onClick = action, modifier = Modifier.fillMaxWidth(), colors = colors) { content() }
            }
        }
    }
}

@Composable
private fun VisitHistoryItem(visit: Visit) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(visit.doctorName ?: "Doctor", style = MaterialTheme.typography.titleMedium)
        SecondaryText(visitDate(visit.createdAt))
        Text(patientStatus(visit), style = MaterialTheme.typography.bodyMedium,
            color = if (visit.status == "FAILED") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
    }
}

internal fun visitDate(instant: String): String = runCatching {
    DateTimeFormatter.ofPattern("d MMM yyyy").withZone(ZoneId.systemDefault()).format(Instant.parse(instant))
}.getOrElse { instant.take(10) }

private fun patientStatus(v: Visit) = when {
    v.status == "READY" -> "View visit summary"
    v.status == "FAILED" && v.canRetry -> "Summary interrupted. Tap to retry."
    v.status == "FAILED" -> "Could not be completed"
    v.isWaitingForAnswer -> "Continue answering questions"
    v.isWaitingForReview -> "Review and submit"
    else -> "Being prepared…"
}

@Composable
fun DoneScreen(doctorName: String, onHome: () -> Unit) {
    ScreenScaffold(title = "Done") {
        Spacer(Modifier.height(24.dp))
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Your information has been sent to $doctorName.", style = MaterialTheme.typography.headlineSmall)
            SecondaryText("Please wait for your turn in the OPD. The doctor will read it before seeing you.")
        }
        Spacer(Modifier.height(24.dp))
        BigButton("Back to home", onClick = onHome)
    }
}
