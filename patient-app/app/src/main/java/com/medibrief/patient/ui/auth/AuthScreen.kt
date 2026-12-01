package com.medibrief.patient.ui.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.medibrief.patient.data.AppException
import com.medibrief.patient.data.RegisterPatientRequest
import com.medibrief.patient.data.Repository
import com.medibrief.patient.ui.components.BigButton
import com.medibrief.patient.ui.components.ErrorMessage
import com.medibrief.patient.ui.components.ScreenScaffold
import com.medibrief.patient.ui.components.SecondaryText
import kotlinx.coroutines.launch

class AuthViewModel(private val repository: Repository) : ViewModel() {
    var registering by mutableStateOf(false)
    var phone by mutableStateOf("")
    var password by mutableStateOf("")
    var fullName by mutableStateOf("")
    var age by mutableStateOf("")
    var gender by mutableStateOf("")
    var conditions by mutableStateOf("")
    var serverUrl by mutableStateOf(repository.session.serverUrl)
    var showServer by mutableStateOf(false)
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    fun submit() {
        error = validate() ?: run {
            repository.session.serverUrl = serverUrl
            busy = true
            viewModelScope.launch {
                try {
                    // On success the session is saved and the app moves to the home screen by itself.
                    if (registering) {
                        repository.register(RegisterPatientRequest(phone.trim(), password, fullName.trim(),
                            age.trim().toInt(), gender, conditions.trim().ifBlank { null }))
                    } else {
                        repository.login(phone, password)
                    }
                } catch (e: AppException) {
                    error = e.message
                } finally {
                    busy = false
                }
            }
            null
        }
    }

    private fun validate(): String? = when {
        !phone.trim().matches(Regex("^\\+?[0-9]{10,15}$")) -> "Please enter a valid phone number (10 digits or more)."
        password.length < 6 -> "The password must have at least 6 characters."
        registering && fullName.isBlank() -> "Please enter the patient's name."
        registering && age.trim().toIntOrNull()?.let { it in 0..120 } != true -> "Please enter a valid age."
        registering && gender.isBlank() -> "Please choose a gender."
        serverUrl.isBlank() -> "Please enter the server address."
        else -> null
    }
}

@Composable
fun AuthScreen(repository: Repository) {
    val vm: AuthViewModel = viewModel { AuthViewModel(repository) }

    ScreenScaffold(title = "MediBrief") {
        Text("Before your doctor visit", style = MaterialTheme.typography.headlineSmall)
        SecondaryText("Tell us your problem and share your reports. Your doctor will read it before seeing you.")

        PrimaryTabRow(selectedTabIndex = if (vm.registering) 1 else 0) {
            Tab(selected = !vm.registering, onClick = { vm.registering = false }, text = { Text("Log in") })
            Tab(selected = vm.registering, onClick = { vm.registering = true }, text = { Text("New patient") })
        }

        OutlinedTextField(vm.phone, { vm.phone = it }, label = { Text("Phone number") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(vm.password, { vm.password = it }, label = { Text("Password") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())

        if (vm.registering) {
            OutlinedTextField(vm.fullName, { vm.fullName = it }, label = { Text("Patient's full name") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(vm.age, { vm.age = it.filter(Char::isDigit).take(3) }, label = { Text("Age") },
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth())
            Text("Gender", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Male", "Female", "Other").forEach { g ->
                    FilterChip(selected = vm.gender == g, onClick = { vm.gender = g }, label = { Text(g) })
                }
            }
            OutlinedTextField(vm.conditions, { vm.conditions = it },
                label = { Text("Long-term illnesses (optional)") },
                placeholder = { Text("e.g. diabetes, blood pressure") }, modifier = Modifier.fillMaxWidth())
        }

        vm.error?.let { ErrorMessage(it) }
        BigButton(
            text = when {
                vm.busy -> "Please wait…"
                vm.registering -> "Create account"
                else -> "Log in"
            },
            onClick = vm::submit,
            enabled = !vm.busy,
        )

        TextButton(onClick = { vm.showServer = !vm.showServer }) { Text("Server settings") }
        if (vm.showServer) {
            OutlinedTextField(vm.serverUrl, { vm.serverUrl = it }, label = { Text("Server address") },
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth())
            SecondaryText("Emulator: http://10.0.2.2:8080/  ·  Phone on the same Wi-Fi: http://<computer IP>:8080/")
        }
    }
}
