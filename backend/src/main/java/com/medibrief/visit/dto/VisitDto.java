package com.medibrief.visit.dto;

import java.time.Instant;

import com.medibrief.visit.VisitStatus;

/**
 * What the patient app sees about a visit. pendingQuestion is set while the
 * visit is waiting for an answer. canRetry is true for a failed visit that can continue.
 * submitted is true once the patient pressed Submit on the review page.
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
        String clientDraftId,
        Instant createdAt,
        Instant updatedAt) {
    public record PreviousIntake(Long visitId, Instant createdAt, String description, boolean hasRecording,
                                 int recordingCount) {
    }
}
