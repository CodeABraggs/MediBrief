package com.medibrief.patient.ui.visit

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import com.medibrief.patient.data.AppException
import com.medibrief.patient.data.Report
import com.medibrief.patient.data.Repository
import com.medibrief.patient.data.VisitSummary
import com.medibrief.patient.ui.components.ErrorMessage
import com.medibrief.patient.ui.components.InfoCard
import com.medibrief.patient.ui.components.ScreenScaffold
import com.medibrief.patient.ui.components.SecondaryText
import com.medibrief.patient.ui.components.Waiting
import com.medibrief.patient.ui.reports.ReportPreviewDialog
import kotlinx.coroutines.launch

@Composable
fun VisitSummaryScreen(repository: Repository, visitId: Long, onBack: () -> Unit) {
    var summary by remember(visitId) { mutableStateOf<VisitSummary?>(null) }
    var error by remember(visitId) { mutableStateOf<String?>(null) }
    var attempts by remember(visitId) { mutableStateOf(0) }
    var reportPreview by remember(visitId) { mutableStateOf<Report?>(null) }
    var openingReport by remember(visitId) { mutableStateOf(false) }
    var reportError by remember(visitId) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(visitId, attempts) {
        error = null
        try {
            summary = repository.visitSummary(visitId)
        } catch (e: AppException) {
            error = e.message ?: "Could not load the summary."
        }
    }

    ScreenScaffold(title = "Clinical summary", onBack = onBack) {
        val result = summary
        val problem = error
        when {
            problem != null -> {
                ErrorMessage(problem)
                TextButton(onClick = { attempts++ }) { Text("Try again") }
            }
            result == null -> Waiting("Loading your summary…")
            else -> {
                InfoCard("AI-generated · Verify before use")
                reportError?.let { ErrorMessage(it) }
                if (result.briefing != null) {
                    ClinicalBriefing(result.briefing, openingReport = openingReport, onOpenReport = { reportId ->
                        if (!openingReport) {
                            openingReport = true
                            reportError = null
                            scope.launch {
                                try {
                                    reportPreview = repository.reports().firstOrNull { it.id == reportId }
                                        ?: throw AppException("The original report is unavailable.")
                                } catch (e: AppException) {
                                    reportError = e.message ?: "Could not open the report."
                                } finally {
                                    openingReport = false
                                }
                            }
                        }
                    })
                } else {
                    if (result.warnings.isNotEmpty()) {
                        ErrorMessage(result.warnings.joinToString("\n", prefix = "Details to verify\n") { "• $it" })
                    }
                    if (result.sections.isEmpty()) SecondaryText("No summary sections are available.")
                    result.sections.forEach { section ->
                        BriefSection(section.title) { LegacySummaryBody(section.body) }
                    }
                }
            }
        }
    }
    reportPreview?.let { ReportPreviewDialog(repository, it, onClose = { reportPreview = null }) }
}

private val boldText = Regex("""\*\*(.+?)\*\*""")
private val listItem = Regex("""^[-*•]\s+""")
private val heading = Regex("""^#{1,6}\s+""")

@Composable
private fun LegacySummaryBody(body: String) {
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
