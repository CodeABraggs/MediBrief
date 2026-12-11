package com.medibrief.report.dto;

import java.time.Instant;
import java.time.LocalDate;

import com.medibrief.report.Confidence;
import com.medibrief.report.ExtractionStatus;
import com.medibrief.report.Report;
import com.medibrief.report.ReportType;

/** A report in a list (no extracted text, to keep lists small). */
public record ReportDto(
        Long id,
        String originalFilename,
        String contentType,
        Instant uploadedAt,
        ReportType reportType,
        Report.IntakeCategory intakeCategory,
        LocalDate reportDate,
        ExtractionStatus extractionStatus,
        Confidence extractionConfidence) {

    public static ReportDto from(Report r) {
        return new ReportDto(r.getId(), r.getOriginalFilename(), r.getContentType(), r.getUploadedAt(),
                r.getReportType(), r.getIntakeCategory(), r.getReportDate(), r.getExtractionStatus(), r.getExtractionConfidence());
    }
}
