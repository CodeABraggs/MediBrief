package com.medibrief.patient.ui.visit

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.medibrief.patient.data.AppException
import com.medibrief.patient.data.Repository
import com.medibrief.patient.data.VisitSummary
import com.medibrief.patient.ui.components.ErrorMessage
import com.medibrief.patient.ui.components.InfoCard
import com.medibrief.patient.ui.components.ScreenScaffold
import com.medibrief.patient.ui.components.SecondaryText
import com.medibrief.patient.ui.components.Waiting

@Composable
fun VisitSummaryScreen(repository: Repository, visitId: Long, onBack: () -> Unit) {
    var summary by remember(visitId) { mutableStateOf<VisitSummary?>(null) }
    var error by remember(visitId) { mutableStateOf<String?>(null) }
    var attempts by remember(visitId) { mutableStateOf(0) }
    LaunchedEffect(visitId, attempts) {
        error = null
        try {
            summary = repository.visitSummary(visitId)
        } catch (e: AppException) {
            error = e.message ?: "Could not load the summary."
        }
    }

    ScreenScaffold(title = "Visit summary", onBack = onBack) {
        val result = summary
        val problem = error
        when {
            problem != null -> {
                ErrorMessage(problem)
                TextButton(onClick = { attempts++ }) { Text("Try again") }
            }
            result == null -> Waiting("Loading your summary…")
            else -> {
                InfoCard("AI-generated summary shared with your doctor.")
                if (result.warnings.isNotEmpty()) {
                    SummaryCard("Details to verify", result.warnings.joinToString("\n") { "- $it" }, warning = true)
                }
                if (result.sections.isEmpty()) SecondaryText("No summary sections are available.")
                result.sections.forEach { section -> SummaryCard(section.title, section.body) }
            }
        }
    }
}

private val boldText = Regex("""\*\*(.+?)\*\*""")
private val listItem = Regex("""^[-*•]\s+""")
private val heading = Regex("""^#{1,6}\s+""")

@Composable
private fun SummaryCard(title: String, body: String, warning: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Card(
        Modifier.fillMaxWidth(),
        border = BorderStroke(1.dp, colors.outlineVariant),
        colors = CardDefaults.cardColors(containerColor = if (warning) colors.errorContainer else colors.surface),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium,
                color = if (warning) colors.onErrorContainer else colors.primary,
                modifier = Modifier.semantics { heading() })
            body.lineSequence().map(String::trim).filter(String::isNotBlank).forEach { line ->
                val text = line.replaceFirst(listItem, "• ").replaceFirst(heading, "")
                Text(buildAnnotatedString {
                    var start = 0
                    boldText.findAll(text).forEach { match ->
                        append(text.substring(start, match.range.first))
                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(match.groupValues[1]) }
                        start = match.range.last + 1
                    }
                    append(text.substring(start))
                }, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
