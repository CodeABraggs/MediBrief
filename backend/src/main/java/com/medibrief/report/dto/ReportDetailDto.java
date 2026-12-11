package com.medibrief.report.dto;

import java.time.Instant;
import java.time.LocalDate;

import com.medibrief.report.Confidence;
import com.medibrief.report.ExtractionStatus;
import com.medibrief.report.Report;
import com.medibrief.report.ReportType;

/** One report with what the AI extracted from it. */
public record ReportDetailDto(
        Long id,
        String originalFilename,
        String contentType,
        Instant uploadedAt,
        ReportType reportType,
        Report.IntakeCategory intakeCategory,
        LocalDate reportDate,
        ExtractionStatus extractionStatus,
        Confidence extractionConfidence,
        String extractedText,
        String extractionError) {

    public static ReportDetailDto from(Report r) {
        return new ReportDetailDto(r.getId(), r.getOriginalFilename(), r.getContentType(), r.getUploadedAt(),
                r.getReportType(), r.getIntakeCategory(), r.getReportDate(), r.getExtractionStatus(), r.getExtractionConfidence(),
                r.getExtractedText(), r.getExtractionError());
    }
}
