package com.medibrief.eval;

import java.util.List;

/**
 * One synthetic test case, read from eval/cases/*.json. All data is invented.
 *
 * @param transcript    what the patient "says" (typed, so speech-to-text is skipped)
 * @param reports       reports that are drawn as images and then read by the vision model
 * @param answers       scripted answers; a follow-up question gets the first answer
 *                      whose keywords appear in it
 * @param defaultAnswer used when no scripted answer matches (the question is flagged for review)
 * @param expectedFacts facts the final summary should contain
 */
public record EvalCase(
        String id,
        String description,
        String expectedCategory,
        PatientSpec patient,
        String transcript,
        List<ReportSpec> reports,
        List<ScriptedAnswer> answers,
        String defaultAnswer,
        List<ExpectedFact> expectedFacts) {

    public record PatientSpec(String name, int age, String gender, String knownConditions) {
    }

    /**
     * kind = "lab": rows are [test, value, unit, reference range, flag ("H", "L" or "")].
     * kind = "prescription": lines are the handwritten-style lines; expectedMedications are the names.
     */
    public record ReportSpec(
            String kind,
            String title,
            String source,
            String date,
            List<List<String>> rows,
            List<String> lines,
            List<String> expectedMedications) {

        public boolean isLab() {
            return "lab".equals(kind);
        }
    }

    public record ScriptedAnswer(List<String> keywords, String answer) {
    }

    /** A fact counts as present if ANY of the alternatives appears in the final summary. */
    public record ExpectedFact(String fact, List<String> any) {
    }
}
