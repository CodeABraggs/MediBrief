package com.medibrief.agents;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.medibrief.visit.dto.ClinicalBrief;
import com.medibrief.visit.dto.ClinicalBrief.Evidence;
import com.medibrief.visit.dto.ClinicalBrief.Fact;
import com.medibrief.visit.dto.ClinicalBrief.Medication;
import com.medibrief.visit.dto.ClinicalBrief.Medications;
import com.medibrief.visit.dto.ClinicalBrief.Problem;

class BriefGroundingTest {
    @Test
    void validatesQuotedSourcesAndMergesDuplicateFactsWithoutLosingUncertainty() {
        var grounding = new BriefGrounding(Map.of("description", "A dry cough started 15 days ago.",
                "answer:1", "I think my cough is dry. There is no fever."), Map.of());
        var draft = new ClinicalBrief(new Problem("Dry cough", List.of(
                fact("Duration", "5 days", false, "description", "5 days")), evidence("description", "dry cough")),
                List.of(fact("Pattern", "Dry", false, "description", "dry cough"),
                        fact("pattern ", "dry", true, "answer:1", "my cough is dry"),
                        fact("Fever", "Patient denies fever", false, "answer:1", "There is no fever"),
                        fact("Onset", "51 days ago", false, "description", "15 days ago"),
                        fact("Exposure", "Needs isolation", false, "answer:99", "needs isolation")),
                null, null, null);

        ClinicalBrief briefing = grounding.apply(draft);
        assertThat(briefing.mainProblem().title()).isEqualTo("Dry cough");
        assertThat(briefing.mainProblem().details()).extracting(Fact::label).containsExactly("Source review");
        assertThat(briefing.symptoms()).extracting(Fact::label).containsExactly("Pattern", "Fever", "Source review");
        assertThat(briefing.symptoms().getFirst().verify()).isTrue();
        assertThat(briefing.symptoms().getFirst().evidence()).extracting(Evidence::ref)
                .containsExactly("description", "answer:1");
        assertThat(briefing.healthHistory()).isEmpty();
    }

    @Test
    void preservesCorrectedMedicationDetailsAndRemovesInventedDirections() {
        var grounding = new BriefGrounding(Map.of("answer:2", "Paracetamol 500 mg twice a day."), Map.of());
        var draft = new ClinicalBrief(null, null, new Medications(List.of(
                new Medication("Paracetamol", "twice a day", null,
                        List.of(fact("Strength", "500 mg", false, "answer:2", "Paracetamol 500 mg")),
                        "Untrusted source label", evidence("answer:2", "Paracetamol 500 mg twice a day")),
                new Medication("Paracetamol ", "Twice a day", "5 days",
                        List.of(fact("Strength", "650 mg", false, "answer:2", "Paracetamol 500 mg")),
                        null, evidence("answer:2", "Paracetamol 500 mg twice a day")),
                new Medication("Another medicine", "once daily", null, List.of(), null,
                        evidence("answer:2", "Paracetamol 500 mg twice a day"))), List.of()), null, null);

        ClinicalBrief briefing = grounding.apply(draft);
        Medication current = briefing.currentMedication().items().getFirst();
        assertThat(briefing.currentMedication().items()).hasSize(1);
        assertThat(current.name()).isEqualTo("Paracetamol");
        assertThat(current.frequency()).isEqualTo("twice a day");
        assertThat(current.duration()).isNull();
        assertThat(current.source()).isNull();
        assertThat(current.details()).extracting(Fact::value)
                .containsExactly("500 mg", "Verify omitted details against the submitted record.");
        assertThat(briefing.currentMedication().notes()).extracting(Fact::label).containsExactly("Source review");
        assertThat(ClinicalBrief.markdownOf(briefing.toStored())).contains("Paracetamol · Strength: 500 mg [Answer 2]")
                .doesNotContain("650 mg", "Another medicine", "once daily", "Untrusted source label");
    }

    @Test
    void aNamedMedicationCanUseAnAnswerAboutItButCannotBorrowAnotherMedicationsDose() {
        var grounding = new BriefGrounding(Map.of("description", "I use Example cream and take Sample tablet. Sample is 20 mg.",
                        "answer:1", "Topical, once daily."),
                Map.of("answer:1", "How do you use Example cream?"));
        var draft = new ClinicalBrief(null, null, new Medications(List.of(
                new Medication("Example cream", "once daily", null, List.of(
                        fact("Route", "Topical", false, "answer:1", "Topical"),
                        fact("Dose", "20 mg", false, "description", "Sample is 20 mg")),
                        null, List.of(new Evidence("description", "Example cream"),
                                new Evidence("answer:1", "Topical, once daily")))), List.of()), null, null);

        Medication medication = grounding.apply(draft).currentMedication().items().getFirst();
        assertThat(medication.frequency()).isEqualTo("once daily");
        assertThat(medication.details()).extracting(Fact::label).containsExactly("Route", "Source review");
    }

    @Test
    void readsStoredBriefsCreatedBeforeEvidenceWasAdded() {
        var existing = ClinicalBrief.fromStored("""
                {"clinicalBriefVersion":1,"briefing":{"mainProblem":{"title":"Cough","details":[]},
                "symptoms":[{"label":"Timing","value":"At night","source":"Patient","verify":false}],
                "currentMedication":{"items":[],"notes":[]},"labReports":[],"healthHistory":[]}}
                """);
        assertThat(existing.symptoms().getFirst().source()).isEqualTo("Patient");
        assertThat(ClinicalBrief.markdownOf(existing.toStored())).contains("Timing: At night [Patient]");
    }

    private static Fact fact(String label, String value, boolean verify, String ref, String quote) {
        return new Fact(label, value, null, verify, evidence(ref, quote));
    }

    private static List<Evidence> evidence(String ref, String quote) {
        return List.of(new Evidence(ref, quote));
    }
}
