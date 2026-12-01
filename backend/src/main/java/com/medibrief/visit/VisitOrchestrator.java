package com.medibrief.visit;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.medibrief.agents.FollowUpAgent;
import com.medibrief.agents.FormatterAgent;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medibrief.agents.PatientContext;
import com.medibrief.agents.QaPair;
import com.medibrief.agents.SummaryAgent;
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
import com.medibrief.transcription.TranscriptionService;
import com.medibrief.doctor.TemplateCatalog;
import com.medibrief.user.PatientProfile;
import com.medibrief.user.PatientProfileRepository;
import com.medibrief.user.UserRepository;
import com.medibrief.verify.SummaryVerifier;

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
    private final SummaryAgent summaryAgent;
    private final FollowUpAgent followUpAgent;
    private final FormatterAgent formatterAgent;
    private final SummaryVerifier verifier;
    private final int reportWaitSeconds;

    public VisitOrchestrator(VisitRepository visitRepository, CaseLogService caseLog,
                             ReportRepository reportRepository, UserRepository userRepository,
                             PatientProfileRepository patientProfileRepository,
                             TemplateCatalog templateCatalog, ObjectMapper mapper,
                             DoctorQuestionService doctorQuestions, TranscriptionService transcriptionService,
                             SummaryAgent summaryAgent, FollowUpAgent followUpAgent, FormatterAgent formatterAgent,
                             SummaryVerifier verifier,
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
        this.summaryAgent = summaryAgent;
        this.followUpAgent = followUpAgent;
        this.formatterAgent = formatterAgent;
        this.verifier = verifier;
        this.reportWaitSeconds = reportWaitSeconds;
    }

    /**
     * Steps 1-3 for a new visit: transcribe, summarise, ask the first question.
     * Exactly one of audio / typedTranscript is given. Any failure marks the visit
     * FAILED with a reason the patient can see; it is not thrown.
     */
    public void startIntake(Long visitId, byte[] audio, FileType audioType, String typedTranscript) {
        Visit visit = load(visitId);
        try {
            // 1. Voice -> transcript
            visit = setStatus(visit, VisitStatus.TRANSCRIBING);
            String transcript = audio != null
                    ? transcriptionService.transcribe(visitId, audio, audioType)
                    : typedTranscript.strip();
            caseLog.append(visitId, CaseEntryType.TRANSCRIPT, transcript);

            // 2. Documents + Summary Agent (pass 1)
            visit = setStatus(visit, VisitStatus.SUMMARISING);
            for (Report report : waitForExtractions(visit.getReportIds())) {
                // A snapshot of each document goes into the case log, so the case is
                // complete on its own even if the patient's history changes later.
                caseLog.append(visitId, CaseEntryType.REPORT_EXTRACTION, describeReport(report));
            }

            PatientContext patient = patientContext(visit.getPatientId());
            caseLog.append(visitId, CaseEntryType.PATIENT_PROFILE, mapper.valueToTree(patient).toString());
            SummaryAgent.SummaryResult summary = summaryAgent.run(visitId, patient, transcript, reportTexts(visitId));
            caseLog.append(visitId, CaseEntryType.INITIAL_SUMMARY, summary.summary());
            saveClarificationPlan(visitId, summary.clarificationQuestions());
            visit.setComplaintCategory(QuestionCategory.findOrGeneral(summary.complaintCategory()).id());

            // 3. First turn of the follow-up loop
            visit = setStatus(visit, VisitStatus.FOLLOW_UP);
            askNextQuestionOrReview(visit);
        } catch (ApiException e) {
            fail(visit, e.getMessage());
        } catch (RuntimeException e) {
            log.error("Visit {} failed during intake", visitId, e);
            fail(visit, e.getMessage());
        }
    }

    /** The patient answered the pending question: append it and take the next loop turn. */
    public void submitAnswer(Long visitId, String answerText) {
        Visit visit = load(visitId);
        caseLog.append(visitId, CaseEntryType.ANSWER, answerText.strip());
        try {
            askNextQuestionOrReview(visit);
        } catch (RuntimeException e) {
            log.error("Visit {} failed after an answer", visitId, e);
            fail(visit, e.getMessage());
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
        Visit visit = load(visitId);
        if (visit.getStatus() != VisitStatus.REVIEW) {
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
        try {
            finish(visit);
        } catch (RuntimeException e) {
            log.error("Visit {} failed after submit", visitId, e);
            fail(visit, e.getMessage());
        }
    }

    /**
     * "Try again" for a FAILED visit. Because everything done so far is in the case
     * log, the visit can continue from where it stopped, as long as the initial summary
     * was already written. (If it failed before that, the patient starts a new visit.)
     */
    public void resume(Long visitId) {
        Visit visit = load(visitId);
        if (!canResume(visit)) {
            throw ApiException.conflict("This visit cannot be continued. Please start a new visit.");
        }
        visit.resumeAfterFailure();
        visit = visitRepository.save(visit);
        try {
            if (caseLog.getLatest(visitId, CaseEntryType.SUBMITTED).isPresent()) {
                finish(visit); // the patient had already submitted: only the last step is left
            } else if (!lastEntryIsQuestion(visitId)) {
                askNextQuestionOrReview(visit);
            }
            // otherwise a question is already waiting for the patient
        } catch (RuntimeException e) {
            log.error("Visit {} failed again after retry", visitId, e);
            fail(visit, e.getMessage());
        }
    }

    public boolean canResume(Visit visit) {
        return visit.getStatus() == VisitStatus.FAILED
                && caseLog.getLatest(visit.getId(), CaseEntryType.INITIAL_SUMMARY).isPresent();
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
            completeSummary = summaryAgent.update(visitId, patient, initialSummary(visitId), qaPairs(visitId),
                    corrections(visitId)).summary();
            caseLog.append(visitId, CaseEntryType.UPDATED_SUMMARY, completeSummary);
        }

        List<String> reportTexts = reportTexts(visitId);
        var template = templateCatalog.defaultTemplate();
        FormatterAgent.FormatterResult output = formatterAgent.run(visitId, template.content(), patient,
                completeSummary, reportTexts);
        caseLog.append(visitId, CaseEntryType.FINAL_SUMMARY, output.formattedSummary());

        List<String> warnings = verifier.verify(output.formattedSummary(), reportTexts);
        visit.setWarnings(warnings.isEmpty() ? null : String.join("\n", warnings));
        visit.setChiefComplaint(shorten(FormatterAgent.chiefComplaintOf(output.formattedSummary()), 300));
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
        return caseLog.getEntries(visitId, CaseEntryType.REPORT_EXTRACTION).stream()
                .map(CaseEntry::getContent).toList();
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

    private PatientContext patientContext(Long patientId) {
        String name = userRepository.findById(patientId).map(u -> u.getFullName()).orElse("Patient");
        PatientProfile p = patientProfileRepository.findById(patientId).orElse(null);
        return p == null
                ? new PatientContext(name, null, null, null)
                : new PatientContext(name, p.getAge(), p.getGender(), p.getKnownConditions(),
                        p.getPlace(), p.getMedicalHistory(), p.getFamilyHistory(), p.getOtherHealthInfo());
    }

    private Visit setStatus(Visit visit, VisitStatus status) {
        visit.setStatus(status);
        return visitRepository.save(visit);
    }

    private void fail(Visit visit, String reason) {
        Visit fresh = load(visit.getId());
        fresh.fail(shorten(reason == null ? "Unknown error" : reason, 1000));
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
