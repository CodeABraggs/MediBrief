package com.medibrief.visit;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.LinkedHashSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import com.medibrief.caselog.CaseEntry;
import com.medibrief.caselog.CaseEntryType;
import com.medibrief.caselog.CaseLogService;
import com.medibrief.common.ApiException;
import com.medibrief.config.AiProperties;
import com.medibrief.report.ReportService;
import com.medibrief.storage.FileTypeDetector;
import com.medibrief.storage.FileTypeDetector.FileType;
import com.medibrief.transcription.TranscriptionService;
import com.medibrief.user.Role;
import com.medibrief.user.User;
import com.medibrief.user.UserRepository;
import com.medibrief.agents.QaPair;
import com.medibrief.report.ReportRepository;
import com.medibrief.report.dto.ReportDto;
import com.medibrief.visit.dto.ReviewDtos.AnswerChange;
import com.medibrief.visit.dto.ReviewDtos.ReviewAnswer;
import com.medibrief.visit.dto.ReviewDtos.ReviewDto;
import com.medibrief.visit.dto.ReviewDtos.SubmitRequest;
import com.medibrief.visit.dto.VisitDto;

/**
 * Patient-facing visit operations: input checks and ownership rules live here;
 * the actual workflow is in VisitOrchestrator.
 */
@Service
public class VisitService {

    private static final int MAX_TYPED_TRANSCRIPT = 5000;

    private final VisitRepository visitRepository;
    private final UserRepository userRepository;
    private final ReportService reportService;
    private final ReportRepository reportRepository;
    private final CaseLogService caseLog;
    private final VisitOrchestrator orchestrator;
    private final TranscriptionService transcriptionService;
    private final int configMaxQuestions;

    public VisitService(VisitRepository visitRepository, UserRepository userRepository,
                        ReportService reportService, ReportRepository reportRepository, CaseLogService caseLog,
                        VisitOrchestrator orchestrator, TranscriptionService transcriptionService,
                        AiProperties ai) {
        this.visitRepository = visitRepository;
        this.userRepository = userRepository;
        this.reportService = reportService;
        this.reportRepository = reportRepository;
        this.caseLog = caseLog;
        this.orchestrator = orchestrator;
        this.transcriptionService = transcriptionService;
        this.configMaxQuestions = ai.agents().followUp().maxQuestions();
    }

    /**
     * Creates a visit and runs the intake (transcribe, summarise, first question).
     * The patient either records audio or (for testing / patients who prefer typing)
     * sends the description as text.
     */
    public VisitDto createVisit(Long patientId, Long doctorId, MultipartFile audio, String typedDescription,
                                List<Long> reportIds) {
        User doctor = userRepository.findById(doctorId)
                .filter(u -> u.getRole() == Role.DOCTOR)
                .orElseThrow(() -> ApiException.badRequest("Please choose a valid doctor"));

        List<Long> uniqueReportIds = reportIds == null ? List.of() : List.copyOf(new LinkedHashSet<>(reportIds));
        for (Long reportId : uniqueReportIds) {
            reportService.getOwnedReport(patientId, reportId); // 404 if not the patient's own report
        }

        boolean hasAudio = audio != null && !audio.isEmpty();
        boolean hasText = typedDescription != null && !typedDescription.isBlank();
        if (hasAudio == hasText) {
            throw ApiException.badRequest("Please send either a voice recording or a typed description");
        }
        byte[] audioBytes = null;
        FileType audioType = null;
        if (hasAudio) {
            audioBytes = readBytes(audio);
            audioType = FileTypeDetector.detectAudio(audioBytes);
            if (audioType == null) {
                throw ApiException.badRequest("Unsupported audio format. Please record again.");
            }
        } else if (typedDescription.length() > MAX_TYPED_TRANSCRIPT) {
            throw ApiException.badRequest("The description is too long");
        }

        Visit visit = visitRepository.save(new Visit(patientId, doctor.getId(), configMaxQuestions, uniqueReportIds));
        orchestrator.startIntake(visit.getId(), audioBytes, audioType, typedDescription);
        return toDto(loadOwned(patientId, visit.getId()));
    }

    /** The patient answers the pending question, by text or by voice. */
    public VisitDto answer(Long patientId, Long visitId, String answerText, MultipartFile audio) {
        Visit visit = loadOwned(patientId, visitId);
        if (visit.getStatus() != VisitStatus.FOLLOW_UP || pendingQuestion(visitId) == null) {
            throw ApiException.conflict("This visit is not waiting for an answer");
        }

        String text = answerText;
        if (audio != null && !audio.isEmpty()) {
            byte[] bytes = readBytes(audio);
            FileType type = FileTypeDetector.detectAudio(bytes);
            if (type == null) {
                throw ApiException.badRequest("Unsupported audio format. Please record again.");
            }
            text = transcriptionService.transcribe(visitId, bytes, type);
        }
        if (text == null || text.isBlank()) {
            throw ApiException.badRequest("Please type or record an answer");
        }

        orchestrator.submitAnswer(visitId, text);
        return toDto(loadOwned(patientId, visitId));
    }

    /** "Try again" after the AI failed part-way through a visit. */
    public VisitDto retry(Long patientId, Long visitId) {
        loadOwned(patientId, visitId);
        orchestrator.resume(visitId);
        return toDto(loadOwned(patientId, visitId));
    }

    /** The review page: the description, every question with its answer, and the attached documents. */
    public ReviewDto review(Long patientId, Long visitId) {
        Visit visit = loadOwned(patientId, visitId);
        List<QaPair> pairs = orchestrator.currentQaPairs(visitId);
        List<ReviewAnswer> answers = new java.util.ArrayList<>();
        for (int i = 0; i < pairs.size(); i++) {
            answers.add(new ReviewAnswer(i + 1, pairs.get(i).question(), pairs.get(i).answer()));
        }
        List<ReportDto> reports = reportRepository.findAllById(visit.getReportIds()).stream()
                .map(ReportDto::from).toList();
        String doctorName = userRepository.findById(visit.getDoctorId()).map(User::getFullName).orElse(null);
        return new ReviewDto(visitId, doctorName, orchestrator.currentDescription(visitId), answers, reports,
                visit.getStatus() == VisitStatus.REVIEW);
    }

    /** The patient submits the visit to the doctor, with any corrections from the review page. */
    public VisitDto submit(Long patientId, Long visitId, SubmitRequest request) {
        Visit visit = loadOwned(patientId, visitId);
        if (visit.getStatus() != VisitStatus.REVIEW) {
            throw ApiException.conflict("This visit is not waiting for your review");
        }
        Map<Integer, String> answers = new HashMap<>();
        if (request != null && request.answers() != null) {
            for (AnswerChange change : request.answers()) {
                answers.put(change.number(), change.answer());
            }
        }
        orchestrator.submitReview(visitId, request == null ? null : request.description(), answers);
        return toDto(loadOwned(patientId, visitId));
    }

    public List<VisitDto> listForPatient(Long patientId) {
        return visitRepository.findByPatientIdOrderByCreatedAtDesc(patientId).stream().map(this::toDto).toList();
    }

    public VisitDto getForPatient(Long patientId, Long visitId) {
        return toDto(loadOwned(patientId, visitId));
    }

    /** The question waiting for an answer: the last case-log entry, if it is a QUESTION. */
    public String pendingQuestion(Long visitId) {
        CaseEntry question = pendingQuestionEntry(visitId);
        return question == null ? null : question.getContent();
    }

    private CaseEntry pendingQuestionEntry(Long visitId) {
        List<CaseEntry> entries = caseLog.getEntries(visitId);
        if (entries.isEmpty()) {
            return null;
        }
        CaseEntry last = entries.get(entries.size() - 1);
        return last.getType().isQuestion() ? last : null;
    }

    private Visit loadOwned(Long patientId, Long visitId) {
        return visitRepository.findById(visitId)
                .filter(v -> v.getPatientId().equals(patientId))
                .orElseThrow(() -> ApiException.notFound("Visit not found"));
    }

    private VisitDto toDto(Visit v) {
        String doctorName = userRepository.findById(v.getDoctorId()).map(User::getFullName).orElse(null);
        CaseEntry pending = v.getStatus() == VisitStatus.FOLLOW_UP ? pendingQuestionEntry(v.getId()) : null;
        return new VisitDto(v.getId(), v.getDoctorId(), doctorName, v.getStatus(), v.getComplaintCategory(),
                v.getQuestionsAsked(), v.getMaxQuestions(), pending == null ? null : pending.getContent(),
                pending != null && pending.getType() == CaseEntryType.CLARIFICATION_QUESTION,
                v.getFailureReason(),
                orchestrator.canResume(v),
                caseLog.getLatest(v.getId(), CaseEntryType.SUBMITTED).isPresent(),
                v.getCreatedAt(), v.getUpdatedAt());
    }

    private static byte[] readBytes(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read upload", e);
        }
    }
}
