package com.medibrief.visit;

import java.time.Instant;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.medibrief.agents.FollowUpAgent;
import com.medibrief.agents.FormatterAgent;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medibrief.agents.PatientContext;
import com.medibrief.agents.QaPair;
import com.medibrief.agents.SummaryAgent;
import com.medibrief.ai.AiFailure;
import com.medibrief.caselog.CaseEntry;
import com.medibrief.caselog.CaseEntryType;
import com.medibrief.caselog.CaseLogService;
import com.medibrief.common.ApiException;
import com.medibrief.question.DoctorQuestionService;
import com.medibrief.question.QuestionCategory;
import com.medibrief.report.ExtractionStatus;
import com.medibrief.report.Report;
import com.medibrief.report.ReportRepository;
import com.medibrief.storage.FileTypeDetector.FileType;
import com.medibrief.storage.FileTypeDetector;
import com.medibrief.storage.StorageService;
import com.medibrief.transcription.TranscriptionService;
import com.medibrief.doctor.TemplateCatalog;
import com.medibrief.user.PatientProfile;
import com.medibrief.user.PatientHealthHistory.Version;
import com.medibrief.user.PatientProfileRepository;
import com.medibrief.user.UserRepository;
import com.medibrief.verify.SummaryVerifier;
import com.medibrief.visit.dto.ClinicalBrief;

/**
 * Moves a visit through its statuses and calls the right agent at each step:
 *
 *   CREATED -> TRANSCRIBING  (voice -> text, Whisper)
 *           -> SUMMARISING   (Summary Agent, pass 1: transcript + documents -> initial summary)
 *           -> FOLLOW_UP     (Follow-up Agent reads the initial summary, the patient's words and
 *                             the documents, and asks one question at a time, starting with the
 *                             doctor's own questions; the patient answers in later HTTP requests)
 *           -> REVIEW        (the patient checks what they said, may correct it, and submits)
 *           -> FORMATTING    (Summary Agent, pass 2: initial summary + Q&A + corrections ->
 *                             complete summary; then Formatter Agent -> doctor's template;
 *                             then SummaryVerifier)
 *           -> READY         (the doctor can read it)
 *
 * This is a plain Spring service, not a workflow framework. All state lives in
 * the database (the visit row and the append-only case log), so the follow-up
 * loop naturally continues across separate requests while the patient takes
 * their time to answer.
 *
 * No method here is @Transactional on purpose: LLM calls can take many seconds,
 * and we don't want to hold a database transaction open that long.
 */
@Service
public class VisitOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(VisitOrchestrator.class);
    /** ANSWER_EDIT entries look like "Q2: the new answer". */
    private static final Pattern ANSWER_EDIT = Pattern.compile("^Q(\\d+):\\s?(.*)$", Pattern.DOTALL);

    private final VisitRepository visitRepository;
    private final CaseLogService caseLog;
    private final ReportRepository reportRepository;
    private final UserRepository userRepository;
    private final PatientProfileRepository patientProfileRepository;
    private final TemplateCatalog templateCatalog;
    private final ObjectMapper mapper;
    private final DoctorQuestionService doctorQuestions;
    private final TranscriptionService transcriptionService;
    private final StorageService storage;
    private final SummaryAgent summaryAgent;
    private final FollowUpAgent followUpAgent;
    private final FormatterAgent formatterAgent;
    private final SummaryVerifier verifier;
    private final TransactionTemplate transaction;
    private final int reportWaitSeconds;

    public VisitOrchestrator(VisitRepository visitRepository, CaseLogService caseLog,
                             ReportRepository reportRepository, UserRepository userRepository,
                             PatientProfileRepository patientProfileRepository,
                             TemplateCatalog templateCatalog, ObjectMapper mapper,
                             DoctorQuestionService doctorQuestions, TranscriptionService transcriptionService, StorageService storage,
                             SummaryAgent summaryAgent, FollowUpAgent followUpAgent, FormatterAgent formatterAgent,
                             SummaryVerifier verifier, PlatformTransactionManager transactionManager,
                             @Value("${app.visit.report-wait-seconds}") int reportWaitSeconds) {
        this.visitRepository = visitRepository;
        this.caseLog = caseLog;
        this.reportRepository = reportRepository;
        this.userRepository = userRepository;
        this.patientProfileRepository = patientProfileRepository;
        this.templateCatalog = templateCatalog;
        this.mapper = mapper;
        this.doctorQuestions = doctorQuestions;
        this.transcriptionService = transcriptionService;
        this.storage = storage;
        this.summaryAgent = summaryAgent;
        this.followUpAgent = followUpAgent;
        this.formatterAgent = formatterAgent;
        this.verifier = verifier;
        this.transaction = new TransactionTemplate(transactionManager);
        this.reportWaitSeconds = reportWaitSeconds;
    }

    /**
     * Steps 1-3 for a new visit: transcribe, summarise, ask the first question.
     * Exactly one of audio / typedTranscript is given. Any failure marks the visit
     * FAILED with a reason the patient can see; it is not thrown.
     */
    public void startIntake(Long visitId, byte[] audio, FileType audioType, String typedTranscript) {
        startIntake(visitId, visit -> audio != null
                ? transcriptionService.transcribe(visitId, audio, audioType) : typedTranscript.strip());
    }

    public void startSavedIntake(Long visitId, String description) {
        startIntake(visitId, visit -> description.isBlank() ? transcribeSavedRecordings(visit) : description.strip());
    }

    private void startIntake(Long visitId, java.util.function.Function<Visit, String> prepareTranscript) {
        Visit visit = load(visitId);
        try {
            // 1. Voice -> transcript
            visit = setStatus(visit, VisitStatus.TRANSCRIBING);
            String transcript = prepareTranscript.apply(visit);
            caseLog.append(visitId, CaseEntryType.TRANSCRIPT, transcript);

            visit = setStatus(visit, VisitStatus.SUMMARISING);
            summariseIntake(visit, transcript);
        } catch (RuntimeException e) {
            fail(visitId, e);
        }
    }

    private String transcribeSavedRecordings(Visit visit) {
        List<String> paths = visit.getIntakeRecordingPaths();
        List<String> transcripts = new ArrayList<>(caseLog.getEntries(visit.getId(), CaseEntryType.RECORDING_TRANSCRIPT)
                .stream().map(CaseEntry::getContent).toList());
        for (int index = transcripts.size(); index < paths.size(); index++) {
            try (var input = storage.load(paths.get(index)).getInputStream()) {
                byte[] bytes = input.readAllBytes();
                FileType type = FileTypeDetector.detectAudio(bytes);
                if (type == null) throw ApiException.badRequest("A saved recording could not be read");
                String transcript;
                try {
                    transcript = transcriptionService.transcribe(visit.getId(), bytes, type);
                } catch (ApiException e) {
                    if (paths.size() == 1) throw e;
                    throw new ApiException(e.getStatus(), "Recording " + (index + 1) + ": " + e.getMessage());
                }
                if (paths.size() > 1) caseLog.append(visit.getId(), CaseEntryType.RECORDING_TRANSCRIPT, transcript);
                transcripts.add(transcript);
            } catch (IOException e) {
                throw new UncheckedIOException("Could not read a saved recording", e);
            }
        }
        if (transcripts.size() == 1) return transcripts.getFirst();
        List<String> sections = new ArrayList<>();
        for (int index = 0; index < transcripts.size(); index++) {
            sections.add("Recording " + (index + 1) + ":\n" + transcripts.get(index));
        }
        return String.join("\n\n", sections);
    }

    private void summariseIntake(Visit visit, String transcript) {
        Long visitId = visit.getId();
        List<String> savedReports = reportTexts(visitId);
        List<Long> missingReports = visit.getReportIds().stream()
                .filter(id -> savedReports.stream().noneMatch(text -> text.startsWith("Report #" + id + " (")))
                .toList();
        for (Report report : waitForExtractions(missingReports)) {
            caseLog.append(visitId, CaseEntryType.REPORT_EXTRACTION, describeReport(report));
        }
        PatientContext patient = patientContextForVisit(visit);
        if (caseLog.getLatest(visitId, CaseEntryType.PATIENT_PROFILE).isEmpty()) {
            caseLog.append(visitId, CaseEntryType.PATIENT_PROFILE, mapper.valueToTree(patient).toString());
        }
        SummaryAgent.SummaryResult summary = summaryAgent.run(visitId, patient, transcript, reportTexts(visitId));
        caseLog.append(visitId, CaseEntryType.INITIAL_SUMMARY, summary.summary());
        saveClarificationPlan(visitId, summary.clarificationQuestions());
        visit.setComplaintCategory(QuestionCategory.findOrGeneral(summary.complaintCategory()).id());
        askNextQuestionOrReview(setStatus(visit, VisitStatus.FOLLOW_UP));
    }

    /** The patient answered the pending question: append it and take the next loop turn. */
    public void submitAnswer(Long visitId, String answerText) {
        Visit visit = load(visitId);
        caseLog.append(visitId, CaseEntryType.ANSWER, answerText.strip());
        try {
            askNextQuestionOrReview(visit);
        } catch (RuntimeException e) {
            fail(visitId, e);
        }
    }

    /**
     * The patient checked everything on the review page and pressed Submit. Anything they
     * changed is APPENDED as a correction (nothing earlier is edited), then the summary is
     * completed and formatted for the doctor.
     *
     * @param editedDescription the description as the patient left it (null = unchanged)
     * @param editedAnswers     question number (1-based) -> the answer as the patient left it
     */
    public void submitReview(Long visitId, String editedDescription, Map<Integer, String> editedAnswers) {
        transaction.executeWithoutResult(status -> recordSubmission(visitId, editedDescription, editedAnswers));
        try {
            finish(load(visitId));
        } catch (RuntimeException e) {
            fail(visitId, e);
        }
    }

    private void recordSubmission(Long visitId, String editedDescription, Map<Integer, String> editedAnswers) {
        if (visitRepository.claimSubmission(visitId, Instant.now()) == 0) {
            throw ApiException.conflict("This visit is not waiting for your review");
        }
        List<QaPair> current = currentQaPairs(visitId);
        for (Integer number : editedAnswers.keySet()) {
            if (number == null || number < 1 || number > current.size()) {
                throw ApiException.badRequest("There is no question " + number);
            }
        }
        if (editedDescription != null && !editedDescription.isBlank()
                && !editedDescription.strip().equals(currentDescription(visitId))) {
            caseLog.append(visitId, CaseEntryType.DESCRIPTION_EDIT, editedDescription.strip());
        }
        for (Map.Entry<Integer, String> edit : new TreeMap<>(editedAnswers).entrySet()) {
            String answer = edit.getValue() == null ? "" : edit.getValue().strip();
            if (!answer.isEmpty() && !answer.equals(current.get(edit.getKey() - 1).answer())) {
                caseLog.append(visitId, CaseEntryType.ANSWER_EDIT, "Q" + edit.getKey() + ": " + answer);
            }
        }
        caseLog.append(visitId, CaseEntryType.SUBMITTED, "The patient reviewed and submitted the visit.");
    }

    /** Resume a failed visit from its saved intake, follow-up, or submitted review. */
    public void resume(Long visitId) {
        Visit visit = load(visitId);
        if (!canResume(visit)) {
            throw ApiException.conflict("This visit cannot be retried.");
        }
        boolean submitted = caseLog.getLatest(visitId, CaseEntryType.SUBMITTED).isPresent();
        boolean hasInitialSummary = caseLog.getLatest(visitId, CaseEntryType.INITIAL_SUMMARY).isPresent();
        String transcript = latestContent(visitId, CaseEntryType.TRANSCRIPT);
        VisitStatus next = submitted ? VisitStatus.FORMATTING
                : hasInitialSummary ? VisitStatus.FOLLOW_UP : transcript.isBlank() ? VisitStatus.TRANSCRIBING : VisitStatus.SUMMARISING;
        if (visitRepository.claimRetry(visitId, next, Instant.now()) == 0) {
            throw ApiException.conflict("This visit is already being retried or has moved on.");
        }
        log.info("Visit #{} | retry | {}", visitId, next);
        visit = load(visitId);
        try {
            if (submitted) {
                finish(visit);
            } else if (!hasInitialSummary) {
                if (transcript.isBlank()) startSavedIntake(visitId, "");
                else summariseIntake(visit, transcript);
            } else if (!lastEntryIsQuestion(visitId)) {
                askNextQuestionOrReview(visit);
            }
            // otherwise a question is already waiting for the patient
        } catch (RuntimeException e) {
            fail(visitId, e);
        }
    }

    public boolean canResume(Visit visit) {
        return visit.getStatus() == VisitStatus.FAILED && !visit.isIntakeRetryBlocked()
                && (!visit.getIntakeRecordingPaths().isEmpty()
                || caseLog.getLatest(visit.getId(), CaseEntryType.INITIAL_SUMMARY).isPresent()
                || !latestContent(visit.getId(), CaseEntryType.TRANSCRIPT).isBlank());
    }

    private boolean lastEntryIsQuestion(Long visitId) {
        List<CaseEntry> entries = caseLog.getEntries(visitId);
        return !entries.isEmpty() && entries.get(entries.size() - 1).getType().isQuestion();
    }

    /**
     * One turn of the agent loop. The hard limit is enforced HERE, in code: once
     * the maximum is reached we stop without even calling the agent. When the loop
     * ends, the visit waits for the patient's review.
     */
    private void askNextQuestionOrReview(Visit visit) {
        Long visitId = visit.getId();
        List<String> clarifications = latestContent(visitId, CaseEntryType.CLARIFICATION_PLAN).lines().toList();
        int asked = caseLog.getEntries(visitId, CaseEntryType.CLARIFICATION_QUESTION).size();
        if (asked < clarifications.size()) {
            caseLog.append(visitId, CaseEntryType.CLARIFICATION_QUESTION, clarifications.get(asked));
            return;
        }
        if (visit.getQuestionsAsked() >= visit.getMaxQuestions()) {
            setStatus(visit, VisitStatus.REVIEW);
            return;
        }

        QuestionCategory category = QuestionCategory.findOrGeneral(visit.getComplaintCategory());
        List<String> doctorsQuestions = doctorQuestions.forVisit(visit.getDoctorId(), category.id()).stream()
                .map(DoctorQuestionService.Question::text).toList();
        FollowUpAgent.FollowUpResult decision = followUpAgent.run(visitId, new FollowUpAgent.Input(
                initialSummary(visitId), latestContent(visitId, CaseEntryType.TRANSCRIPT), reportTexts(visitId),
                qaPairs(visitId), category.title(), doctorsQuestions,
                visit.getQuestionsAsked(), visit.getMaxQuestions()));

        if (decision.done()) {
            setStatus(visit, VisitStatus.REVIEW);
            return;
        }
        caseLog.append(visitId, CaseEntryType.QUESTION, decision.question().strip());
        visit.incrementQuestionsAsked();
        visitRepository.save(visit);
        // Now we wait for the patient's answer (a separate HTTP request).
    }

    /**
     * Summary Agent pass 2 (UPDATED_SUMMARY) -> Formatter Agent (FINAL_SUMMARY)
     * -> verifier warnings -> READY.
     */
    private void finish(Visit visit) {
        Long visitId = visit.getId();
        visit = setStatus(visit, VisitStatus.FORMATTING);
        PatientContext patient = patientContextForVisit(visit);

        // A retry after a failure in the formatter reuses the complete summary already written.
        String completeSummary = latestAfterSubmit(visitId, CaseEntryType.UPDATED_SUMMARY);
        if (completeSummary == null) {
            completeSummary = summaryAgent.update(visitId, patient, initialSummary(visitId), currentDescription(visitId),
                    currentQaPairs(visitId), corrections(visitId)).summary();
            caseLog.append(visitId, CaseEntryType.UPDATED_SUMMARY, completeSummary);
        }

        var template = templateCatalog.defaultTemplate();
        String formatted = latestAfterSubmit(visitId, CaseEntryType.FINAL_SUMMARY);
        List<String> reportTexts = reportTexts(visitId);
        if (formatted == null) {
            reportTexts = refreshPendingReports(visit, reportTexts);
            formatted = formatterAgent.brief(visitId, patient, completeSummary, reportTexts,
                            currentDescription(visitId), currentQaPairs(visitId))
                    .withReportEvidence(BriefReportEvidence.from(reportTexts)).toStored();
            caseLog.append(visitId, CaseEntryType.FINAL_SUMMARY, formatted);
        }

        ClinicalBrief brief = ClinicalBrief.fromStored(formatted);
        List<String> warnings = brief == null ? verifier.verify(formatted, reportTexts) : brief.verificationMessages();
        visit.setWarnings(warnings.isEmpty() ? null : String.join("\n", warnings));
        visit.setChiefComplaint(shorten(brief == null ? FormatterAgent.chiefComplaintOf(formatted) : brief.mainProblem().title(), 300));
        visit.setSummaryTemplateId(template.id());
        setStatus(visit, VisitStatus.READY);
    }

    /**
     * Template preview for the doctor website: runs the Formatter Agent on an
     * existing visit with another template. Nothing is saved to the case log, and
     * the agent-log row has no visit id, so the visit's AI trace stays unchanged.
     */
    public String previewWithTemplate(Long visitId, String template) {
        Visit visit = load(visitId);
        String summary = caseLog.getLatest(visitId, CaseEntryType.UPDATED_SUMMARY)
                .map(CaseEntry::getContent).orElseGet(() -> initialSummary(visitId));
        return formatterAgent.run(null, template, patientContextForVisit(visit), summary,
                reportTexts(visitId)).formattedSummary();
    }

    // ---- reading the case log ----

    private String initialSummary(Long visitId) {
        return caseLog.getLatest(visitId, CaseEntryType.INITIAL_SUMMARY)
                .map(CaseEntry::getContent)
                .orElseThrow(() -> new IllegalStateException("Initial summary missing"));
    }

    private String latestContent(Long visitId, CaseEntryType type) {
        return caseLog.getLatest(visitId, type).map(CaseEntry::getContent).orElse("");
    }

    /** The newest entry of this type written after the patient's (latest) submit, or null. */
    private String latestAfterSubmit(Long visitId, CaseEntryType type) {
        int submittedAt = caseLog.getLatest(visitId, CaseEntryType.SUBMITTED).map(CaseEntry::getSequenceNo).orElse(0);
        return caseLog.getLatest(visitId, type).filter(e -> e.getSequenceNo() > submittedAt)
                .map(CaseEntry::getContent).orElse(null);
    }

    private List<String> reportTexts(Long visitId) {
        Map<String, String> snapshots = new LinkedHashMap<>();
        for (CaseEntry entry : caseLog.getEntries(visitId, CaseEntryType.REPORT_EXTRACTION)) {
            String text = entry.getContent();
            snapshots.put(text.lines().findFirst().orElse(text), text);
        }
        return List.copyOf(snapshots.values());
    }

    private List<String> refreshPendingReports(Visit visit, List<String> snapshots) {
        List<Long> pending = visit.getReportIds().stream().filter(id -> snapshots.stream().anyMatch(text ->
                text.startsWith("Report #" + id + " (")
                        && text.lines().skip(1).findFirst().orElse("").startsWith(
                                "This report could not be read automatically (status: PENDING)."))).toList();
        if (pending.isEmpty()) return snapshots;

        boolean refreshed = false;
        for (Report report : reportRepository.findAllById(pending)) {
            if (report.getExtractionStatus() != ExtractionStatus.PENDING) {
                caseLog.append(visit.getId(), CaseEntryType.REPORT_EXTRACTION, describeReport(report));
                refreshed = true;
            }
        }
        return refreshed ? reportTexts(visit.getId()) : snapshots;
    }

    /** Pairs each QUESTION with the ANSWER that follows it, as the patient first gave it. */
    public List<QaPair> qaPairs(Long visitId) {
        List<QaPair> pairs = new ArrayList<>();
        for (CaseEntry entry : caseLog.getEntries(visitId)) {
            if (entry.getType().isQuestion()) {
                pairs.add(new QaPair(entry.getContent(), null));
            } else if (entry.getType() == CaseEntryType.ANSWER && !pairs.isEmpty()) {
                QaPair last = pairs.remove(pairs.size() - 1);
                pairs.add(new QaPair(last.question(), entry.getContent()));
            }
        }
        return pairs;
    }

    /** The Q&A with the patient's review-page corrections applied. */
    public List<QaPair> currentQaPairs(Long visitId) {
        List<QaPair> pairs = new ArrayList<>(qaPairs(visitId));
        for (CaseEntry edit : caseLog.getEntries(visitId, CaseEntryType.ANSWER_EDIT)) {
            Matcher m = ANSWER_EDIT.matcher(edit.getContent());
            if (m.matches()) {
                int i = Integer.parseInt(m.group(1)) - 1;
                if (i >= 0 && i < pairs.size()) {
                    pairs.set(i, new QaPair(pairs.get(i).question(), m.group(2)));
                }
            }
        }
        return pairs;
    }

    /** The patient's description, with their review-page correction if they made one. */
    public String currentDescription(Long visitId) {
        return caseLog.getLatest(visitId, CaseEntryType.DESCRIPTION_EDIT)
                .or(() -> caseLog.getLatest(visitId, CaseEntryType.TRANSCRIPT))
                .map(CaseEntry::getContent).orElse("");
    }

    /** The corrections, worded for the Summary Agent. */
    private List<String> corrections(Long visitId) {
        List<String> lines = new ArrayList<>();
        for (CaseEntry e : caseLog.getEntries(visitId)) {
            if (e.getType() == CaseEntryType.DESCRIPTION_EDIT) {
                lines.add("The patient corrected their description to: " + e.getContent());
            } else if (e.getType() == CaseEntryType.ANSWER_EDIT) {
                Matcher m = ANSWER_EDIT.matcher(e.getContent());
                lines.add(m.matches()
                        ? "The patient corrected the answer to Q" + m.group(1) + " to: " + m.group(2)
                        : "The patient corrected an answer: " + e.getContent());
            }
        }
        return lines;
    }

    // ---- helpers ----

    /**
     * Report extraction runs in the background after upload. If the patient starts a
     * visit right after uploading, wait (up to a limit) for those reports to finish.
     */
    private List<Report> waitForExtractions(List<Long> reportIds) {
        long deadline = System.currentTimeMillis() + reportWaitSeconds * 1000L;
        while (true) {
            List<Report> reports = reportRepository.findAllById(reportIds);
            boolean anyPending = reports.stream().anyMatch(r -> r.getExtractionStatus() == ExtractionStatus.PENDING);
            if (!anyPending || System.currentTimeMillis() > deadline) {
                return reports;
            }
            try {
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return reports;
            }
        }
    }

    private static String describeReport(Report report) {
        String header = "Report #" + report.getId() + " (file: " + report.getOriginalFilename() + ")\n";
        if (report.getExtractionStatus() == ExtractionStatus.DONE) {
            return header + report.getExtractedText();
        }
        return header + "This report could not be read automatically (status: "
                + report.getExtractionStatus() + "). The doctor should look at the original.";
    }

    private void saveClarificationPlan(Long visitId, List<String> questions) {
        if (questions == null) return;
        String plan = questions.stream().filter(java.util.Objects::nonNull)
                .map(question -> question.replaceAll("\\s+", " ").strip())
                .filter(question -> !question.isBlank() && question.length() <= 400)
                .distinct().limit(3).collect(java.util.stream.Collectors.joining("\n"));
        if (!plan.isEmpty()) caseLog.append(visitId, CaseEntryType.CLARIFICATION_PLAN, plan);
    }

    public PatientContext patientContextForVisit(Visit visit) {
        String snapshot = latestContent(visit.getId(), CaseEntryType.PATIENT_PROFILE);
        if (snapshot.isEmpty()) return patientContext(visit.getPatientId());
        try {
            return mapper.readValue(snapshot, PatientContext.class);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("Invalid visit profile snapshot", e);
        }
    }

    void snapshotSelectedHealth(Visit visit, boolean includeCurrent, List<Version> versions) {
        PatientContext current = patientContext(visit.getPatientId());
        PatientContext snapshot = new PatientContext(current.fullName(), current.age(), current.gender(),
                includeCurrent ? current.knownConditions() : null, includeCurrent ? current.place() : null,
                includeCurrent ? current.medicalHistory() : null, includeCurrent ? current.familyHistory() : null,
                includeCurrent ? current.otherHealthInfo() : null, versions);
        caseLog.append(visit.getId(), CaseEntryType.PATIENT_PROFILE, mapper.valueToTree(snapshot).toString());
    }

    private PatientContext patientContext(Long patientId) {
        String name = userRepository.findById(patientId).map(u -> u.getFullName()).orElse("Patient");
        PatientProfile p = patientProfileRepository.findById(patientId).orElse(null);
        return p == null
                ? new PatientContext(name, null, null, null)
                : new PatientContext(name, p.getAge(), p.getGender(), p.getKnownConditions(),
                        p.getPlace(), p.getMedicalHistory(), p.getFamilyHistory(), p.getOtherHealthInfo());
    }

    private Visit setStatus(Visit visit, VisitStatus status) {
        VisitStatus previous = visit.getStatus();
        visit.setStatus(status);
        Visit saved = visitRepository.save(visit);
        if (previous != status) {
            log.info("Visit #{} | {}", visit.getId(), status);
        }
        return saved;
    }

    private void fail(Long visitId, RuntimeException exception) {
        Visit fresh = load(visitId);
        if (fresh.getStatus() == VisitStatus.TRANSCRIBING && exception instanceof ApiException inputError
                && (inputError.getStatus() == HttpStatus.BAD_REQUEST || inputError.getStatus() == HttpStatus.NOT_FOUND)) {
            fresh.blockIntakeRetry();
        }
        String reason = AiFailure.describe(exception);
        log.error("Visit #{} | {} failed | {}", visitId, fresh.getStatus(), reason, exception);
        fresh.fail(shorten(reason, 1000));
        visitRepository.save(fresh);
    }

    private Visit load(Long visitId) {
        return visitRepository.findById(visitId)
                .orElseThrow(() -> ApiException.notFound("Visit not found"));
    }

    private static String shorten(String text, int max) {
        if (text == null) {
            return null;
        }
        String oneLine = text.lines().map(String::strip).collect(Collectors.joining(" ")).strip();
        return oneLine.length() <= max ? oneLine : oneLine.substring(0, max);
    }
}
