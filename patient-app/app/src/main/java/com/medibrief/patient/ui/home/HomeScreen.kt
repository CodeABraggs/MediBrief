package com.medibrief.patient.ui.home

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.medibrief.patient.ui.components.BigButton
import com.medibrief.patient.ui.components.ScreenScaffold
import com.medibrief.patient.ui.components.SecondaryText

@Composable
fun HomeScreen(
    name: String,
    onNewVisit: () -> Unit,
    onReports: () -> Unit,
    onVisits: () -> Unit,
    onHealthProfile: () -> Unit,
    onLogout: () -> Unit,
) {
    ScreenScaffold(title = "MediBrief") {
        Text("Hello, $name", style = MaterialTheme.typography.headlineMedium)
        SecondaryText("What would you like to do?")
        Spacer(Modifier.height(8.dp))
        BigButton("🩺  Start new visit", onClick = onNewVisit)
        BigButton("📄  My reports", onClick = onReports, secondary = true)
        BigButton("🗓  My visits", onClick = onVisits, secondary = true)
        BigButton("My health profile", onClick = onHealthProfile, secondary = true)
        Spacer(Modifier.height(24.dp))
        BigButton("Log out", onClick = onLogout, secondary = true)
    }
}
