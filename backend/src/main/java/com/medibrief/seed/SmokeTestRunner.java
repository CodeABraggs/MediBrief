package com.medibrief.seed;

import java.util.List;

import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import com.medibrief.agentlog.AgentLog;
import com.medibrief.agentlog.AgentLogService;
import com.medibrief.caselog.CaseEntry;
import com.medibrief.caselog.CaseEntryType;
import com.medibrief.caselog.CaseLogService;
import com.medibrief.config.AiProperties;
import com.medibrief.report.Report;
import com.medibrief.report.ReportRepository;
import com.medibrief.report.extraction.ReportExtractionService;
import com.medibrief.seed.SyntheticReportImages.LabRow;
import com.medibrief.storage.FileTypeDetector;
import com.medibrief.storage.StorageService;
import com.medibrief.user.User;
import com.medibrief.user.UserRepository;
import com.medibrief.visit.Visit;
import com.medibrief.visit.VisitOrchestrator;
import com.medibrief.visit.VisitRepository;
import com.medibrief.visit.VisitStatus;

/**
 * Manual smoke test with the REAL AI keys (dev profile only). Runs one full synthetic visit:
 *
 *   voice (resources/smoke/sample-voice.wav) -> Groq Whisper -> transcript
 *   a drawn lab report -> Gemini vision -> extraction
 *   Summary Agent -> Follow-up loop (scripted answers) -> Formatter Agent -> verifier
 *
 * then prints the final summary and every AI call (provider, model, tokens) and exits.
 * The visit is assigned to the demo doctor Dr. Mehta, so it can also be opened on the
 * doctor website afterwards. Run from the backend folder:
 *
 *   ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev,smoke
 */
@Component
@Profile("smoke")
public class SmokeTestRunner implements CommandLineRunner {

    private static final List<String> ANSWERS = List.of(
            "Yes, mostly at night.", "No cough or cold.", "No burning when I pass urine.", "No rash.",
            "I am not allergic to anything.", "I don't know.");

    private final UserRepository users;
    private final StorageService storage;
    private final ReportRepository reports;
    private final ReportExtractionService extraction;
    private final VisitRepository visits;
    private final VisitOrchestrator orchestrator;
    private final CaseLogService caseLog;
    private final AgentLogService agentLogs;
    private final AiProperties ai;
    private final ConfigurableApplicationContext context;

    public SmokeTestRunner(UserRepository users, StorageService storage, ReportRepository reports,
                           ReportExtractionService extraction, VisitRepository visits, VisitOrchestrator orchestrator,
                           CaseLogService caseLog, AgentLogService agentLogs, AiProperties ai,
                           ConfigurableApplicationContext context) {
        this.users = users;
        this.storage = storage;
        this.reports = reports;
        this.extraction = extraction;
        this.visits = visits;
        this.orchestrator = orchestrator;
        this.caseLog = caseLog;
        this.agentLogs = agentLogs;
        this.ai = ai;
        this.context = context;
    }

    @Override
    public void run(String... args) throws Exception {
        boolean ok;
        try {
            ok = runVisit();
        } catch (Exception e) {
            System.out.println("\nSMOKE TEST CRASHED: " + e);
            ok = false;
        }
        boolean passed = ok;
        System.exit(SpringApplication.exit(context, () -> passed ? 0 : 1));
    }

    private boolean runVisit() throws Exception {
        // The demo users are created by DevDataSeeder (dev profile).
        User patient = users.findByPhone("9000000002").orElseThrow(() ->
                new IllegalStateException("Demo patient 9000000002 not found: run with the dev profile"));
        User doctor = users.findByEmail("dr.mehta@medibrief.test").orElseThrow();
        say("Patient: " + patient.getFullName() + " | Doctor: " + doctor.getFullName());

        // 1. A synthetic lab report, read by the vision model (synchronously here).
        byte[] png = SyntheticReportImages.labReport("Smoke Test Labs", patient.getFullName(), "20-11-2026",
                "Complete Blood Count", List.of(
                        new LabRow("Haemoglobin", "11.2", "g/dL", "12.0 - 15.0", "L"),
                        new LabRow("Total WBC Count", "12400", "cells/cu mm", "4000 - 11000", "H"),
                        new LabRow("Platelet Count", "2.3", "lakh/cu mm", "1.5 - 4.5", "")));
        Report report = reports.save(new Report(patient.getId(), "smoke-cbc.png", "image/png",
                storage.store("reports", patient.getId(), png, "png")));
        say("\n[1/4] Reading the lab report with " + agent(ai.agents().reportExtraction()) + " ...");
        extraction.extract(report.getId());
        report = reports.findById(report.getId()).orElseThrow();
        say(report.getExtractedText() != null ? report.getExtractedText() : "FAILED: " + report.getExtractionError());

        // 2. Voice -> transcript -> summary -> first question.
        byte[] wav = new ClassPathResource("smoke/sample-voice.wav").getContentAsByteArray();
        Visit visit = visits.save(new Visit(patient.getId(), doctor.getId(), ai.agents().followUp().maxQuestions(),
                List.of(report.getId())));
        say("\n[2/4] Transcribing the voice note with " + agent(ai.agents().transcription())
                + ", then summarising with " + agent(ai.agents().summary()) + " ...");
        orchestrator.startIntake(visit.getId(), wav, FileTypeDetector.detectAudio(wav), null);
        caseLog.getLatest(visit.getId(), CaseEntryType.TRANSCRIPT).ifPresent(t -> say("Transcript: " + t.getContent()));

        // 3. The follow-up loop, answered from a script.
        say("\n[3/4] Follow-up questions with " + agent(ai.agents().followUp()) + ":");
        for (int i = 0; i < 12; i++) {
            visit = visits.findById(visit.getId()).orElseThrow();
            String question = pendingQuestion(visit);
            if (question == null) {
                break;
            }
            String answer = ANSWERS.get(i % ANSWERS.size());
            say("  Q: " + question + "\n  A: " + answer);
            orchestrator.submitAnswer(visit.getId(), answer);
        }

        // 4. The patient submits the review page unchanged; Summary Agent pass 2, then the formatter.
        visit = visits.findById(visit.getId()).orElseThrow();
        if (visit.getStatus() == VisitStatus.REVIEW) {
            say("\n[4/4] Review submitted. Completing the summary with " + agent(ai.agents().summary())
                    + ", then formatting with " + agent(ai.agents().formatter()) + " ...");
            orchestrator.submitReview(visit.getId(), null, java.util.Map.of());
            visit = visits.findById(visit.getId()).orElseThrow();
        }
        say("\nFinal summary:\n");
        say(caseLog.getLatest(visit.getId(), CaseEntryType.FINAL_SUMMARY).map(CaseEntry::getContent).orElse("(none)"));
        say("\nVerifier warnings: " + (visit.getWarnings() == null ? "none" : "\n" + visit.getWarnings()));

        say("\nAI calls:");
        say(String.format("  %-16s %-8s %-28s %8s %8s  %s", "agent", "provider", "model", "tokens", "seconds", "ok"));
        List<AgentLog> calls = new java.util.ArrayList<>(agentLogs.forReport(report.getId()));
        calls.addAll(agentLogs.forVisit(visit.getId()));
        for (AgentLog l : calls) {
            say(String.format("  %-16s %-8s %-28s %8s %8.1f  %s", l.getAgentName(), l.getProvider(), l.getModel(),
                    l.getTotalTokens() == null ? "-" : l.getTotalTokens(),
                    (l.getLatencyMs() == null ? 0 : l.getLatencyMs()) / 1000.0, l.isSuccess() ? "yes" : "NO"));
        }

        boolean passed = visit.getStatus() == VisitStatus.READY;
        say(passed
                ? "\nSMOKE TEST PASSED. Visit #" + visit.getId() + " is READY: log in to the doctor website as "
                        + "dr.mehta@medibrief.test to see it."
                : "\nSMOKE TEST FAILED. Visit status " + visit.getStatus() + ": " + visit.getFailureReason());
        return passed;
    }

    private String pendingQuestion(Visit visit) {
        if (visit.getStatus() != VisitStatus.FOLLOW_UP) {
            return null;
        }
        List<CaseEntry> entries = caseLog.getEntries(visit.getId());
        CaseEntry last = entries.isEmpty() ? null : entries.get(entries.size() - 1);
        return last != null && last.getType().isQuestion() ? last.getContent() : null;
    }

    private static String agent(AiProperties.Agent a) {
        return a.provider() + " / " + a.model();
    }

    private static void say(String text) {
        System.out.println(text);
    }
}
