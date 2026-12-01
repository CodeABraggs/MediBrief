package com.medibrief.patient.ui.reports

import android.net.Uri
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.medibrief.patient.data.AppException
import com.medibrief.patient.data.Report
import com.medibrief.patient.data.Repository
import com.medibrief.patient.ui.components.ErrorMessage
import com.medibrief.patient.ui.components.InfoCard
import com.medibrief.patient.ui.components.ScreenScaffold
import com.medibrief.patient.ui.components.SecondaryText
import com.medibrief.patient.ui.components.Waiting
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

class ReportsViewModel(private val repository: Repository) : ViewModel() {
    private val local = repository.localReports

    var reports by mutableStateOf<List<Report>?>(null)
        private set
    /** Reports the patient marked "Add to my next visit". */
    var nextVisit by mutableStateOf(local.nextVisitIds())
        private set
    var uploading by mutableStateOf(false)
        private set
    var opening by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)

    init {
        refresh()
        // While a report is still being read by the AI, check again every few seconds.
        viewModelScope.launch {
            while (true) {
                delay(4000)
                if (reports?.any { it.isPending } == true) refresh()
            }
        }
    }

    fun refresh() = viewModelScope.launch {
        try {
            reports = repository.reports()
        } catch (e: AppException) {
            error = e.message
        }
    }

    fun isSaved(report: Report) = local.isSaved(report)

    /** A newly uploaded report is saved on the phone and marked for the next visit. */
    fun upload(uri: Uri) = viewModelScope.launch {
        uploading = true
        error = null
        try {
            val report = repository.uploadReport(uri)
            setForNextVisit(report.id, true)
            reports = repository.reports()
        } catch (e: AppException) {
            error = e.message
        } finally {
            uploading = false
        }
    }

    fun setForNextVisit(reportId: Long, add: Boolean) {
        local.setForNextVisit(reportId, add)
        nextVisit = local.nextVisitIds()
    }

    fun open(report: Report, onReady: (File) -> Unit) = viewModelScope.launch {
        opening = true
        try {
            onReady(repository.reportFile(report))
        } catch (e: AppException) {
            error = e.message
        } finally {
            opening = false
        }
    }
}

@Composable
fun ReportsScreen(repository: Repository, onBack: () -> Unit, onViewImage: (Long) -> Unit) {
    val vm: ReportsViewModel = viewModel { ReportsViewModel(repository) }
    val context = LocalContext.current
    LaunchedEffect(Unit) { vm.refresh() }

    ScreenScaffold(title = "My reports", onBack = onBack) {
        SecondaryText("Add lab reports, prescriptions and photos of your medicines. They are kept on this phone, " +
            "and you can add them to your next visit.")
        ReportUploadButtons(enabled = !vm.uploading, onPicked = vm::upload)
        if (vm.uploading) Waiting("Uploading…")
        if (vm.opening) Waiting("Opening…")
        vm.error?.let { ErrorMessage(it) }

        val reports = vm.reports
        when {
            reports == null -> Waiting("Loading your reports…")
            reports.isEmpty() -> SecondaryText("No reports yet.")
            else -> {
                val marked = reports.count { it.id in vm.nextVisit }
                if (marked > 0) {
                    InfoCard("$marked report${if (marked == 1) "" else "s"} will be added to your next visit automatically.")
                }
                Text("Your reports (${reports.size})", style = MaterialTheme.typography.titleMedium)
                reports.forEach { report ->
                    val forNext = report.id in vm.nextVisit
                    ReportRow(
                        report = report,
                        savedOnPhone = vm.isSaved(report),
                        below = {
                            FilterChip(
                                selected = forNext,
                                onClick = { vm.setForNextVisit(report.id, !forNext) },
                                label = { Text(if (forNext) "✓ Added to my next visit" else "＋ Add to my next visit") },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        },
                    ) {
                        vm.open(report) { file ->
                            if (!report.isPdf) onViewImage(report.id)
                            else if (!openPdf(context, file)) vm.error = "No app on this phone can open PDF files."
                        }
                    }
                }
            }
        }
    }
}
