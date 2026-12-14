package com.medibrief.visit;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.medibrief.visit.dto.ClinicalBrief.Result;

class BriefReportEvidenceTest {
    @Test
    void preservesCapturedUnitsRangesAndUncertainty() {
        var reports = BriefReportEvidence.from(List.of("""
                Report #3 (file: results.pdf)
                Report type: LAB_REPORT
                Report date: 2026-05-17
                Lab / hospital: Example Diagnostics
                Findings:
                - Haemoglobin: 10.2 g/dL (ref: 12.0 - 15.0) [LOW]
                - CRP: 2 mg/L
                Other notes: Follow-up report
                Extraction confidence: HIGH
                """, """
                Report #4 (file: unreadable.jpg)
                This report could not be read automatically (status: FAILED). The doctor should look at the original.
                """, """
                Report #5 (file: prescription.pdf)
                Report type: PRESCRIPTION
                Extraction confidence: HIGH
                """));

        assertThat(reports).hasSize(2);
        assertThat(reports.getFirst().reportType()).isEqualTo("LAB_REPORT");
        assertThat(reports.getFirst().labName()).isEqualTo("Example Diagnostics");
        assertThat(reports.getFirst().extractionConfidence()).isEqualTo("HIGH");
        assertThat(reports.getFirst().date()).isEqualTo("2026-05-17");
        assertThat(reports.getFirst().finding()).isEqualTo("Follow-up report");
        assertThat(reports.getFirst().results()).satisfiesExactly(
                result -> {
                    assertThat(result.current()).isEqualTo("10.2 g/dL");
                    assertThat(result.range()).isEqualTo("12.0 - 15.0");
                    assertThat(result.flag()).isEqualTo("low");
                }, result -> {
                    assertThat(result.current()).isEqualTo("2 mg/L");
                    assertThat(result.range()).isNull();
                });
        assertThat(reports.get(1).results()).isEmpty();
        assertThat(reports.get(1).warning()).isEqualTo("Extraction failed. Review the original document.");
    }

    @Test
    void keepsKnownFindingsWhenSomeRowsAreIncomplete() {
        var report = BriefReportEvidence.from(List.of("""
                Report #8 (file: panel (copy).pdf)
                Report type: LAB_REPORT
                Findings:
                - Ferritin: <5 µg/L (ref: 13–150 (adult)) [L]

                - IgG: Positive [confirmatory]
                - Reticulocytes: null cells/µL (ref: 25000–100000)
                - Specimen result could not be parsed
                - Ferritin: <5 µg/L (ref: 13–150 (adult)) [L]
                - WBC: 13 x 10^3/µL (ref: 4–11 x 10^3/µL) [HIGH]
                Medications:
                - Not a result: 8 mg
                Other notes: Fasting sample.
                Check specimen timing.
                Extraction confidence: HIGH
                """)).getFirst();

        assertThat(report.name()).isEqualTo("panel (copy).pdf");
        assertThat(report.finding()).isEqualTo("Fasting sample.\nCheck specimen timing.");
        assertThat(report.warning()).isEqualTo("Some results require manual review");
        assertThat(report.results()).containsExactly(
                new Result("Ferritin", "<5 µg/L", "13–150 (adult)", "low"),
                new Result("IgG", "Positive [confirmatory]", null, null),
                new Result("WBC", "13 x 10^3/µL", "4–11 x 10^3/µL", "high"));
    }

    @Test
    void separatesPendingExtractionFromIncompleteButReadableReport() {
        var reports = BriefReportEvidence.from(List.of("""
                Report #10 (file: pending.pdf)
                This report could not be read automatically (status: PENDING). The doctor should look at the original.
                """, """
                Report #11 (file: scan.pdf)
                Report type: IMAGING
                Other notes: No fracture identified.
                Report date: 2024-12-05
                Extraction confidence: MEDIUM
                """, """
                Report #12 (file: unreadable.pdf)
                Report type: OTHER
                Extraction confidence: LOW
                """));

        assertThat(reports.get(0).warning()).contains("pending");
        assertThat(reports.get(0).results()).isEmpty();
        assertThat(reports.get(1).finding()).isEqualTo("No fracture identified.\nReport date: 2024-12-05");
        assertThat(reports.get(1).date()).isNull();
        assertThat(reports.get(1).warning()).contains("may be unclear");
        assertThat(reports.get(2).warning()).isEqualTo("Original document requires review");
    }

    @Test
    void usesTheLatestSnapshotForAReportAndIgnoresUnidentifiedDocuments() {
        var reports = BriefReportEvidence.from(List.of("""
                Report #14 (file: panel.pdf)
                This report could not be read automatically (status: PENDING). The doctor should look at the original.
                """, """
                Report #14 (file: panel.pdf)
                Findings:
                - RBC: Qualitative [Calculated]
                """, """
                Report #15 (file: medication.pdf)
                This report could not be read automatically (status: PENDING). The doctor should look at the original.
                """, """
                Report #15 (file: medication.pdf)
                Report type: PRESCRIPTION
                """, "An unrecognized snapshot", "Report #123456789012345678901 (file: another.pdf)"));
        assertThat(reports).hasSize(1);
        assertThat(reports.getFirst().reportId()).isEqualTo(14);
        assertThat(reports.getFirst().results()).containsExactly(
                new Result("RBC", "Qualitative [Calculated]", null, null));
        assertThat(reports.getFirst().warning()).isNull();
    }
}
