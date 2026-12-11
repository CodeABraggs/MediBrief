package com.medibrief.patient.data

import kotlinx.serialization.Serializable

@Serializable
data class HealthProfile(
    val place: String? = null,
    val knownConditions: String? = null,
    val medicalHistory: String? = null,
    val familyHistory: String? = null,
    val otherHealthInfo: String? = null,
) {
    fun hasDetails() = listOf(place, knownConditions, medicalHistory, familyHistory, otherHealthInfo)
        .any { !it.isNullOrBlank() }
}

@Serializable
data class HealthHistoryVersion(val id: Long, val label: String, val createdAt: String, val profile: HealthProfile)

@Serializable
data class NewHealthHistoryVersion(val label: String, val profile: HealthProfile)
