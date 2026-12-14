package com.medibrief.patient.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** Standard screen: a top bar with an optional back button, and scrollable content. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenScaffold(
    title: String,
    onBack: (() -> Unit)? = null,
    scrollable: Boolean = true,
    actions: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Scaffold(
        modifier = Modifier.imePadding(),
        bottomBar = bottomBar,
        topBar = {
            TopAppBar(
                title = { Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() }) },
                actions = { actions() },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                navigationIcon = {
                    if (onBack != null) TextButton(onClick = onBack) { Text("‹ Back") }
                },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        val base = Modifier.padding(padding).fillMaxSize()
        // On tablets and phones in landscape the content stays a readable width, centred.
        Box(
            modifier = if (scrollable) base.verticalScroll(rememberScrollState()) else base,
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                content = content,
            )
        }
    }
}

@Composable
fun PatientBanner(title: String, detail: String? = null, actions: @Composable ColumnScope.() -> Unit = {}) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)
            .background(Brush.linearGradient(listOf(colors.primaryContainer, colors.tertiaryContainer)))
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, style = MaterialTheme.typography.headlineMedium, color = colors.onPrimaryContainer,
            modifier = Modifier.semantics { heading() })
        detail?.let { SecondaryText(it) }
        actions()
    }
}

/** A tall, full-width button that is easy to press. */
@Composable
fun BigButton(text: String, onClick: () -> Unit, enabled: Boolean = true, secondary: Boolean = false) {
    val modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp)
    val padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
    if (secondary) {
        OutlinedButton(onClick = onClick, enabled = enabled, modifier = modifier, contentPadding = padding,
            shape = MaterialTheme.shapes.medium) {
            Text(text, textAlign = TextAlign.Center)
        }
    } else {
        Button(onClick = onClick, enabled = enabled, modifier = modifier, contentPadding = padding,
            shape = MaterialTheme.shapes.medium) {
            Text(text, textAlign = TextAlign.Center)
        }
    }
}

@Composable
fun ErrorMessage(text: String) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(text, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.padding(16.dp))
    }
}

@Composable
fun InfoCard(text: String) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(text, color = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.padding(16.dp))
    }
}

/** Shown while the app waits for the server (AI steps can take a while). */
@Composable
fun Waiting(text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
    ) {
        CircularProgressIndicator(modifier = Modifier.size(36.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
fun SecondaryText(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary)
}

@Composable
fun dangerButtonColors() = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)

private val VisitSteps = listOf("Doctor", "Audio", "Reports", "Prescriptions and medicines", "Health history", "Follow-up", "Review")

/** Step starts at 1. */
@Composable
fun StepIndicator(step: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
        Text("Step $step of ${VisitSteps.size} · ${VisitSteps[step - 1]}",
            style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        LinearProgressIndicator(progress = { step.toFloat() / VisitSteps.size }, modifier = Modifier.fillMaxWidth())
    }
}
