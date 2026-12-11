package com.medibrief.verify;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class SummaryVerifierTest {

    private final SummaryVerifier verifier = new SummaryVerifier();

    private static final List<String> REPORTS = List.of("""
            Report #1 (file: cbc.png)
            Findings:
            - Haemoglobin: 10.20 g/dL (ref: 12.0 - 15.0) [LOW]
            - Total WBC Count: 11,800 cells/cu mm (ref: 4000 - 11000) [HIGH]
            - HbA1c: 8.4 % (ref: 4.0 - 5.6) [HIGH]
            """);

    @Test
    void valuesFromReportsPass() {
        String summary = """
                ## Key report findings
                - Haemoglobin 10.2 g/dL (low) [Report: CBC, 2026-11-05]
                - WBC 11800 cells/cu mm (high) [Report: CBC, 2026-11-05]
                - HbA1c 8.4% [Report: Diabetes panel]
                """;
        assertThat(verifier.verify(summary, REPORTS)).isEmpty();
    }

    @Test
    void valueNotInReportsIsFlagged() {
        String summary = "- Hb 12 g/dL [Report: CBC, 2026-11-05]\n- HbA1c 8.4 %";
        List<String> warnings = verifier.verify(summary, REPORTS);
        assertThat(warnings).hasSize(1);
        assertThat(warnings.get(0)).contains("12 g/dL").contains("not found");
    }

    @Test
    void reportIdAndFilenameCannotConfirmALabValue() {
        String storedReport = "Report #12 (file: cbc-12.png)\n- Haemoglobin: 10.2 g/dL";
        assertThat(verifier.verify("- Hb 12 g/dL [Report: CBC]", List.of(storedReport)))
                .singleElement().asString().contains("12 g/dL", "not found");
    }

    @Test
    void patientStatementsAndNonLabNumbersAreIgnored() {
        String summary = """
                - Home sugar reading 250 mg/dL [Patient]
                - Fever for 3 days, age 64 years [Patient]
                - Takes Metformin 500 mg twice a day [Report: Prescription]
                """;
        assertThat(verifier.verify(summary, REPORTS)).isEmpty();
    }
}
