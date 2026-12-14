package com.medibrief.patient.data

import kotlinx.serialization.Serializable

@Serializable
data class ClinicalBrief(
    val mainProblem: BriefProblem,
    val symptoms: List<BriefFact>,
    val currentMedication: BriefMedications,
    val labReports: List<BriefReport>,
    val healthHistory: List<BriefFact>,
)

@Serializable
data class BriefProblem(
    val title: String? = null,
    val details: List<BriefFact>,
    val evidence: List<BriefEvidence>? = null,
)

@Serializable
data class BriefFact(
    val label: String,
    val value: String,
    val verify: Boolean = false,
    val source: String? = null,
    val evidence: List<BriefEvidence>? = null,
)

@Serializable
data class BriefEvidence(val ref: String, val quote: String? = null)

@Serializable
data class BriefMedications(val items: List<BriefMedication>, val notes: List<BriefFact>)

@Serializable
data class BriefMedication(
    val name: String,
    val frequency: String? = null,
    val duration: String? = null,
    val details: List<BriefFact>,
    val source: String? = null,
    val evidence: List<BriefEvidence>? = null,
)

@Serializable
data class BriefReport(
    val reportId: Long,
    val name: String,
    val date: String? = null,
    val finding: String? = null,
    val warning: String? = null,
    val reportType: String? = null,
    val labName: String? = null,
    val extractionConfidence: String? = null,
    val results: List<BriefResult>,
)

@Serializable
data class BriefResult(
    val test: String,
    val current: String,
    val range: String? = null,
    val flag: String? = null,
)
