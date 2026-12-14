package com.medibrief.doctor.dto;

import java.time.Instant;
import java.util.List;

import com.medibrief.agentlog.AgentLog;
import com.medibrief.caselog.CaseEntry;
import com.medibrief.caselog.CaseEntryType;
import com.medibrief.report.dto.ReportDetailDto;
import com.medibrief.user.PatientHealthHistory.Version;
import com.medibrief.visit.VisitStatus;
import com.medibrief.visit.dto.VisitSummary;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/** The JSON shapes used by the doctor website, kept together in one file. */
public final class DoctorDtos {

    private DoctorDtos() {
    }

    /** One row in the doctor's queue. */
    public record QueueItem(
            Long visitId,
            Long patientId,
            String patientName,
            Integer patientAge,
            String patientGender,
            String chiefComplaint,
            String complaintCategory,
            VisitStatus status,
            boolean hasWarnings,
            Instant createdAt,
            Instant updatedAt,
            Instant submittedAt) {
    }

    public record PatientInfo(Long id, String fullName, Integer age, String gender, String knownConditions,
                              String place, String medicalHistory, String familyHistory, String otherHealthInfo,
                              List<Version> healthHistoryVersions) {
    }

    public record CaseEntryDto(int sequenceNo, CaseEntryType type, String content, Instant createdAt) {
        public static CaseEntryDto from(CaseEntry e) {
            return new CaseEntryDto(e.getSequenceNo(), e.getType(), e.getContent(), e.getCreatedAt());
        }
    }

    /** Everything the visit-detail page needs. */
    public record VisitDetail(
            Long visitId,
            VisitStatus status,
            String complaintCategory,
            String chiefComplaint,
            int questionsAsked,
            int maxQuestions,
            String failureReason,
            boolean canRetry,
            Instant createdAt,
            Instant updatedAt,
            Instant submittedAt,
            PatientInfo patient,
            String finalSummary,
            String summaryTemplateId,
            List<String> warnings,
            String transcript,
            Long intakeSourceVisitId,
            VisitSummary summary,
            Consultation consultation,
            List<CaseEntryDto> caseLog,
            List<ReportDetailDto> reports) {
    }

    public record PrescribedMedication(
            @NotBlank @Size(max = 180) String name,
            @Size(max = 80) String strength,
            @NotBlank @Size(max = 120) String dose,
            @Size(max = 80) String route,
            @Size(max = 100) String frequency,
            @Size(max = 80) String duration,
            @Size(max = 300) String instructions,
            MealTiming mealTiming) {
    }

    public enum MealTiming { BEFORE_FOOD, AFTER_FOOD }

    public record Consultation(String insights, String medicines, Instant savedAt, long revision,
                               List<PrescribedMedication> medications) {
    }

    public record ConsultationInput(@Size(max = 8000) String insights, @Size(max = 8000) String medicines,
                                    @Size(max = 30) List<@NotNull @Valid PrescribedMedication> medications,
                                    @PositiveOrZero Long revision) {
    }

    public record AgentLogDto(
            Long id,
            String agentName,
            Long reportId,
            String inputText,
            String outputText,
            String reasoning,
            String provider,
            String model,
            Integer promptTokens,
            Integer completionTokens,
            Integer totalTokens,
            Long latencyMs,
            boolean success,
            Instant createdAt) {
        public static AgentLogDto from(AgentLog l) {
            return new AgentLogDto(l.getId(), l.getAgentName(), l.getReportId(), l.getInputText(),
                    l.getOutputText(), l.getReasoning(), l.getProvider(), l.getModel(), l.getPromptTokens(),
                    l.getCompletionTokens(), l.getTotalTokens(), l.getLatencyMs(), l.isSuccess(),
                    l.getCreatedAt());
        }
    }

    /** A template preview: the final summary of an existing visit, re-formatted with a draft template. */
    public record PreviewDto(Long visitId, String patientName, String formattedSummary) {
    }

    /** One predefined template in the doctor's gallery. selected = the one the doctor uses now. */
    public record TemplateOption(String id, String title, String description, List<String> sections,
                                 String content, boolean selected) {
    }

    /** The doctor's current template. */
    public record TemplateDto(String templateId, String title, String template) {
    }

    /** Choose (or preview) one of the predefined templates by id. */
    public record TemplateChoice(@NotBlank @Size(max = 50) String templateId) {
    }
}
