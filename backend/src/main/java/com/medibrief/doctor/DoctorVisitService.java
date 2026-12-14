package com.medibrief.doctor;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medibrief.agentlog.AgentLog;
import com.medibrief.agentlog.AgentLogService;
import com.medibrief.caselog.CaseEntry;
import com.medibrief.caselog.CaseEntryType;
import com.medibrief.caselog.CaseLogService;
import com.medibrief.common.ApiException;
import com.medibrief.doctor.TemplateCatalog.SummaryTemplate;
import com.medibrief.doctor.dto.DoctorDtos.AgentLogDto;
import com.medibrief.doctor.dto.DoctorDtos.CaseEntryDto;
import com.medibrief.doctor.dto.DoctorDtos.Consultation;
import com.medibrief.doctor.dto.DoctorDtos.ConsultationInput;
import com.medibrief.doctor.dto.DoctorDtos.PatientInfo;
import com.medibrief.doctor.dto.DoctorDtos.PrescribedMedication;
import com.medibrief.doctor.dto.DoctorDtos.PreviewDto;
import com.medibrief.doctor.dto.DoctorDtos.QueueItem;
import com.medibrief.doctor.dto.DoctorDtos.TemplateDto;
import com.medibrief.doctor.dto.DoctorDtos.TemplateOption;
import com.medibrief.doctor.dto.DoctorDtos.VisitDetail;
import com.medibrief.report.Report;
import com.medibrief.report.ReportFile;
import com.medibrief.report.ReportRepository;
import com.medibrief.report.ReportService;
import com.medibrief.report.dto.ReportDetailDto;
import com.medibrief.user.DoctorProfile;
import com.medibrief.user.DoctorProfileRepository;
import com.medibrief.user.PatientProfile;
import com.medibrief.user.PatientProfileRepository;
import com.medibrief.user.User;
import com.medibrief.user.UserRepository;
import com.medibrief.visit.Visit;
import com.medibrief.visit.VisitOrchestrator;
import com.medibrief.visit.VisitRepository;
import com.medibrief.visit.VisitStatus;
import com.medibrief.visit.dto.VisitSummary;
import com.medibrief.visit.dto.ClinicalBrief;

/** Doctor-facing operations for visits assigned to that doctor. */
@Service
public class DoctorVisitService {

    private final VisitRepository visitRepository;
    private final UserRepository userRepository;
    private final PatientProfileRepository patientProfileRepository;
    private final DoctorProfileRepository doctorProfileRepository;
    private final ReportRepository reportRepository;
    private final ReportService reportService;
    private final CaseLogService caseLog;
    private final AgentLogService agentLogService;
    private final VisitOrchestrator orchestrator;
    private final TemplateCatalog templateCatalog;
    private final ConsultationNoteRepository consultationNotes;
    private final ObjectMapper mapper;

    public DoctorVisitService(VisitRepository visitRepository, UserRepository userRepository,
                              PatientProfileRepository patientProfileRepository,
                              DoctorProfileRepository doctorProfileRepository,
                              ReportRepository reportRepository, ReportService reportService,
                              CaseLogService caseLog, AgentLogService agentLogService,
                              VisitOrchestrator orchestrator, TemplateCatalog templateCatalog,
                              ConsultationNoteRepository consultationNotes, ObjectMapper mapper) {
        this.visitRepository = visitRepository;
        this.userRepository = userRepository;
        this.patientProfileRepository = patientProfileRepository;
        this.doctorProfileRepository = doctorProfileRepository;
        this.reportRepository = reportRepository;
        this.reportService = reportService;
        this.caseLog = caseLog;
        this.agentLogService = agentLogService;
        this.orchestrator = orchestrator;
        this.templateCatalog = templateCatalog;
        this.consultationNotes = consultationNotes;
        this.mapper = mapper;
    }

    /** The submitted queue, optionally filtered by status and day of submission. */
    @Transactional(readOnly = true)
    public List<QueueItem> queue(Long doctorId, VisitStatus status, LocalDate date) {
        List<Visit> visits = visitRepository.findSubmittedForDoctor(doctorId, status);
        if (date != null) {
            ZoneId zone = ZoneId.systemDefault();
            visits = visits.stream().filter(v -> v.getSubmittedAt().atZone(zone).toLocalDate().equals(date)).toList();
        }

        List<Long> patientIds = visits.stream().map(Visit::getPatientId).distinct().toList();
        Map<Long, User> users = userRepository.findAllById(patientIds).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
        Map<Long, PatientProfile> profiles = patientProfileRepository.findAllById(patientIds).stream()
                .collect(Collectors.toMap(PatientProfile::getUserId, Function.identity()));

        return visits.stream().map(v -> {
            User u = users.get(v.getPatientId());
            PatientProfile p = profiles.get(v.getPatientId());
            return new QueueItem(v.getId(), v.getPatientId(), u == null ? null : u.getFullName(),
                    p == null ? null : p.getAge(), p == null ? null : p.getGender(),
                    v.getChiefComplaint(), v.getComplaintCategory(), v.getStatus(),
                    v.getWarnings() != null && !v.getWarnings().isBlank(),
                    v.getCreatedAt(), v.getUpdatedAt(), v.getSubmittedAt());
        }).toList();
    }

    @Transactional(readOnly = true)
    public VisitDetail detail(Long doctorId, Long visitId) {
        Visit v = loadForDoctor(doctorId, visitId);
        List<CaseEntry> entries = caseLog.getEntries(visitId);

        String finalSummary = latest(entries, CaseEntryType.FINAL_SUMMARY);
        String transcript = latest(entries, CaseEntryType.TRANSCRIPT);
        List<String> warnings = v.getWarnings() == null || v.getWarnings().isBlank()
                ? List.of()
                : Arrays.asList(v.getWarnings().split("\n"));
        List<ReportDetailDto> reports = reportRepository.findAllById(v.getReportIds()).stream()
                .sorted(Comparator.comparing(Report::getUploadedAt))
                .map(ReportDetailDto::from)
                .toList();

        Consultation consultation = consultationNotes.findFirstByVisitIdOrderByIdDesc(visitId)
                .map(this::toConsultation).orElse(null);
        return new VisitDetail(v.getId(), v.getStatus(), v.getComplaintCategory(), v.getChiefComplaint(),
                v.getQuestionsAsked(), v.getMaxQuestions(), v.getFailureReason(), orchestrator.canResume(v),
                v.getCreatedAt(), v.getUpdatedAt(), v.getSubmittedAt(),
                patientInfo(v, entries), ClinicalBrief.markdownOf(finalSummary), v.getSummaryTemplateId(), warnings, transcript,
                v.getIntakeSourceVisitId(), v.getStatus() == VisitStatus.READY ? VisitSummary.from(finalSummary, v.getWarnings()) : null,
                consultation,
                entries.stream().map(CaseEntryDto::from).toList(), reports);
    }

    @Transactional
    public Consultation saveConsultation(Long doctorId, Long visitId, ConsultationInput input) {
        visitRepository.findByIdAndDoctorIdAndSubmittedAtIsNotNull(visitId, doctorId)
                .orElseThrow(() -> ApiException.notFound("Visit not found"));
        ConsultationNote previous = consultationNotes.findFirstByVisitIdOrderByIdDesc(visitId).orElse(null);
        long revision = previous == null ? 0 : previous.getId();
        if (input.revision() != null && input.revision() != revision) {
            throw ApiException.conflict("These notes changed in another session. Reopen the visit to see the saved version.");
        }
        String medications = previous == null ? null : previous.getMedicationEntries();
        if (input.medications() != null) {
            try {
                medications = mapper.writeValueAsString(input.medications());
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("Could not save prescribed medications", e);
            }
        }
        ConsultationNote note = consultationNotes.save(new ConsultationNote(
                visitId, input.insights(), input.medicines(), medications));
        return toConsultation(note);
    }

    private Consultation toConsultation(ConsultationNote note) {
        try {
            List<PrescribedMedication> medications = note.getMedicationEntries() == null ? List.of()
                    : mapper.readValue(note.getMedicationEntries(), new TypeReference<>() {});
            return new Consultation(note.getInsights(), note.getMedicines(), note.getSavedAt(), note.getId(), medications);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not read saved prescribed medications", e);
        }
    }

    public void retry(Long doctorId, Long visitId) {
        loadForDoctor(doctorId, visitId);
        orchestrator.resume(visitId);
    }

    /** The AI trace: every LLM call for this visit, plus the extraction of its reports. */
    @Transactional(readOnly = true)
    public List<AgentLogDto> agentLogs(Long doctorId, Long visitId) {
        Visit v = loadForDoctor(doctorId, visitId);
        List<AgentLog> logs = new ArrayList<>(agentLogService.forVisit(visitId));
        for (Long reportId : v.getReportIds()) {
            logs.addAll(agentLogService.forReport(reportId));
        }
        return logs.stream()
                .sorted(Comparator.comparing(AgentLog::getCreatedAt))
                .map(AgentLogDto::from)
                .toList();
    }

    /** A doctor may open a report file only if it is attached to one of their visits. */
    @Transactional(readOnly = true)
    public ReportFile reportFile(Long doctorId, Long reportId) {
        if (!visitRepository.isReportVisibleToDoctor(doctorId, reportId)) {
            throw ApiException.notFound("Report not found");
        }
        Report report = reportRepository.findById(reportId)
                .orElseThrow(() -> ApiException.notFound("Report not found"));
        return reportService.toFile(report);
    }

    /** The predefined templates, marking the one this doctor uses. */
    @Transactional(readOnly = true)
    public List<TemplateOption> templateOptions(Long doctorId) {
        String current = selectedTemplate(doctorProfile(doctorId)).id();
        return templateCatalog.all().stream()
                .map(t -> new TemplateOption(t.id(), t.title(), t.description(), t.sections(), t.content(),
                        t.id().equals(current)))
                .toList();
    }

    @Transactional(readOnly = true)
    public TemplateDto getTemplate(Long doctorId) {
        DoctorProfile profile = doctorProfile(doctorId);
        SummaryTemplate template = selectedTemplate(profile);
        return new TemplateDto(template.id(), template.title(), template.content());
    }

    /** The doctor picks one of the predefined templates (writing their own is not possible yet). */
    @Transactional
    public TemplateDto chooseTemplate(Long doctorId, String templateId) {
        SummaryTemplate template = predefined(templateId);
        DoctorProfile profile = doctorProfile(doctorId);
        profile.useTemplate(template.id(), template.content());
        doctorProfileRepository.save(profile);
        return new TemplateDto(template.id(), template.title(), template.content());
    }

    /** Formats the doctor's most recent READY visit with one of the templates (nothing is saved). */
    public PreviewDto previewTemplate(Long doctorId, String templateId) {
        String draftTemplate = predefined(templateId).content();
        Visit latest = visitRepository.findSubmittedForDoctor(doctorId, VisitStatus.READY)
                .stream().filter(v -> !"manual".equals(v.getSummaryTemplateId())).findFirst()
                .orElseThrow(() -> ApiException.notFound("No completed visit yet to preview the template with"));
        String patientName = userRepository.findById(latest.getPatientId()).map(User::getFullName).orElse(null);
        return new PreviewDto(latest.getId(), patientName,
                orchestrator.previewWithTemplate(latest.getId(), draftTemplate.strip()));
    }

    // ---- helpers ----

    private SummaryTemplate selectedTemplate(DoctorProfile profile) {
        return templateCatalog.find(profile.getTemplateId()).orElseGet(templateCatalog::defaultTemplate);
    }

    private SummaryTemplate predefined(String templateId) {
        return templateCatalog.find(templateId)
                .orElseThrow(() -> ApiException.badRequest("Unknown template: " + templateId));
    }

    private Visit loadForDoctor(Long doctorId, Long visitId) {
        return visitRepository.findById(visitId)
                .filter(v -> v.getDoctorId().equals(doctorId) && v.getSubmittedAt() != null)
                .orElseThrow(() -> ApiException.notFound("Visit not found"));
    }

    private DoctorProfile doctorProfile(Long doctorId) {
        return doctorProfileRepository.findById(doctorId)
                .orElseThrow(() -> ApiException.notFound("Doctor profile not found"));
    }

    private PatientInfo patientInfo(Visit visit, List<CaseEntry> entries) {
        var patient = orchestrator.patientContextForVisit(visit);
        if (entries.stream().noneMatch(entry -> entry.getType() == CaseEntryType.PATIENT_PROFILE)) {
            return new PatientInfo(visit.getPatientId(), patient.fullName(), patient.age(), patient.gender(),
                    patient.knownConditions(), null, null, null, null, List.of());
        }
        return new PatientInfo(visit.getPatientId(), patient.fullName(), patient.age(), patient.gender(),
                patient.knownConditions(), patient.place(), patient.medicalHistory(), patient.familyHistory(),
                patient.otherHealthInfo(), patient.healthHistoryVersions());
    }

    private static String latest(List<CaseEntry> entries, CaseEntryType type) {
        String result = null;
        for (CaseEntry e : entries) {
            if (e.getType() == type) {
                result = e.getContent();
            }
        }
        return result;
    }
}
