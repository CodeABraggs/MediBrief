package com.medibrief.visit;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.hibernate.annotations.Fetch;
import org.hibernate.annotations.FetchMode;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

/**
 * One OPD visit = one case. The visit row only holds the workflow state; the
 * actual content of the case lives in the append-only case log (CaseEntry).
 */
@Entity
@Table(name = "visits")
public class Visit {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "patient_id", nullable = false, updatable = false)
    private Long patientId;

    @Column(name = "doctor_id", nullable = false, updatable = false)
    private Long doctorId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "submitted_at", updatable = false, insertable = false)
    private Instant submittedAt;

    @Column(name = "seen_at", updatable = false, insertable = false)
    private Instant seenAt;

    @Column(name = "discarded_at", updatable = false, insertable = false)
    private Instant discardedAt;

    @Column(name = "client_draft_id", length = 36, updatable = false)
    private String clientDraftId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private VisitStatus status;

    @Column(name = "complaint_category")
    private String complaintCategory;

    @Column(name = "chief_complaint")
    private String chiefComplaint;

    @Column(name = "summary_template_id", length = 50)
    private String summaryTemplateId;

    @Column(name = "questions_asked", nullable = false)
    private int questionsAsked;

    @Column(name = "max_questions", nullable = false)
    private int maxQuestions;

    /** Verifier warnings, one per line. */
    private String warnings;

    @Column(name = "failure_reason")
    private String failureReason;

    @Column(name = "intake_retry_blocked", nullable = false)
    private boolean intakeRetryBlocked;

    @Column(name = "intake_recording_path", length = 500, updatable = false)
    private String intakeRecordingPath;

    @ElementCollection(fetch = FetchType.EAGER)
    @Fetch(FetchMode.SELECT)
    @CollectionTable(name = "visit_recordings", joinColumns = @JoinColumn(name = "visit_id"))
    @OrderColumn(name = "recording_order")
    @Column(name = "storage_path", nullable = false, length = 500)
    private List<String> intakeRecordingPaths = new ArrayList<>();

    @Column(name = "intake_source_visit_id", updatable = false)
    private Long intakeSourceVisitId;

    /** IDs of the reports (from the patient's history) attached to this visit. */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "visit_reports", joinColumns = @JoinColumn(name = "visit_id"))
    @Column(name = "report_id")
    private List<Long> reportIds = new ArrayList<>();

    protected Visit() {
    }

    public Visit(Long patientId, Long doctorId, int maxQuestions, List<Long> reportIds) {
        this(patientId, doctorId, maxQuestions, reportIds, List.of(), null);
    }

    public Visit(Long patientId, Long doctorId, int maxQuestions, List<Long> reportIds,
                 List<String> intakeRecordingPaths, Long intakeSourceVisitId) {
        this.patientId = patientId;
        this.doctorId = doctorId;
        this.maxQuestions = maxQuestions;
        this.reportIds = new ArrayList<>(reportIds);
        this.intakeRecordingPaths = new ArrayList<>(intakeRecordingPaths);
        this.intakeSourceVisitId = intakeSourceVisitId;
        this.status = VisitStatus.CREATED;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    @PreUpdate
    void touch() {
        this.updatedAt = Instant.now();
    }

    public void incrementQuestionsAsked() {
        this.questionsAsked++;
    }

    public void fail(String reason) {
        this.status = VisitStatus.FAILED;
        this.failureReason = reason;
    }

    void blockIntakeRetry() {
        intakeRetryBlocked = true;
    }

    boolean isIntakeRetryBlocked() {
        return intakeRetryBlocked;
    }

    public Long getId() {
        return id;
    }

    public Long getPatientId() {
        return patientId;
    }

    public Long getDoctorId() {
        return doctorId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Instant getSubmittedAt() {
        return submittedAt;
    }

    public Instant getSeenAt() {
        return seenAt;
    }

    public Instant getDiscardedAt() {
        return discardedAt;
    }

    public String getClientDraftId() {
        return clientDraftId;
    }

    void setClientDraftId(String clientDraftId) {
        this.clientDraftId = clientDraftId;
    }

    public VisitStatus getStatus() {
        return status;
    }

    public void setStatus(VisitStatus status) {
        this.status = status;
    }

    public String getComplaintCategory() {
        return complaintCategory;
    }

    public void setComplaintCategory(String complaintCategory) {
        this.complaintCategory = complaintCategory;
    }

    public String getChiefComplaint() {
        return chiefComplaint;
    }

    public void setChiefComplaint(String chiefComplaint) {
        this.chiefComplaint = chiefComplaint;
    }

    public String getSummaryTemplateId() {
        return summaryTemplateId;
    }

    public void setSummaryTemplateId(String summaryTemplateId) {
        this.summaryTemplateId = summaryTemplateId;
    }

    public int getQuestionsAsked() {
        return questionsAsked;
    }

    public int getMaxQuestions() {
        return maxQuestions;
    }

    public void setMaxQuestions(int maxQuestions) {
        this.maxQuestions = maxQuestions;
    }

    public String getWarnings() {
        return warnings;
    }

    public void setWarnings(String warnings) {
        this.warnings = warnings;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public List<Long> getReportIds() {
        return reportIds;
    }

    public List<String> getIntakeRecordingPaths() {
        if (intakeRecordingPaths.isEmpty() && intakeRecordingPath != null) return List.of(intakeRecordingPath);
        return List.copyOf(intakeRecordingPaths);
    }

    public Long getIntakeSourceVisitId() {
        return intakeSourceVisitId;
    }
}
