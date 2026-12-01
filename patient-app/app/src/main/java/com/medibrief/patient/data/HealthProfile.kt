package com.medibrief.patient.data

import kotlinx.serialization.Serializable

@Serializable
data class HealthProfile(
    val place: String? = null,
    val knownConditions: String? = null,
    val medicalHistory: String? = null,
    val familyHistory: String? = null,
    val otherHealthInfo: String? = null,
)
