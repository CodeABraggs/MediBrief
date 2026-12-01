package com.medibrief.eval;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.medibrief.eval.EvalCase.ExpectedFact;
import com.medibrief.eval.EvalCase.ScriptedAnswer;
import com.medibrief.report.Confidence;
import com.medibrief.report.extraction.ReportExtraction.LabFinding;
import com.medibrief.report.extraction.ReportExtraction.Medication;

class EvalScorerTest {

    private static final List<LabFinding> EXTRACTED = List.of(
            new LabFinding("Haemoglobin (Hb)", "14.10", "g/dL", "13.0 - 17.0", null),
            new LabFinding("WBC Count, Total", "11,900", "cells/cu mm", "4000 - 11000", "HIGH"),
            new LabFinding("Dengue NS1 Antigen", "POSITIVE", null, "Negative", "ABNORMAL"),
            new LabFinding("Platelet Count", "2.4", "lakh/cu mm", null, null));

    @Test
    void labValuesMatchByTestWordsAndExactValue() {
        assertThat(EvalScorer.checkLabValue("Haemoglobin", "14.1", EXTRACTED).correct()).isTrue();
        assertThat(EvalScorer.checkLabValue("Total WBC Count", "11900", EXTRACTED).correct()).isTrue();
        assertThat(EvalScorer.checkLabValue("Dengue NS1 Antigen", "Positive", EXTRACTED).correct()).isTrue();
        // Found the test, but the value is wrong.
        var wrong = EvalScorer.checkLabValue("Platelet Count", "2.1", EXTRACTED);
        assertThat(wrong.correct()).isFalse();
        assertThat(wrong.extractedValue()).isEqualTo("2.4");
        // Not extracted at all.
        assertThat(EvalScorer.checkLabValue("Eosinophils", "9", EXTRACTED).extractedTest()).isNull();
    }

    @Test
    void bestMatchingTestNameWinsAndFlagInsideValueIsReported() {
        List<LabFinding> sugar = List.of(
                new LabFinding("Fasting Blood Sugar", "178 H", "mg/dL", "70 - 100", null),
                new LabFinding("Post Prandial Blood Sugar", "256", "mg/dL", "< 140", "HIGH"));
        var pp = EvalScorer.checkLabValue("Post Prandial Blood Sugar", "256", sugar);
        assertThat(pp.extractedTest()).isEqualTo("Post Prandial Blood Sugar");
        assertThat(pp.correct()).isTrue();

        var fasting = EvalScorer.checkLabValue("Fasting Blood Sugar", "178", sugar);
        assertThat(fasting.correct()).isTrue();
        assertThat(fasting.flagInValue()).isTrue();
    }

    @Test
    void medicationsAreFoundByName() {
        List<Medication> meds = List.of(new Medication("Metformin", "500 mg", "twice a day", Confidence.HIGH));
        assertThat(EvalScorer.medicationFound("Metformin", meds)).isTrue();
        assertThat(EvalScorer.medicationFound("Glimepiride", meds)).isFalse();
    }

    @Test
    void scriptedAnswerIsPickedByKeyword() {
        List<ScriptedAnswer> answers = List.of(
                new ScriptedAnswer(List.of("temperature", "how high"), "102 F"),
                new ScriptedAnswer(List.of("medicine"), "Paracetamol"));
        assertThat(EvalScorer.pickAnswer("What was the highest TEMPERATURE you measured?", answers).answer())
                .isEqualTo("102 F");
        assertThat(EvalScorer.pickAnswer("Have you travelled recently?", answers)).isNull();
    }

    @Test
    void similarQuestionsAreFlaggedAsRepeats() {
        List<String> earlier = List.of("Do you have any pain or burning when you pass urine?");
        assertThat(EvalScorer.isRepeat("Do you have any burning or pain when passing urine?", earlier)).isTrue();
        assertThat(EvalScorer.isRepeat("Have you travelled anywhere recently?", earlier)).isFalse();
    }

    @Test
    void missingFactsAreListed() {
        List<ExpectedFact> facts = List.of(
                new ExpectedFact("Fever 3 days", List.of("3 days", "three days")),
                new ExpectedFact("Paracetamol", List.of("paracetamol")));
        assertThat(EvalScorer.missingFacts("- Fever for three days [Patient]", facts))
                .extracting(ExpectedFact::fact).containsExactly("Paracetamol");
    }

    @Test
    void allCaseFilesAreValid() throws Exception {
        File[] files = new File("../eval/cases").listFiles((d, n) -> n.endsWith(".json"));
        assertThat(files).isNotNull().hasSizeGreaterThanOrEqualTo(12);
        ObjectMapper mapper = new ObjectMapper();
        for (File f : files) {
            EvalCase c = mapper.readValue(f, EvalCase.class);
            assertThat(c.id()).as(f.getName()).isEqualTo(f.getName().replace(".json", ""));
            assertThat(c.reports()).as(c.id()).isNotEmpty().hasSizeLessThanOrEqualTo(3);
            assertThat(c.expectedFacts()).as(c.id()).isNotEmpty();
            c.reports().stream().filter(EvalCase.ReportSpec::isLab)
                    .forEach(r -> r.rows().forEach(row -> assertThat(row).as(c.id()).hasSize(5)));
        }
    }
}
