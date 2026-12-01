package com.medibrief.patient.ui.home

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.medibrief.patient.data.HealthProfile
import com.medibrief.patient.data.Repository
import com.medibrief.patient.ui.components.BigButton
import com.medibrief.patient.ui.components.ErrorMessage
import com.medibrief.patient.ui.components.ScreenScaffold
import com.medibrief.patient.ui.components.SecondaryText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun HealthProfileScreen(repository: Repository, onBack: () -> Unit) {
    var profile by remember { mutableStateOf<HealthProfile?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var loadAttempt by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(loadAttempt) {
        error = null
        try {
            profile = repository.healthProfile()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Could not load your health profile."
        }
    }

    ScreenScaffold(title = "My health profile", onBack = onBack) {
        SecondaryText("These optional details will be shared with your doctor on future visits. Update them whenever they change.")
        error?.let { ErrorMessage(it) }
        val current = profile
        if (current == null) {
            if (error == null) SecondaryText("Loading your health profile…")
            else BigButton("Try again", onClick = { loadAttempt++ })
        } else {
            ProfileField("City or place", current.place, 160, saving) { profile = current.copy(place = it); saved = false }
            ProfileField("Long-term conditions", current.knownConditions, 2000, saving) { profile = current.copy(knownConditions = it); saved = false }
            ProfileField("Medical history", current.medicalHistory, 2000, saving) { profile = current.copy(medicalHistory = it); saved = false }
            ProfileField("Family health history", current.familyHistory, 2000, saving) { profile = current.copy(familyHistory = it); saved = false }
            ProfileField("Other health information", current.otherHealthInfo, 2000, saving) { profile = current.copy(otherHealthInfo = it); saved = false }
            BigButton(if (saving) "Saving…" else "Save health profile", enabled = !saving, onClick = {
                scope.launch {
                    saving = true
                    error = null
                    saved = false
                    try {
                        profile = repository.saveHealthProfile(current)
                        saved = true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error = e.message ?: "Could not save your health profile."
                    } finally {
                        saving = false
                    }
                }
            })
            if (saved) SecondaryText("Health profile saved.")
        }
    }
}

@Composable
private fun ProfileField(label: String, value: String?, maxLength: Int, saving: Boolean, onChange: (String) -> Unit) {
    OutlinedTextField(value.orEmpty(), { onChange(it.take(maxLength)) }, label = { Text(label) },
        enabled = !saving, modifier = Modifier.fillMaxWidth())
}
