package com.medibrief.visit;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

import com.medibrief.visit.dto.ClinicalBrief.ReportGroup;
import com.medibrief.visit.dto.ClinicalBrief.Result;

/** Builds display rows from the report extractions captured in the visit's case log. */
final class BriefReportEvidence {
    private static final Pattern HEADER = Pattern.compile("^Report #(\\d+) \\(file: (.*)\\)$");
    private static final Pattern UNAVAILABLE = Pattern.compile(
            "^This report could not be read automatically \\(status: (PENDING|FAILED)\\)\\.");
    private static final Pattern RESULT_ROW = Pattern.compile("^[-*•]\\h+(.+?):\\h*(.*)$");
    private static final Pattern REFERENCE = Pattern.compile(
            "^(.*?)\\h+\\((?:ref|reference(?: range)?):\\h*(.*)\\)(\\h+\\[[^\\]]+\\])?$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern RESULT_FLAG = Pattern.compile(
            "\\h+\\[(HIGH|LOW|ABNORMAL|H|L|↑|↓)\\]$", Pattern.CASE_INSENSITIVE);
    private static final Pattern MISSING_VALUE = Pattern.compile("(?i)^null(?:\\h.*)?$");
    private static final String NOTES = "Other notes:";
    private static final String CONFIDENCE = "Extraction confidence:";

    private BriefReportEvidence() {}

    static List<ReportGroup> from(List<String> snapshots) {
        var reports = new LinkedHashMap<Long, ReportGroup>();
        for (String snapshot : snapshots) {
            if (snapshot != null) parse(snapshot).ifPresent(report -> reports.put(report.reportId(), report));
        }
        return reports.values().stream()
                .filter(report -> !"PRESCRIPTION".equals(report.reportType()) && !"MEDICINE".equals(report.reportType()))
                .toList();
    }

    private static Optional<ReportGroup> parse(String snapshot) {
        List<String> lines = snapshot.strip().lines().map(String::strip).toList();
        if (lines.isEmpty()) return Optional.empty();
        var header = HEADER.matcher(lines.getFirst());
        if (!header.matches()) return Optional.empty();

        long id;
        try {
            id = Long.parseLong(header.group(1));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
        String name = Objects.requireNonNullElse(present(header.group(2)), "Report #" + id);
        int confidenceLine = lines.getLast().startsWith(CONFIDENCE) ? lines.size() - 1 : lines.size();
        List<String> extraction = lines.subList(1, confidenceLine);
        var unavailable = UNAVAILABLE.matcher(extraction.stream().filter(line -> !line.isBlank()).findFirst().orElse(""));
        if (unavailable.find()) {
            String warning = "PENDING".equals(unavailable.group(1))
                    ? "Extraction was still pending. Review the original document."
                    : "Extraction failed. Review the original document.";
            return Optional.of(new ReportGroup(id, name, null, List.of(), null, warning, null, null, null));
        }

        List<String> metadata = extraction.stream().takeWhile(line -> !startsSection(line)).toList();
        String type = upper(field(metadata, "Report type:"));
        String confidence = confidenceLine < lines.size() ? upper(present(lines.getLast().substring(CONFIDENCE.length()))) : null;
        Findings findings = findings(extraction);
        String note = notes(extraction);
        String warning = warning(confidence, findings, note);
        return Optional.of(new ReportGroup(id, name, field(metadata, "Report date:"), findings.results(), note,
                warning, type, field(metadata, "Lab / hospital:"), confidence));
    }

    private static Findings findings(List<String> lines) {
        int start = lines.indexOf("Findings:") + 1;
        if (start == 0) return new Findings(List.of(), false);
        List<Result> results = new ArrayList<>();
        boolean incomplete = false;
        for (int index = start; index < lines.size() && !startsSection(lines.get(index)); index++) {
            String line = lines.get(index);
            if (line.isBlank()) continue;
            var row = RESULT_ROW.matcher(line);
            Result result = row.matches() ? result(row.group(1), row.group(2)) : null;
            if (result == null) incomplete = true;
            else results.add(result);
        }
        return new Findings(results.stream().distinct().toList(), incomplete || results.isEmpty());
    }

    private static Result result(String printedName, String printedResult) {
        String name = present(printedName);
        if (name == null) return null;
        String current = printedResult.strip();
        var matchFlag = RESULT_FLAG.matcher(current);
        String flag = null;
        if (matchFlag.find()) {
            flag = switch (upper(matchFlag.group(1))) {
                case "HIGH", "H", "↑" -> "high";
                case "LOW", "L", "↓" -> "low";
                default -> "abnormal";
            };
            current = current.substring(0, matchFlag.start());
        }

        String reference = null;
        String annotation = null;
        var matchReference = REFERENCE.matcher(current);
        if (matchReference.matches()) {
            reference = present(matchReference.group(2));
            current = matchReference.group(1);
            annotation = matchReference.group(3);
        }
        if (current.isBlank() || MISSING_VALUE.matcher(current).matches()) return null;
        // An unrecognized flag may be meaningful OCR text, so retain it with the result.
        if (annotation != null) current += annotation;
        return new Result(name, current, reference, flag);
    }

    private static boolean startsSection(String line) {
        return line.equals("Findings:") || line.equals("Medications:") || line.equals("Medicine pack shows:")
                || line.startsWith(NOTES) || line.startsWith(CONFIDENCE);
    }

    private static String notes(List<String> lines) {
        int start = 0;
        while (start < lines.size() && !lines.get(start).startsWith(NOTES)) start++;
        return start == lines.size() ? null : present(String.join("\n", lines.subList(start, lines.size())).substring(NOTES.length()));
    }

    private static String field(List<String> lines, String prefix) {
        return lines.stream().filter(line -> line.startsWith(prefix)).findFirst()
                .map(line -> present(line.substring(prefix.length()))).orElse(null);
    }

    private static String present(String value) {
        String text = value.strip();
        return text.isBlank() || "null".equalsIgnoreCase(text) ? null : text;
    }

    private static String upper(String value) {
        return value == null ? null : value.toUpperCase(Locale.ROOT);
    }

    private static String warning(String confidence, Findings findings, String note) {
        if (findings.results().isEmpty() && note == null) return "Original document requires review";
        if ("LOW".equals(confidence)) return "Low extraction confidence. Review the original document.";
        if (findings.incomplete()) return "Some results require manual review";
        if ("MEDIUM".equals(confidence)) return "Some report details may be unclear. Review the original document.";
        return null;
    }

    private record Findings(List<Result> results, boolean incomplete) {}
}
