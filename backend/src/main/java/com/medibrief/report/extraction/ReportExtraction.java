package com.medibrief.report.extraction;

import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.medibrief.report.Confidence;
import com.medibrief.report.ReportType;

/**
 * Structured output of the vision model for one report. Spring AI turns this
 * record into a JSON schema, sends it with the prompt, and parses the reply
 * back into this record (.entity(ReportExtraction.class)).
 */
public record ReportExtraction(
        @JsonPropertyDescription("Type of document")
        ReportType reportType,

        @JsonPropertyDescription("Date printed on the report in ISO format yyyy-MM-dd, or null if not found")
        String reportDate,

        @JsonPropertyDescription("Name of the lab, hospital or clinic, or null")
        String labName,

        @JsonPropertyDescription("Every test result, keeping each value with its own test")
        List<LabFinding> findings,

        @JsonPropertyDescription("Every medicine on a prescription")
        List<Medication> medications,

        @JsonPropertyDescription("Impressions, diagnosis notes, advice or other text, or null")
        String otherText,

        @JsonPropertyDescription("How confident you are in the extraction overall")
        Confidence confidence) {

    public record LabFinding(
            String test,
            String value,
            String unit,
            String referenceRange,
            @JsonPropertyDescription("HIGH, LOW, ABNORMAL, or null if within range / not marked")
            String flag) {
    }

    public record Medication(
            String name,
            String dose,
            String frequency,
            @JsonPropertyDescription("LOW if the name or dose is hard to read")
            Confidence confidence) {
    }

    /** Combines the page batches in document order, keeping all distinct rows. */
    static ReportExtraction combine(List<ReportExtraction> parts) {
        ReportType type = parts.stream().map(ReportExtraction::reportType)
                .filter(value -> value != null && value != ReportType.OTHER)
                .findFirst().orElse(ReportType.OTHER);
        String date = parts.stream().map(ReportExtraction::reportDate)
                .filter(value -> value != null && !value.isBlank()).findFirst().orElse(null);
        String lab = parts.stream().map(ReportExtraction::labName)
                .filter(value -> value != null && !value.isBlank()).findFirst().orElse(null);
        List<LabFinding> findings = parts.stream().map(ReportExtraction::findings)
                .flatMap(Stream::ofNullable).flatMap(List::stream).filter(Objects::nonNull).distinct().toList();
        List<Medication> medications = parts.stream().map(ReportExtraction::medications)
                .flatMap(Stream::ofNullable).flatMap(List::stream).filter(Objects::nonNull).distinct().toList();
        String notes = parts.stream().map(ReportExtraction::otherText)
                .filter(value -> value != null && !value.isBlank()).distinct().collect(Collectors.joining("\n"));
        Confidence confidence = parts.stream().map(part -> Objects.requireNonNullElse(part.confidence(), Confidence.LOW))
                .max(Confidence::compareTo).orElse(Confidence.LOW);
        return new ReportExtraction(type, date, lab, findings, medications, notes.isEmpty() ? null : notes, confidence);
    }

    /**
     * The readable text stored in Report.extractedText and given to the agents.
     * Each value stays on the same line as its test, so they cannot get mixed up.
     */
    public String toReadableText() {
        StringBuilder sb = new StringBuilder();
        sb.append("Report type: ").append(reportType == null ? ReportType.OTHER : reportType).append('\n');
        if (reportDate != null) {
            sb.append("Report date: ").append(reportDate).append('\n');
        }
        if (labName != null) {
            sb.append("Lab / hospital: ").append(labName).append('\n');
        }
        if (findings != null && !findings.isEmpty()) {
            sb.append("Findings:\n");
            for (LabFinding f : findings) {
                sb.append("- ").append(f.test()).append(": ").append(f.value());
                if (f.unit() != null && !f.unit().isBlank()) {
                    sb.append(' ').append(f.unit());
                }
                if (f.referenceRange() != null && !f.referenceRange().isBlank()) {
                    sb.append(" (ref: ").append(f.referenceRange()).append(')');
                }
                if (f.flag() != null && !f.flag().isBlank()) {
                    sb.append(" [").append(f.flag().toUpperCase()).append(']');
                }
                sb.append('\n');
            }
        }
        if (medications != null && !medications.isEmpty()) {
            // A photo of a medicine pack shows what the patient has, not how they take it.
            sb.append(reportType == ReportType.MEDICINE ? "Medicine pack shows:\n" : "Medications:\n");
            for (Medication m : medications) {
                sb.append("- ").append(m.name());
                if (m.dose() != null && !m.dose().isBlank()) {
                    sb.append(' ').append(m.dose());
                }
                if (m.frequency() != null && !m.frequency().isBlank()) {
                    sb.append(", ").append(m.frequency());
                }
                if (m.confidence() == Confidence.LOW) {
                    sb.append(" [UNCERTAIN - hard to read, needs confirmation]");
                }
                sb.append('\n');
            }
        }
        if (otherText != null && !otherText.isBlank()) {
            sb.append("Other notes: ").append(otherText.strip()).append('\n');
        }
        sb.append("Extraction confidence: ").append(confidence == null ? Confidence.LOW : confidence);
        return sb.toString();
    }
}
