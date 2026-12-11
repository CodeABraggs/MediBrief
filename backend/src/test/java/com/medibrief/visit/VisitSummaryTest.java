package com.medibrief.visit;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.medibrief.visit.dto.VisitSummary;
import com.medibrief.visit.dto.VisitSummary.Section;

class VisitSummaryTest {

    @Test
    void legacyInterviewTextIsExcludedWithoutLosingOtherSections() {
        VisitSummary summary = VisitSummary.from("""
                # Consultation summary
                ## 1. Chief complaint
                - Dry cough [Patient]
                ### Follow-up questions and answers
                Q1: When? A1: At night.
                ## 2. Lab reports
                - Hb: 10.2 g/dL [Report: CBC, 2026-11-05]
                """, "Check Hb");

        assertThat(summary.sections()).containsExactly(
                new Section("Chief complaint", "- Dry cough [Patient]"),
                new Section("Lab reports", "- Hb: 10.2 g/dL [Report: CBC, 2026-11-05]"));
        assertThat(summary.warnings()).containsExactly("Check Hb");
    }

    @Test
    void numberedAndBoldLegacyHeadingsRemainReadable() {
        VisitSummary summary = VisitSummary.from("""
                1. Chief complaint
                - Dry cough [Patient]
                2. Follow-up questions and answers
                Q1: When? A1: At night.
                **Relevant past history**:
                - Seasonal allergies [Profile]
                """, null);

        assertThat(summary.sections()).containsExactly(
                new Section("Chief complaint", "- Dry cough [Patient]"),
                new Section("Relevant past history", "- Seasonal allergies [Profile]"));
    }
}
