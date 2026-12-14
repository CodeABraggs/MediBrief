package com.medibrief.patient.data

import kotlinx.serialization.Serializable

// Data classes matching the JSON of the Spring Boot backend.

@Serializable
data class LoginRequest(val username: String, val password: String)

@Serializable
data class RegisterPatientRequest(
    val phone: String,
    val password: String,
    val fullName: String,
    val age: Int,
    val gender: String,
    val knownConditions: String?,
)

@Serializable
data class AuthResponse(val token: String, val userId: Long, val role: String, val fullName: String)

@Serializable
data class Doctor(
    val id: Long,
    val fullName: String,
    val specialization: String? = null,
    val hospitalName: String? = null,
)

@Serializable
enum class IntakeCategory { REPORT, PRESCRIPTION_OR_MEDICINE }

@Serializable
data class Report(
    val id: Long,
    val originalFilename: String,
    val contentType: String,
    val uploadedAt: String,
    val reportType: String? = null,
    val intakeCategory: IntakeCategory? = null,
    val reportDate: String? = null,
    val extractionStatus: String,
    val extractionConfidence: String? = null,
) {
    val isPdf get() = contentType == "application/pdf"
    val isPending get() = extractionStatus == "PENDING"
    val visitCategory get() = intakeCategory ?: when (reportType) {
        "PRESCRIPTION", "MEDICINE" -> IntakeCategory.PRESCRIPTION_OR_MEDICINE
        else -> IntakeCategory.REPORT
    }
}

@Serializable
data class Visit(
    val id: Long,
    val doctorId: Long,
    val doctorName: String? = null,
    val status: String,
    val complaintCategory: String? = null,
    val questionsAsked: Int,
    val maxQuestions: Int,
    val pendingQuestion: String? = null,
    val intakeClarification: Boolean = false,
    val failureReason: String? = null,
    val canRetry: Boolean = false,
    /** The patient already pressed Submit on the review page. */
    val submitted: Boolean = false,
    val clientDraftId: String? = null,
    val createdAt: String,
    val updatedAt: String,
) {
    /** The backend is still doing AI work for this visit. */
    val isProcessing get() = status in setOf("CREATED", "TRANSCRIBING", "SUMMARISING", "FORMATTING")
    val isWaitingForAnswer get() = status == "FOLLOW_UP" && pendingQuestion != null
    /** All questions are answered: the patient checks everything and submits. */
    val isWaitingForReview get() = status == "REVIEW"
}

@Serializable
data class PreviousIntake(val visitId: Long, val createdAt: String, val description: String, val hasRecording: Boolean,
                          val recordingCount: Int? = null) {
    val availableRecordings get() = recordingCount ?: if (hasRecording) 1 else 0
}

@Serializable
data class VisitSummary(
    val sections: List<SummarySection>,
    val warnings: List<String>,
    val briefing: ClinicalBrief? = null,
)

@Serializable
data class SummarySection(val title: String, val body: String)

/** One follow-up question with the patient's answer. number starts at 1. */
@Serializable
data class ReviewAnswer(val number: Int, val question: String, val answer: String? = null)

/** The review page: everything the patient told us, before it goes to the doctor. */
@Serializable
data class Review(
    val visitId: Long,
    val doctorName: String? = null,
    val description: String,
    val answers: List<ReviewAnswer>,
    val reports: List<Report>,
    val sharedHealthHistory: List<String> = emptyList(),
    val recordingCount: Int = 0,
    val editable: Boolean,
)

@Serializable
data class AnswerChange(val number: Int, val answer: String)

/** Only what the patient changed is sent; null / empty means "unchanged". */
@Serializable
data class SubmitRequest(val description: String? = null, val answers: List<AnswerChange> = emptyList())

@Serializable
data class AnswerRequest(val answerText: String)

@Serializable
data class ErrorBody(val message: String? = null)
