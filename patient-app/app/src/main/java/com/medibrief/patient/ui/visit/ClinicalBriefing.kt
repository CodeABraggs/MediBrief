package com.medibrief.patient.ui.visit

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.medibrief.patient.data.BriefEvidence
import com.medibrief.patient.data.BriefFact
import com.medibrief.patient.data.BriefReport
import com.medibrief.patient.data.ClinicalBrief
import com.medibrief.patient.ui.components.SecondaryText
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

@Composable
internal fun ClinicalBriefing(brief: ClinicalBrief, onOpenReport: (Long) -> Unit, openingReport: Boolean) {
    var showEvidence by rememberSaveable { mutableStateOf(false) }
    val problem = brief.mainProblem
    val medication = brief.currentMedication
    val medicationFacts = medication.notes + medication.items.flatMap { it.details }
    val allFacts = problem.details + brief.symptoms + medicationFacts + brief.healthHistory
    val hasEvidence = !problem.evidence.isNullOrEmpty() || allFacts.any { it.source != null || !it.evidence.isNullOrEmpty() } ||
        medication.items.any { it.source != null || !it.evidence.isNullOrEmpty() }
    val problemCount = problem.details.count { it.verify }
    val symptomsCount = brief.symptoms.count { it.verify }
    val medicationCount = medicationFacts.count { it.verify }
    val reportsCount = brief.labReports.sumOf { report ->
        (if (report.warning.isNullOrBlank()) 0 else 1) + report.results.count { !it.flag.isNullOrBlank() }
    }
    val historyCount = brief.healthHistory.count { it.verify }
    val reviewCount = problemCount + symptomsCount + medicationCount + reportsCount + historyCount

    if (hasEvidence) {
        TextButton(onClick = { showEvidence = !showEvidence }) {
            Text(if (showEvidence) "Hide evidence" else "Show evidence")
        }
    }

    BriefSection("Main problem", problemCount) {
        if (problem.title.isNullOrBlank()) SecondaryText("No chief complaint documented.")
        else Text(problem.title, style = MaterialTheme.typography.titleLarge)
        if (showEvidence) BriefSources(problem.evidence)
        if (problem.details.isNotEmpty()) BriefFacts(problem.details, showEvidence)
    }
    if (reviewCount > 0) {
        val label = if (reviewCount == 1) "1 item to review" else "$reviewCount items to review"
        Card(
            Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        ) {
            Text(label, Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onErrorContainer)
        }
    }
    BriefSection("Symptoms", symptomsCount) {
        if (brief.symptoms.isEmpty()) SecondaryText("No symptoms documented.")
        else BriefFacts(brief.symptoms, showEvidence)
    }
    BriefSection("Current medication", medicationCount) {
        if (medication.items.isEmpty() && medication.notes.isEmpty()) SecondaryText("No current medication documented.")
        medication.items.forEachIndexed { index, medicine ->
            if (index > 0) HorizontalDivider()
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(medicine.name, style = MaterialTheme.typography.titleMedium)
                medicine.frequency?.takeIf { it.isNotBlank() }?.let { BriefValue("Frequency", it) }
                medicine.duration?.takeIf { it.isNotBlank() }?.let { BriefValue("Duration", it) }
                if (medicine.details.isNotEmpty()) BriefFacts(medicine.details, showEvidence)
                if (showEvidence) BriefSources(medicine.evidence, medicine.source)
            }
        }
        if (medication.notes.isNotEmpty()) BriefFacts(medication.notes, showEvidence)
    }
    BriefSection("Lab reports", reportsCount) {
        if (brief.labReports.isEmpty()) SecondaryText("No laboratory or imaging reports available.")
        brief.labReports.forEachIndexed { index, report ->
            if (index > 0) HorizontalDivider()
            BriefReportCard(report, openingReport, onOpenReport)
        }
    }
    BriefSection("Health history", historyCount) {
        if (brief.healthHistory.isEmpty()) SecondaryText("No health history documented.")
        else BriefFacts(brief.healthHistory, showEvidence)
    }
}

@Composable
internal fun BriefSection(title: String, reviewCount: Int = 0, content: @Composable ColumnScope.() -> Unit) {
    var expanded by rememberSaveable(title) { mutableStateOf(true) }
    val colors = MaterialTheme.colorScheme
    Card(
        Modifier.fillMaxWidth(),
        border = BorderStroke(1.dp, colors.outlineVariant),
        colors = CardDefaults.cardColors(containerColor = colors.surface),
    ) {
        Row(
            Modifier.fillMaxWidth()
                .clickable(role = Role.Button, onClick = { expanded = !expanded })
                .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium,
                color = colors.primary)
            if (reviewCount > 0) Text("$reviewCount to review", style = MaterialTheme.typography.bodySmall, color = colors.error)
            Text(if (expanded) "▴" else "▾", Modifier.clearAndSetSemantics {}, color = colors.primary)
        }
        if (expanded) {
            HorizontalDivider()
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
        }
    }
}

@Composable
private fun BriefFacts(rows: List<BriefFact>, showEvidence: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { fact ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                BriefValue(fact.label, fact.value)
                if (fact.verify) ReviewText("Needs verification")
                if (showEvidence) BriefSources(fact.evidence, fact.source)
            }
        }
    }
}

@Composable
private fun BriefValue(label: String, value: String) {
    Text(label, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun BriefSources(evidence: List<BriefEvidence>?, legacySource: String? = null) {
    if (evidence.isNullOrEmpty()) {
        legacySource?.let { SecondaryText(it) }
        return
    }
    evidence.forEach { item ->
        val label = when {
            item.ref == "description" -> "Patient description"
            item.ref == "profile" -> "Shared health history"
            item.ref.startsWith("answer:") -> "Answer ${item.ref.substringAfter(':')}"
            item.ref.startsWith("report:") -> "Report #${item.ref.substringAfter(':')}"
            else -> "Source"
        }
        SecondaryText(listOfNotNull(label, item.quote?.takeIf { it.isNotBlank() }).joinToString(" · "))
    }
}

@Composable
private fun BriefReportCard(report: BriefReport, openingReport: Boolean, onOpenReport: (Long) -> Unit) {
    val title = report.labName ?: report.reportType?.takeUnless { it == "OTHER" }?.let(::displayLabel) ?: report.name
    val metadata = listOfNotNull(report.name.takeUnless { it == title }, report.date?.let(::displayDate))
    Text(title, style = MaterialTheme.typography.titleMedium)
    if (metadata.isNotEmpty()) SecondaryText(metadata.joinToString(" · "))
    report.extractionConfidence?.let { SecondaryText("${displayLabel(it)} extraction confidence") }
    TextButton(onClick = { onOpenReport(report.reportId) }, enabled = !openingReport) { Text("View original") }
    report.warning?.takeIf { it.isNotBlank() }?.let { ReviewText(it) }

    if (report.results.isNotEmpty()) {
        var expanded by rememberSaveable(report.reportId) { mutableStateOf(false) }
        val flagged = report.results.filter { !it.flag.isNullOrBlank() }
        val routine = report.results.filter { it.flag.isNullOrBlank() }
        val preview = flagged + routine.take((4 - flagged.size).coerceAtLeast(0))
        val hasMore = preview.size < report.results.size
        val rows = if (expanded || !hasMore) report.results else preview
        rows.forEach { result ->
            HorizontalDivider()
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                BriefValue(result.test, result.current)
                result.range?.takeIf { it.isNotBlank() }?.let { SecondaryText("Reference range · $it") }
                result.flag?.takeIf { it.isNotBlank() }?.let { ReviewText(displayLabel(it)) }
            }
        }
        if (hasMore) TextButton(onClick = { expanded = !expanded }) {
            Text(if (expanded) "Show fewer results" else "Show all ${report.results.size} results")
        }
    }
    report.finding?.takeIf { it.isNotBlank() }?.let { BriefValue("Findings", it) }
}

@Composable
private fun ReviewText(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
}

private fun displayLabel(value: String) = value.lowercase(Locale.ROOT).split('_').joinToString(" ") {
    it.replaceFirstChar(Char::uppercaseChar)
}

private fun displayDate(date: String) = runCatching {
    LocalDate.parse(date).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
}.getOrDefault(date)
