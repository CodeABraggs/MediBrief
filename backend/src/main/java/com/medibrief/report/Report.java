package com.medibrief.report;

import java.time.Instant;
import java.time.LocalDate;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * A report or prescription uploaded by a patient. It belongs to the patient's
 * report history and can be attached to any number of visits.
 */
@Entity
@Table(name = "reports")
public class Report {
    public enum IntakeCategory { REPORT, PRESCRIPTION_OR_MEDICINE }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "patient_id", nullable = false, updatable = false)
    private Long patientId;

    @Column(name = "original_filename", nullable = false)
    private String originalFilename;

    @Column(name = "content_type", nullable = false)
    private String contentType;

    @Column(name = "storage_path", nullable = false)
    private String storagePath;

    @Column(name = "uploaded_at", nullable = false, updatable = false)
    private Instant uploadedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "report_type")
    private ReportType reportType;

    @Enumerated(EnumType.STRING)
    @Column(name = "intake_category", length = 30, updatable = false)
    private IntakeCategory intakeCategory;

    @Column(name = "report_date")
    private LocalDate reportDate;

    @Column(name = "extracted_text")
    private String extractedText;

    @Column(name = "extracted_json")
    private String extractedJson;

    @Enumerated(EnumType.STRING)
    @Column(name = "extraction_status", nullable = false)
    private ExtractionStatus extractionStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "extraction_confidence")
    private Confidence extractionConfidence;

    @Column(name = "extraction_error")
    private String extractionError;

    protected Report() {
    }

    public Report(Long patientId, String originalFilename, String contentType, String storagePath) {
        this(patientId, originalFilename, contentType, storagePath, null);
    }

    public Report(Long patientId, String originalFilename, String contentType, String storagePath, IntakeCategory intakeCategory) {
        this.patientId = patientId;
        this.originalFilename = originalFilename;
        this.contentType = contentType;
        this.storagePath = storagePath;
        this.uploadedAt = Instant.now();
        this.extractionStatus = ExtractionStatus.PENDING;
        this.intakeCategory = intakeCategory;
    }

    /**
     * Stores the extraction result. Extracted text is immutable once set, so
     * calling this a second time is a programming error.
     */
    public void completeExtraction(ReportType reportType, LocalDate reportDate, String extractedText,
                                   String extractedJson, Confidence confidence) {
        if (this.extractedText != null) {
            throw new IllegalStateException("Extracted text for report " + id + " is already set");
        }
        this.reportType = reportType;
        this.reportDate = reportDate;
        this.extractedText = extractedText;
        this.extractedJson = extractedJson;
        this.extractionConfidence = confidence;
        this.extractionStatus = ExtractionStatus.DONE;
        this.extractionError = null;
    }

    public void failExtraction(String error) {
        this.extractionStatus = ExtractionStatus.FAILED;
        this.extractionError = error;
    }

    public Long getId() {
        return id;
    }

    public Long getPatientId() {
        return patientId;
    }

    public String getOriginalFilename() {
        return originalFilename;
    }

    public String getContentType() {
        return contentType;
    }

    public String getStoragePath() {
        return storagePath;
    }

    public Instant getUploadedAt() {
        return uploadedAt;
    }

    public ReportType getReportType() {
        return reportType;
    }

    public IntakeCategory getIntakeCategory() {
        if (intakeCategory != null) return intakeCategory;
        return reportType == ReportType.PRESCRIPTION || reportType == ReportType.MEDICINE
                ? IntakeCategory.PRESCRIPTION_OR_MEDICINE : IntakeCategory.REPORT;
    }

    public LocalDate getReportDate() {
        return reportDate;
    }

    public String getExtractedText() {
        return extractedText;
    }

    public String getExtractedJson() {
        return extractedJson;
    }

    public ExtractionStatus getExtractionStatus() {
        return extractionStatus;
    }

    public Confidence getExtractionConfidence() {
        return extractionConfidence;
    }

    public String getExtractionError() {
        return extractionError;
    }
}
