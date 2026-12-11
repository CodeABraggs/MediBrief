package com.medibrief.visit;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.core.io.Resource;
import org.springframework.web.multipart.MultipartFile;

import com.medibrief.caselog.CaseEntry;
import com.medibrief.caselog.CaseEntryType;
import com.medibrief.caselog.CaseLogService;
import com.medibrief.common.ApiException;
import com.medibrief.config.AiProperties;
import com.medibrief.report.ReportService;
import com.medibrief.storage.FileTypeDetector;
import com.medibrief.storage.FileTypeDetector.FileType;
import com.medibrief.storage.StorageService;
import com.medibrief.transcription.TranscriptionService;
import com.medibrief.user.Role;
import com.medibrief.user.PatientHealthHistory;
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
import com.medibrief.visit.dto.VisitDto.PreviousIntake;
import com.medibrief.visit.dto.VisitSummary;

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
    private final StorageService storage;
    private final PatientHealthHistory healthHistory;
    private final int configMaxQuestions;

    public VisitService(VisitRepository visitRepository, UserRepository userRepository,
                        ReportService reportService, ReportRepository reportRepository, CaseLogService caseLog,
                        VisitOrchestrator orchestrator, TranscriptionService transcriptionService,
                        StorageService storage, PatientHealthHistory healthHistory, AiProperties ai) {
        this.visitRepository = visitRepository;
        this.userRepository = userRepository;
        this.reportService = reportService;
        this.reportRepository = reportRepository;
        this.caseLog = caseLog;
        this.orchestrator = orchestrator;
        this.transcriptionService = transcriptionService;
        this.storage = storage;
        this.healthHistory = healthHistory;
        this.configMaxQuestions = ai.agents().followUp().maxQuestions();
    }

    /** Creates a visit from a new description or a previous intake owned by the patient. */
    public VisitDto createVisit(Long patientId, Long doctorId, List<MultipartFile> audio, String typedDescription,
                                List<Long> reportIds, Long previousVisitId, Boolean includeCurrentProfile,
                                List<Long> healthHistoryIds, UUID clientDraftId) {
        String draftKey = clientDraftId == null ? null : clientDraftId.toString();
        Visit existing = existingDraft(patientId, draftKey);
        if (existing != null) return toDto(existing);
        User doctor = userRepository.findById(doctorId)
                .filter(u -> u.getRole() == Role.DOCTOR)
                .orElseThrow(() -> ApiException.badRequest("Please choose a valid doctor"));

        List<Long> uniqueReportIds = reportIds == null ? List.of() : List.copyOf(new LinkedHashSet<>(reportIds));
        for (Long reportId : uniqueReportIds) {
            reportService.getOwnedReport(patientId, reportId); // 404 if not the patient's own report
        }

        List<MultipartFile> recordings = audio == null ? List.of() : audio;
        boolean hasAudio = !recordings.isEmpty();
        boolean hasText = typedDescription != null && !typedDescription.isBlank();
        if ((hasAudio ? 1 : 0) + (hasText ? 1 : 0) + (previousVisitId == null ? 0 : 1) != 1) {
            throw ApiException.badRequest("Choose one description: a recording, typed text, or an earlier visit");
        }
        var selectedHistories = healthHistory.select(patientId, healthHistoryIds);
        List<String> recordingPaths = List.of();
        String description = hasText ? typedDescription : "";
        if (hasAudio) {
            recordingPaths = storeRecordings(patientId, recordings);
        } else if (previousVisitId != null) {
            Visit source = loadOwned(patientId, previousVisitId);
            if (source.isIntakeRetryBlocked()) {
                throw ApiException.badRequest("This visit has no usable recording to reuse");
            }
            recordingPaths = source.getIntakeRecordingPaths();
            description = previousDescription(source);
            if (description.isBlank() && recordingPaths.isEmpty()) {
                throw ApiException.badRequest("This visit has no description to reuse");
            }
        } else if (typedDescription.length() > MAX_TYPED_TRANSCRIPT) {
            throw ApiException.badRequest("The description is too long");
        }

        Visit draft = new Visit(patientId, doctor.getId(), configMaxQuestions, uniqueReportIds, recordingPaths, previousVisitId);
        draft.setClientDraftId(draftKey);
        Visit visit;
        try {
            visit = visitRepository.save(draft);
        } catch (DataIntegrityViolationException e) {
            existing = existingDraft(patientId, draftKey);
            if (existing != null) return toDto(existing);
            throw e;
        }
        if (includeCurrentProfile != null || !selectedHistories.isEmpty()) {
            orchestrator.snapshotSelectedHealth(visit, Boolean.TRUE.equals(includeCurrentProfile), selectedHistories);
        }
        orchestrator.startSavedIntake(visit.getId(), description);
        return toDto(loadOwned(patientId, visit.getId()));
    }

    private Visit existingDraft(Long patientId, String draftKey) {
        if (draftKey == null) return null;
        Visit existing = visitRepository.findByPatientIdAndClientDraftId(patientId, draftKey).orElse(null);
        if (existing != null && existing.getDiscardedAt() != null) throw ApiException.conflict("This draft was discarded");
        return existing;
    }

    private List<String> storeRecordings(Long patientId, List<MultipartFile> recordings) {
        List<FileType> types = new ArrayList<>();
        for (int index = 0; index < recordings.size(); index++) {
            try (var input = recordings.get(index).getInputStream()) {
                FileType type = FileTypeDetector.detectAudio(input.readNBytes(12));
                if (type == null) {
                    throw ApiException.badRequest("Audio file " + (index + 1) + " is empty or uses an unsupported format");
                }
                types.add(type);
            } catch (IOException e) {
                throw new UncheckedIOException("Could not read audio upload", e);
            }
        }
        List<String> paths = new ArrayList<>();
        for (int index = 0; index < recordings.size(); index++) {
            paths.add(storage.store("visit-recordings", patientId, readBytes(recordings.get(index)), types.get(index).extension()));
        }
        return paths;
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
        var context = orchestrator.patientContextForVisit(visit);
        List<String> sharedHealthHistory = new ArrayList<>();
        if (context.hasCurrentHistory()) sharedHealthHistory.add("Current health profile");
        context.healthHistoryVersions().forEach(version -> sharedHealthHistory.add(version.label()));
        return new ReviewDto(visitId, doctorName, orchestrator.currentDescription(visitId), answers, reports, sharedHealthHistory,
                visit.getIntakeRecordingPaths().size(), visit.getStatus() == VisitStatus.REVIEW);
    }

    /** The patient submits the visit to the doctor, with any corrections from the review page. */
    public VisitDto submit(Long patientId, Long visitId, SubmitRequest request) {
        Visit visit = loadOwned(patientId, visitId);
        if (visit.getStatus() != VisitStatus.REVIEW) {
            throw ApiException.conflict("This visit is not waiting for your review");
        }
        if (request != null && request.description() != null
                && request.description().length() > Math.max(MAX_TYPED_TRANSCRIPT, orchestrator.currentDescription(visitId).length())) {
            throw ApiException.badRequest("The edited description is too long");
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
        return visitRepository.findByPatientIdAndDiscardedAtIsNullOrderByCreatedAtDesc(patientId).stream()
                .map(this::toDto).toList();
    }

    public void discardDraft(Long patientId, Long visitId) {
        if (visitRepository.discardDraft(visitId, patientId, Instant.now()) != 0) return;
        Visit visit = visitRepository.findById(visitId).filter(v -> v.getPatientId().equals(patientId))
                .orElseThrow(() -> ApiException.notFound("Visit not found"));
        if (visit.getDiscardedAt() == null) throw ApiException.conflict("This visit has already been submitted");
    }

    public VisitDto getForPatient(Long patientId, Long visitId) {
        return toDto(loadOwned(patientId, visitId));
    }

    public VisitSummary summary(Long patientId, Long visitId) {
        Visit visit = loadOwned(patientId, visitId);
        if (visit.getStatus() != VisitStatus.READY) {
            throw ApiException.conflict("The visit summary is still being prepared");
        }
        return caseLog.getLatest(visitId, CaseEntryType.FINAL_SUMMARY)
                .map(entry -> VisitSummary.from(entry.getContent(), visit.getWarnings()))
                .orElseThrow(() -> ApiException.notFound("Visit summary not found"));
    }

    public List<PreviousIntake> previousIntakes(Long patientId) {
        return visitRepository.findByPatientIdAndDiscardedAtIsNullOrderByCreatedAtDesc(patientId).stream()
                .filter(visit -> !visit.isIntakeRetryBlocked())
                .map(visit -> {
                    int count = visit.getIntakeRecordingPaths().size();
                    return new PreviousIntake(visit.getId(), visit.getCreatedAt(), previousDescription(visit), count > 0, count);
                })
                .filter(intake -> intake.hasRecording() || !intake.description().isBlank())
                .toList();
    }

    public record Recording(Resource content, String contentType) {
    }

    public Recording recording(Long patientId, Long visitId, int number) {
        List<String> paths = loadOwned(patientId, visitId).getIntakeRecordingPaths();
        if (number < 1 || number > paths.size()) throw ApiException.notFound("Recording not found");
        Resource content = storage.load(paths.get(number - 1));
        try (var stream = content.getInputStream()) {
            FileType type = FileTypeDetector.detectAudio(stream.readNBytes(12));
            if (type == null) throw ApiException.notFound("Recording unavailable");
            return new Recording(content, type.mimeType());
        } catch (IOException e) {
            throw new UncheckedIOException("Could not open the recording", e);
        }
    }

    private String previousDescription(Visit visit) {
        return visit.getIntakeRecordingPaths().isEmpty() ? orchestrator.currentDescription(visit.getId())
                : caseLog.getLatest(visit.getId(), CaseEntryType.TRANSCRIPT).map(CaseEntry::getContent).orElse("");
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
                .filter(v -> v.getPatientId().equals(patientId) && v.getDiscardedAt() == null)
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
                v.getSubmittedAt() != null, v.getClientDraftId(),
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
