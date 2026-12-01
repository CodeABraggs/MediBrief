package com.medibrief.visit.dto;

import java.time.Instant;

import com.medibrief.visit.VisitStatus;

/**
 * What the patient app sees about a visit. pendingQuestion is set while the
 * visit is waiting for an answer. canRetry is true for a failed visit that can continue.
 * submitted is true once the patient pressed Submit on the review page.
 * The patient does not see the doctor's summary.
 */
public record VisitDto(
        Long id,
        Long doctorId,
        String doctorName,
        VisitStatus status,
        String complaintCategory,
        int questionsAsked,
        int maxQuestions,
        String pendingQuestion,
        boolean intakeClarification,
        String failureReason,
        boolean canRetry,
        boolean submitted,
        Instant createdAt,
        Instant updatedAt) {
}
