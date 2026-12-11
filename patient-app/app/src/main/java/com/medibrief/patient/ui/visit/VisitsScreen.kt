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
            visits = repository.visits().sortedWith(compareBy<Visit> { it.submitted }.thenByDescending { it.createdAt })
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
            else -> list.forEach { visit ->
                Card(Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    VisitHistoryItem(visit) {
                        if (visit.status == "READY") onSummary(visit.id) else onContinue(visit)
                    }
                }
            }
        }
    }
}

@Composable
private fun VisitHistoryItem(visit: Visit, onOpen: () -> Unit) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(visit.doctorName ?: "Doctor", style = MaterialTheme.typography.titleMedium)
        SecondaryText(visitDate(visit.createdAt))
        val action = visitAction(visit)
        if (action != null) BigButton(action, onClick = onOpen)
        else SecondaryText(if (visit.status == "FAILED") "Could not be completed" else "Visit intake")
    }
}

internal fun visitDate(instant: String): String = runCatching {
    DateTimeFormatter.ofPattern("d MMM yyyy").withZone(ZoneId.systemDefault()).format(Instant.parse(instant))
}.getOrElse { instant.take(10) }

internal fun visitAction(visit: Visit): String? = when {
    visit.status == "READY" -> "View summary"
    visit.status == "FAILED" && visit.canRetry -> "Retry summary"
    visit.isWaitingForAnswer -> "Answer questions"
    visit.isWaitingForReview -> "Review and submit"
    visit.isProcessing -> "Check progress"
    else -> null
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
