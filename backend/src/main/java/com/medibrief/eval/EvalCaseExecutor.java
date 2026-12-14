package com.medibrief.eval;

import com.medibrief.visit.dto.ClinicalBrief;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.medibrief.agentlog.AgentLog;
import com.medibrief.agentlog.AgentLogService;
import com.medibrief.auth.AuthService;
import com.medibrief.auth.dto.RegisterPatientRequest;
import com.medibrief.caselog.CaseEntry;
import com.medibrief.caselog.CaseEntryType;
import com.medibrief.caselog.CaseLogService;
import com.medibrief.config.AiProperties;
import com.medibrief.eval.EvalCase.ExpectedFact;
import com.medibrief.eval.EvalCase.ReportSpec;
import com.medibrief.eval.EvalCase.ScriptedAnswer;
import com.medibrief.eval.EvalScorer.LabCheck;
import com.medibrief.report.ExtractionStatus;
import com.medibrief.report.Report;
import com.medibrief.report.ReportRepository;
import com.medibrief.report.extraction.ReportExtraction;
import com.medibrief.report.extraction.ReportExtractionService;
import com.medibrief.seed.SyntheticReportImages;
import com.medibrief.seed.SyntheticReportImages.LabRow;
import com.medibrief.storage.StorageService;
import com.medibrief.visit.Visit;
import com.medibrief.visit.VisitOrchestrator;
import com.medibrief.visit.VisitRepository;
import com.medibrief.visit.VisitStatus;

/**
 * Runs ONE evaluation case through the real pipeline (vision extraction, Summary,
 * Follow-up and Formatter agents, verifier) and measures the result.
 *
 * The only thing replaced is the patient: their description is typed, and their
 * answers to follow-up questions come from the case's scripted answers.
 */
@Component
@Profile("eval")
public class EvalCaseExecutor {

    private static final Logger log = LoggerFactory.getLogger(EvalCaseExecutor.class);
    private static final int MAX_LOOP_TURNS = 15; // safety net; the backend limit is lower

    /** The result row plus a markdown page for manual review. */
    public record Outcome(EvalResult result, String review, boolean aiQuotaExhausted) {
    }

    private record QaTurn(String question, String answer, boolean matched, boolean repeat) {
    }

    private final AuthService authService;
    private final StorageService storage;
    private final ReportRepository reportRepository;
    private final ReportExtractionService extractionService;
    private final VisitRepository visitRepository;
    private final VisitOrchestrator orchestrator;
    private final CaseLogService caseLog;
    private final AgentLogService agentLogs;
    private final ObjectMapper objectMapper;
    private final int maxQuestions;

    public EvalCaseExecutor(AuthService authService, StorageService storage, ReportRepository reportRepository,
                            ReportExtractionService extractionService, VisitRepository visitRepository,
                            VisitOrchestrator orchestrator, CaseLogService caseLog, AgentLogService agentLogs,
                            ObjectMapper objectMapper, AiProperties ai) {
        this.authService = authService;
        this.storage = storage;
        this.reportRepository = reportRepository;
        this.extractionService = extractionService;
        this.visitRepository = visitRepository;
        this.orchestrator = orchestrator;
        this.caseLog = caseLog;
        this.agentLogs = agentLogs;
        this.objectMapper = objectMapper;
        this.maxQuestions = ai.agents().followUp().maxQuestions();
    }

    public Outcome run(EvalCase c, Long doctorId) throws Exception {
        long start = System.currentTimeMillis();
        Long patientId = createPatient(c);

        // 1. Draw each report, store it, and let the real vision model read it.
        List<Long> reportIds = new ArrayList<>();
        boolean quotaHit = false;
        for (int i = 0; i < c.reports().size(); i++) {
            ReportSpec spec = c.reports().get(i);
            Report report = reportRepository.save(new Report(patientId, c.id() + "-report-" + (i + 1) + ".png",
                    "image/png", storage.store("reports", patientId, drawReport(spec, c.patient().name()), "png")));
            extractionService.extract(report.getId()); // synchronous here (the app runs it in the background)
            report = reportRepository.findById(report.getId()).orElseThrow();
            reportIds.add(report.getId());
            if (report.getExtractionStatus() != ExtractionStatus.DONE && isQuotaMessage(report.getExtractionError())) {
                quotaHit = true;
            }
        }

        // 2. Run the visit exactly like the app does, answering from the script.
        Visit visit = visitRepository.save(new Visit(patientId, doctorId, maxQuestions, reportIds));
        if (!quotaHit) {
            orchestrator.startIntake(visit.getId(), null, null, c.transcript());
        }
        for (int turn = 0; turn < MAX_LOOP_TURNS && !quotaHit; turn++) {
            visit = visitRepository.findById(visit.getId()).orElseThrow();
            String question = pendingQuestion(visit);
            if (question == null) {
                break;
            }
            ScriptedAnswer scripted = EvalScorer.pickAnswer(question, c.answers());
            orchestrator.submitAnswer(visit.getId(), scripted != null ? scripted.answer() : c.defaultAnswer());
        }
        visit = visitRepository.findById(visit.getId()).orElseThrow();
        if (visit.getStatus() == VisitStatus.REVIEW) {
            // The scripted patient checks the review page and submits without changes.
            orchestrator.submitReview(visit.getId(), null, java.util.Map.of());
            visit = visitRepository.findById(visit.getId()).orElseThrow();
        }
        if (visit.getStatus() == VisitStatus.FAILED && isQuotaMessage(visit.getFailureReason())) {
            quotaHit = true;
        }

        // 3. Score it (from what is stored in the database).
        return score(c, visit.getId(), (System.currentTimeMillis() - start) / 1000.0, quotaHit);
    }

    /**
     * Measures a finished case using ONLY what is stored: the report extractions, the
     * case log and the agent log. Used after a run, and to RE-SCORE earlier runs after
     * a change to the scoring rules, without calling the AI again.
     */
    public Outcome score(EvalCase c, Long visitId, double latencySeconds, boolean quotaHit) throws Exception {
        Visit visit = visitRepository.findById(visitId).orElseThrow();
        List<Long> reportIds = visit.getReportIds().stream().sorted().toList(); // created in case order

        List<LabCheck> labChecks = new ArrayList<>();
        List<String> medicationLines = new ArrayList<>();
        int medsExpected = 0;
        int medsFound = 0;
        for (int i = 0; i < c.reports().size() && i < reportIds.size(); i++) {
            ReportSpec spec = c.reports().get(i);
            Report report = reportRepository.findById(reportIds.get(i)).orElseThrow();
            ReportExtraction extraction = report.getExtractionStatus() == ExtractionStatus.DONE
                    ? objectMapper.readValue(report.getExtractedJson(), ReportExtraction.class)
                    : null;
            if (spec.isLab()) {
                for (List<String> row : spec.rows()) {
                    labChecks.add(EvalScorer.checkLabValue(row.get(0), row.get(1),
                            extraction == null ? null : extraction.findings()));
                }
            } else {
                for (String med : spec.expectedMedications()) {
                    medsExpected++;
                    boolean found = extraction != null && EvalScorer.medicationFound(med, extraction.medications());
                    medsFound += found ? 1 : 0;
                    medicationLines.add((found ? "✓ " : "✗ ") + med);
                }
            }
        }

        // Questions and answers, read back from the append-only case log.
        List<QaTurn> turns = new ArrayList<>();
        List<String> askedSoFar = new ArrayList<>();
        String pending = null;
        for (CaseEntry e : caseLog.getEntries(visitId)) {
            if (e.getType().isQuestion()) {
                pending = e.getContent();
            } else if (e.getType() == CaseEntryType.ANSWER && pending != null) {
                boolean matched = EvalScorer.pickAnswer(pending, c.answers()) != null;
                turns.add(new QaTurn(pending, e.getContent(), matched, EvalScorer.isRepeat(pending, askedSoFar)));
                askedSoFar.add(pending);
                pending = null;
            }
        }

        String finalSummary = caseLog.getLatest(visitId, CaseEntryType.FINAL_SUMMARY)
                .map(CaseEntry::getContent).map(ClinicalBrief::markdownOf).orElse(null);
        List<ExpectedFact> missing = EvalScorer.missingFacts(finalSummary, c.expectedFacts());
        int warnings = visit.getWarnings() == null || visit.getWarnings().isBlank()
                ? 0 : visit.getWarnings().split("\n").length;
        List<AgentLog> logs = new ArrayList<>(agentLogs.forVisit(visitId));
        reportIds.forEach(id -> logs.addAll(agentLogs.forReport(id)));

        String status = visit.getStatus() == VisitStatus.READY ? "OK" : "FAILED";
        String error = quotaHit && visit.getStatus() != VisitStatus.READY
                ? "AI quota reached" : visit.getFailureReason();
        EvalResult result = new EvalResult(c.id(), c.description(), status, error, visitId,
                c.expectedCategory(), visit.getComplaintCategory(),
                c.expectedCategory().equals(visit.getComplaintCategory()),
                labChecks.size(), (int) labChecks.stream().filter(LabCheck::correct).count(),
                (int) labChecks.stream().filter(LabCheck::flagInValue).count(),
                medsExpected, medsFound,
                visit.getQuestionsAsked(),
                (int) turns.stream().filter(QaTurn::repeat).count(),
                (int) turns.stream().filter(t -> !t.matched()).count(),
                c.expectedFacts().size(), c.expectedFacts().size() - missing.size(),
                warnings, logs.size(), (int) logs.stream().filter(l -> !l.isSuccess()).count(),
                latencySeconds);

        log.info("Case {} -> {} | questions {} | facts {}/{} | labs {}/{}", c.id(), status,
                result.questionsAsked(), result.factsPresent(), result.factsExpected(),
                result.labValuesCorrect(), result.labValuesExpected());
        String review = reviewPage(c, result, visit, labChecks, medicationLines, turns, finalSummary, missing, logs);
        return new Outcome(result, review, quotaHit);
    }

    // ---- helpers ----

    private Long createPatient(EvalCase c) {
        // A fresh, clearly fake patient for every run (phone numbers starting with 7000).
        String phone = "7000" + String.format("%06d", ThreadLocalRandom.current().nextInt(1_000_000));
        return authService.registerPatient(new RegisterPatientRequest(phone, "eval-password",
                c.patient().name(), c.patient().age(), c.patient().gender(), c.patient().knownConditions())).userId();
    }

    private static byte[] drawReport(ReportSpec spec, String patientName) {
        if (spec.isLab()) {
            List<LabRow> rows = spec.rows().stream()
                    .map(r -> new LabRow(r.get(0), r.get(1), r.get(2), r.get(3), r.get(4)))
                    .toList();
            return SyntheticReportImages.labReport(spec.source(), patientName, spec.date(), spec.title(), rows);
        }
        return SyntheticReportImages.prescription(spec.source(), patientName, spec.date(), spec.lines());
    }

    private String pendingQuestion(Visit visit) {
        if (visit.getStatus() != VisitStatus.FOLLOW_UP) {
            return null;
        }
        List<CaseEntry> entries = caseLog.getEntries(visit.getId());
        CaseEntry last = entries.isEmpty() ? null : entries.get(entries.size() - 1);
        return last != null && last.getType().isQuestion() ? last.getContent() : null;
    }

    private static boolean isQuotaMessage(String message) {
        return message != null && (message.contains("daily limit") || message.contains("usage limit"));
    }

    private static String reviewPage(EvalCase c, EvalResult r, Visit visit, List<LabCheck> labChecks,
                                     List<String> medicationLines, List<QaTurn> turns, String finalSummary,
                                     List<ExpectedFact> missing, List<AgentLog> logs) {
        StringBuilder md = new StringBuilder();
        md.append("# ").append(c.id()).append(": ").append(c.description()).append("\n\n");
        md.append("Status: **").append(r.status()).append("**");
        if (r.error() != null) {
            md.append(" (").append(r.error()).append(")");
        }
        md.append(" · visit #").append(visit.getId())
                .append(" · category: ").append(r.chosenCategory()).append(" (expected ").append(r.expectedCategory()).append(")")
                .append(String.format(" · %.1f s%n%n", r.totalLatencySeconds()));

        md.append("## Patient's words\n\n> ").append(c.transcript()).append("\n\n");

        md.append("## Report extraction\n\n| Test | Expected | Extracted | OK |\n|---|---|---|---|\n");
        for (LabCheck l : labChecks) {
            md.append("| ").append(l.test()).append(" | ").append(l.expectedValue()).append(" | ")
                    .append(l.extractedTest() == null ? "(not found)" : l.extractedTest() + ": " + l.extractedValue())
                    .append(" | ").append(l.flagInValue() ? "✓ (flag written inside the value)" : l.correct() ? "✓" : "✗")
                    .append(" |\n");
        }
        medicationLines.forEach(m -> md.append("\nMedication ").append(m));
        md.append("\n\n## Follow-up questions\n\n");
        if (turns.isEmpty()) {
            md.append("(none)\n");
        }
        for (int i = 0; i < turns.size(); i++) {
            QaTurn t = turns.get(i);
            md.append(i + 1).append(". **Q:** ").append(t.question());
            if (t.repeat()) {
                md.append("  ⚠ *possible repeat*");
            }
            if (!t.matched()) {
                md.append("  ⚠ *no scripted answer: review relevance*");
            }
            md.append("\n   **A:** ").append(t.answer()).append("\n");
        }

        md.append("\n## Final summary\n\n").append(finalSummary == null ? "(none)" : finalSummary).append("\n\n");
        md.append("## Expected facts: ").append(r.factsPresent()).append("/").append(r.factsExpected()).append("\n\n");
        for (ExpectedFact f : c.expectedFacts()) {
            md.append(missing.contains(f) ? "- ✗ " : "- ✓ ").append(f.fact()).append("\n");
        }
        md.append("\n## Verifier warnings: ").append(r.verifierWarnings()).append("\n\n");
        if (visit.getWarnings() != null) {
            visit.getWarnings().lines().forEach(w -> md.append("- ").append(w).append("\n"));
        }
        md.append("\n## AI trace\n\n| Agent | OK | Time (s) | Why |\n|---|---|---|---|\n");
        for (AgentLog l : logs) {
            md.append("| ").append(l.getAgentName()).append(" | ").append(l.isSuccess() ? "✓" : "✗").append(" | ")
                    .append(String.format("%.1f", (l.getLatencyMs() == null ? 0 : l.getLatencyMs()) / 1000.0))
                    .append(" | ").append(l.getReasoning() == null ? "" : l.getReasoning().replace("|", "/").replace("\n", " "))
                    .append(" |\n");
        }
        return md.toString();
    }
}
