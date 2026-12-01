package com.medibrief.eval;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.medibrief.auth.AuthService;
import com.medibrief.auth.dto.RegisterDoctorRequest;
import com.medibrief.user.UserRepository;

/**
 * Evaluation runner: starts with the "eval" profile, runs every case in eval/cases,
 * writes eval/results.csv, eval/results-summary.md and eval/output/<case>.md, then exits.
 *
 * Results are also kept in eval/results.json so a run can RESUME: cases that already
 * finished OK are skipped (useful with a free AI tier that has a daily limit).
 *
 * Run from the backend folder:
 *   ./mvnw spring-boot:run -Dspring-boot.run.profiles=eval
 *   ./mvnw spring-boot:run -Dspring-boot.run.profiles=eval -Dspring-boot.run.arguments=--app.eval.cases=fever-01,cough-01
 */
@Component
@Profile("eval")
public class EvalRunner implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(EvalRunner.class);
    private static final String EVAL_DOCTOR = "eval.doctor@medibrief.test";

    private final EvalCaseExecutor executor;
    private final AuthService authService;
    private final UserRepository userRepository;
    private final ObjectMapper objectMapper;
    private final ConfigurableApplicationContext context;
    private final Path evalDir;
    private final Set<String> onlyCases;
    private final boolean rerun;
    private final boolean rescoreOnly;
    private final int pauseSeconds;
    private final String chatModel;
    private final String visionModel;

    public EvalRunner(EvalCaseExecutor executor, AuthService authService, UserRepository userRepository,
                      ObjectMapper objectMapper, ConfigurableApplicationContext context,
                      @Value("${app.eval.dir}") String evalDir,
                      @Value("${app.eval.cases:}") String onlyCases,
                      @Value("${app.eval.rerun:false}") boolean rerun,
                      @Value("${app.eval.rescore-only:false}") boolean rescoreOnly,
                      @Value("${app.eval.pause-between-cases-seconds:5}") int pauseSeconds,
                      @Value("${app.ai.chat-model}") String chatModel,
                      @Value("${app.ai.vision-model}") String visionModel) {
        this.executor = executor;
        this.authService = authService;
        this.userRepository = userRepository;
        this.objectMapper = objectMapper.copy().enable(SerializationFeature.INDENT_OUTPUT);
        this.context = context;
        this.evalDir = Path.of(evalDir).toAbsolutePath().normalize();
        this.onlyCases = Arrays.stream(onlyCases.split(",")).map(String::trim).filter(s -> !s.isEmpty())
                .collect(Collectors.toSet());
        this.rerun = rerun;
        this.rescoreOnly = rescoreOnly;
        this.pauseSeconds = pauseSeconds;
        this.chatModel = chatModel;
        this.visionModel = visionModel;
    }

    @Override
    public void run(String... args) throws Exception {
        int exitCode = 0;
        try {
            runAll();
        } catch (Exception e) {
            log.error("Evaluation run failed", e);
            exitCode = 1;
        }
        int code = exitCode;
        System.exit(SpringApplication.exit(context, () -> code));
    }

    private void runAll() throws Exception {
        List<EvalCase> cases = loadCases();
        Map<String, EvalResult> results = loadPreviousResults();
        Long doctorId = evalDoctorId();
        Files.createDirectories(evalDir.resolve("output"));
        log.info("Evaluating {} case(s) with chat model {} and vision model {}", cases.size(), chatModel, visionModel);

        if (rescoreOnly) {
            rescore(cases, results);
            return;
        }
        for (EvalCase c : cases) {
            EvalResult previous = results.get(c.id());
            if (!rerun && previous != null && previous.ok()) {
                log.info("Skipping {}: already done (use --app.eval.rerun=true to run again)", c.id());
                continue;
            }
            log.info("=== Running case {} ===", c.id());
            EvalCaseExecutor.Outcome outcome;
            try {
                outcome = executor.run(c, doctorId);
            } catch (Exception e) {
                log.error("Case {} crashed", c.id(), e);
                results.put(c.id(), errorResult(c, e));
                saveAll(cases, results);
                continue;
            }
            results.put(c.id(), outcome.result());
            Files.writeString(evalDir.resolve("output").resolve(c.id() + ".md"), outcome.review(), StandardCharsets.UTF_8);
            saveAll(cases, results);

            if (outcome.aiQuotaExhausted()) {
                log.warn("The AI service quota is used up. Stopping now; run again later to continue "
                        + "(finished cases are kept and skipped).");
                break;
            }
            Thread.sleep(pauseSeconds * 1000L); // be gentle with rate limits
        }
        log.info("Results written to {}", evalDir.resolve("results.csv"));
    }

    /**
     * Re-applies the (possibly updated) scoring rules to cases that already ran, using the
     * stored extractions and case logs. No AI calls are made.
     */
    private void rescore(List<EvalCase> cases, Map<String, EvalResult> results) throws Exception {
        for (EvalCase c : cases) {
            EvalResult previous = results.get(c.id());
            if (previous == null || previous.visitId() == null) {
                continue;
            }
            EvalCaseExecutor.Outcome outcome = executor.score(c, previous.visitId(),
                    previous.totalLatencySeconds(), false);
            results.put(c.id(), outcome.result());
            Files.writeString(evalDir.resolve("output").resolve(c.id() + ".md"), outcome.review(), StandardCharsets.UTF_8);
        }
        saveAll(cases, results);
        log.info("Re-scored {} case(s) without calling the AI", results.size());
    }

    // ---- files ----

    private List<EvalCase> loadCases() throws IOException {
        try (Stream<Path> files = Files.list(evalDir.resolve("cases"))) {
            List<EvalCase> all = new ArrayList<>();
            for (Path f : files.filter(p -> p.toString().endsWith(".json")).sorted().toList()) {
                all.add(objectMapper.readValue(f.toFile(), EvalCase.class));
            }
            return onlyCases.isEmpty() ? all : all.stream().filter(c -> onlyCases.contains(c.id())).toList();
        }
    }

    private Map<String, EvalResult> loadPreviousResults() throws IOException {
        Path json = evalDir.resolve("results.json");
        Map<String, EvalResult> map = new LinkedHashMap<>();
        if (Files.exists(json)) {
            List<EvalResult> list = objectMapper.readValue(json.toFile(), new TypeReference<List<EvalResult>>() { });
            list.forEach(r -> map.put(r.caseId(), r));
        }
        return map;
    }

    /** Rewrites results.json, results.csv and results-summary.md (all cases, in file order). */
    private void saveAll(List<EvalCase> runCases, Map<String, EvalResult> results) throws IOException {
        List<EvalResult> ordered = results.values().stream()
                .sorted((a, b) -> a.caseId().compareTo(b.caseId())).toList();
        objectMapper.writeValue(evalDir.resolve("results.json").toFile(), ordered);

        StringBuilder csv = new StringBuilder(EvalResult.CSV_HEADER).append('\n');
        ordered.forEach(r -> csv.append(r.toCsvRow()).append('\n'));
        Files.writeString(evalDir.resolve("results.csv"), csv.toString(), StandardCharsets.UTF_8);
        Files.writeString(evalDir.resolve("results-summary.md"),
                summary(ordered, Math.max(runCases.size(), ordered.size())), StandardCharsets.UTF_8);
    }

    private String summary(List<EvalResult> all, int totalCases) {
        List<EvalResult> ok = all.stream().filter(EvalResult::ok).toList();
        StringBuilder md = new StringBuilder("# Evaluation results (generated)\n\n");
        md.append("Generated ").append(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")))
                .append(" · chat model `").append(chatModel).append("` · vision model `").append(visionModel).append("`\n\n");
        md.append("Cases completed: **").append(ok.size()).append(" of ").append(totalCases).append("**");
        if (ok.size() < totalCases) {
            md.append(" (the rest failed or have not run yet; see results.csv). Metrics below use completed cases,"
                    + " except extraction, which uses every report that was read");
        }
        md.append("\n\n| Metric | Result |\n|---|---|\n");
        md.append("| Lab-value extraction accuracy | ").append(ratio(all, EvalResult::labValuesCorrect, EvalResult::labValuesExpected)).append(" |\n");
        md.append("| …of which the H/L flag was written inside the value | ")
                .append(sum(all, EvalResult::labValuesWithFlagInValue)).append(" |\n");
        md.append("| Prescription medicines detected | ").append(ratio(all, EvalResult::medicationsFound, EvalResult::medicationsExpected)).append(" |\n");
        md.append("| Correct question bank chosen | ").append(ok.stream().filter(EvalResult::categoryCorrect).count())
                .append(" / ").append(ok.size()).append(" |\n");
        md.append("| Expected facts in final summary | ").append(ratio(ok, EvalResult::factsPresent, EvalResult::factsExpected)).append(" |\n");
        md.append("| Follow-up questions per case (average) | ").append(avg(ok, EvalResult::questionsAsked)).append(" |\n");
        md.append("| Questions flagged as possible repeats | ").append(sum(ok, EvalResult::repeatedQuestions)).append(" |\n");
        md.append("| Questions with no scripted answer (review relevance) | ").append(sum(ok, EvalResult::unmatchedQuestions)).append(" |\n");
        md.append("| Verifier warnings per case (average) | ").append(avg(ok, EvalResult::verifierWarnings)).append(" |\n");
        md.append("| LLM calls per case (average) | ").append(avg(ok, EvalResult::llmCalls)).append(" |\n");
        md.append(String.format(Locale.ROOT, "| Total time per case (average) | %.1f s |%n",
                ok.stream().mapToDouble(EvalResult::totalLatencySeconds).average().orElse(0)));
        md.append("\n## Per case\n\n| Case | Status | Category | Labs | Facts | Questions | Repeats | Unmatched | Warnings | Time (s) |\n")
                .append("|---|---|---|---|---|---|---|---|---|---|\n");
        for (EvalResult r : all) {
            md.append(String.format(Locale.ROOT, "| [%s](output/%s.md) | %s | %s%s | %d/%d | %d/%d | %d | %d | %d | %d | %.0f |%n",
                    r.caseId(), r.caseId(), r.status(), r.chosenCategory(), r.categoryCorrect() ? "" : " ✗",
                    r.labValuesCorrect(), r.labValuesExpected(), r.factsPresent(), r.factsExpected(),
                    r.questionsAsked(), r.repeatedQuestions(), r.unmatchedQuestions(), r.verifierWarnings(),
                    r.totalLatencySeconds()));
        }
        return md.toString();
    }

    private static String ratio(List<EvalResult> rs, ToIntFunction<EvalResult> part, ToIntFunction<EvalResult> whole) {
        int p = sum(rs, part);
        int w = sum(rs, whole);
        return w == 0 ? "n/a" : String.format(Locale.ROOT, "%d / %d (%.1f%%)", p, w, 100.0 * p / w);
    }

    private static int sum(List<EvalResult> rs, ToIntFunction<EvalResult> f) {
        return rs.stream().mapToInt(f).sum();
    }

    private static String avg(List<EvalResult> rs, ToIntFunction<EvalResult> f) {
        return String.format(Locale.ROOT, "%.1f", rs.stream().mapToInt(f).average().orElse(0));
    }

    private static EvalResult errorResult(EvalCase c, Exception e) {
        return new EvalResult(c.id(), c.description(), "ERROR", e.getMessage(), null, c.expectedCategory(), null,
                false, 0, 0, 0, 0, 0, 0, 0, 0, c.expectedFacts().size(), 0, 0, 0, 0, 0);
    }

    private Long evalDoctorId() {
        return userRepository.findByEmail(EVAL_DOCTOR)
                .map(u -> u.getId())
                .orElseGet(() -> authService.registerDoctor(new RegisterDoctorRequest(EVAL_DOCTOR, "eval-password",
                        "Dr. Eval", "General Medicine", "Evaluation Hospital")).userId());
    }
}
