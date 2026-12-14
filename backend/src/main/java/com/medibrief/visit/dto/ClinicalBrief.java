package com.medibrief.visit.dto;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Versioned briefing for new visits. Older visits still store their original Markdown. */
public record ClinicalBrief(Problem mainProblem, List<Fact> symptoms, Medications currentMedication,
                            List<ReportGroup> labReports, List<Fact> healthHistory) {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int VERSION = 1;
    private record Stored(int clinicalBriefVersion, ClinicalBrief briefing) {}

    public record Evidence(String ref, String quote) {}
    public record Fact(String label, String value, String source, boolean verify, List<Evidence> evidence) {}
    public record Problem(String title, List<Fact> details, List<Evidence> evidence) {}
    public record Medication(String name, String frequency, String duration, List<Fact> details, String source,
                             List<Evidence> evidence) {}
    public record Medications(List<Medication> items, List<Fact> notes) {}
    public record Result(String test, String current, String range, String flag) {}
    public record ReportGroup(long reportId, String name, String date, List<Result> results,
                              String finding, String warning, String reportType, String labName,
                              String extractionConfidence) {
        public ReportGroup(long reportId, String name, String date, List<Result> results, String finding, String warning) {
            this(reportId, name, date, results, finding, warning, null, null, null);
        }
    }

    public ClinicalBrief withReportEvidence(List<ReportGroup> reports) {
        return new ClinicalBrief(mainProblem, symptoms, currentMedication, List.copyOf(reports), healthHistory);
    }

    public String toStored() {
        try {
            return JSON.writeValueAsString(new Stored(VERSION, this));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not store clinical briefing", e);
        }
    }

    public static ClinicalBrief fromStored(String content) {
        if (content == null || !content.startsWith("{\"clinicalBriefVersion\":")) return null;
        try {
            Stored stored = JSON.readValue(content, Stored.class);
            return stored.clinicalBriefVersion == VERSION ? stored.briefing : null;
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not read saved clinical briefing", e);
        }
    }

    public List<String> verificationMessages() {
        Stream<Fact> medicationFacts = Stream.concat(currentMedication.notes.stream(),
                currentMedication.items.stream().flatMap(m -> m.details.stream()));
        Stream<Fact> allFacts = Stream.of(mainProblem.details.stream(), symptoms.stream(), medicationFacts,
                healthHistory.stream()).flatMap(stream -> stream);
        return Stream.concat(allFacts.filter(Fact::verify).map(f -> join(f.label + ":", f.value)),
                labReports.stream().filter(r -> r.warning != null).map(r -> r.name + ": " + r.warning))
                .distinct().toList();
    }

    /** Supplies the existing section and export formats from the same briefing. */
    public List<VisitSummary.Section> sections() {
        List<String> problem = new ArrayList<>();
        if (mainProblem.title != null) problem.add(join(mainProblem.title, sources(null, mainProblem.evidence)));
        mainProblem.details.forEach(f -> problem.add(factLine(f)));
        List<String> medication = new ArrayList<>();
        currentMedication.items.forEach(m -> {
            medication.add(join(m.name, m.frequency, m.duration, sources(m.source, m.evidence)));
            m.details.forEach(detail -> medication.add(m.name + " · " + factLine(detail)));
        });
        currentMedication.notes.forEach(f -> medication.add(factLine(f)));
        List<String> labs = new ArrayList<>();
        for (ReportGroup report : labReports) {
            labs.add(join(report.name, report.date, report.warning, "[Report #" + report.reportId + "]"));
            report.results.forEach(r -> labs.add(join(r.test, r.current,
                    r.range == null ? null : "(ref: " + r.range + ")", r.flag)));
            if (report.finding != null) labs.add(report.finding.replaceAll("\\R+", " "));
        }
        return List.of(section("Main problem", problem), section("Symptoms", symptoms.stream().map(ClinicalBrief::factLine).toList()),
                section("Current medication", medication), section("Lab reports", labs),
                section("Health history", healthHistory.stream().map(ClinicalBrief::factLine).toList()));
    }

    public static String markdownOf(String content) {
        ClinicalBrief briefing = fromStored(content);
        if (briefing == null) return content;
        return briefing.sections().stream().map(s -> "## " + s.title() + "\n" + s.body())
                .collect(Collectors.joining("\n\n"));
    }

    private static VisitSummary.Section section(String title, List<String> lines) {
        return new VisitSummary.Section(title, lines.isEmpty() ? "Not reported"
                : lines.stream().map(line -> "- " + line).collect(Collectors.joining("\n")));
    }

    private static String factLine(Fact fact) {
        return join(fact.label + ":", fact.value, sources(fact.source, fact.evidence));
    }

    private static String sources(String source, List<Evidence> evidence) {
        if (evidence == null || evidence.isEmpty()) return source == null ? null : "[" + source + "]";
        return evidence.stream().map(Evidence::ref).distinct().map(ref -> {
            if (ref.startsWith("answer:")) return "[Answer " + ref.substring(7) + "]";
            if (ref.startsWith("report:")) return "[Report #" + ref.substring(7) + "]";
            return "profile".equals(ref) ? "[Patient profile]" : "[Patient description]";
        }).collect(Collectors.joining(" "));
    }

    private static String join(String... values) {
        return Arrays.stream(values).filter(Objects::nonNull).collect(Collectors.joining(" "));
    }
}
