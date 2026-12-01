package com.medibrief.patient

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.medibrief.patient.ui.AppNavigation
import com.medibrief.patient.ui.theme.MediBriefTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val repository = (application as MediBriefApp).repository
        setContent {
            MediBriefTheme {
                AppNavigation(repository)
            }
        }
    }
}
