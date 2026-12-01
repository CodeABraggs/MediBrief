package com.medibrief.eval;

/** The measured outcome of one evaluation case (one row of results.csv). */
public record EvalResult(
        String caseId,
        String description,
        String status,              // OK, FAILED (visit failed) or ERROR (runner problem)
        String error,
        Long visitId,
        String expectedCategory,
        String chosenCategory,
        boolean categoryCorrect,
        int labValuesExpected,
        int labValuesCorrect,
        int labValuesWithFlagInValue,   // number right, but "H"/"L" written inside the value field
        int medicationsExpected,
        int medicationsFound,
        int questionsAsked,
        int repeatedQuestions,
        int unmatchedQuestions,
        int factsExpected,
        int factsPresent,
        int verifierWarnings,
        int llmCalls,
        int failedLlmCalls,
        double totalLatencySeconds) {

    public static final String CSV_HEADER = String.join(",",
            "case_id", "status", "expected_category", "chosen_category", "category_correct",
            "lab_values_expected", "lab_values_correct", "lab_accuracy_pct", "lab_flag_in_value",
            "medications_expected", "medications_found",
            "questions_asked", "repeated_questions_flagged", "unmatched_questions_flagged",
            "facts_expected", "facts_present", "facts_present_pct",
            "verifier_warnings", "llm_calls", "failed_llm_calls", "total_latency_s", "error");

    public String toCsvRow() {
        return String.join(",",
                caseId, status, nullToEmpty(expectedCategory), nullToEmpty(chosenCategory), String.valueOf(categoryCorrect),
                String.valueOf(labValuesExpected), String.valueOf(labValuesCorrect), pct(labValuesCorrect, labValuesExpected),
                String.valueOf(labValuesWithFlagInValue),
                String.valueOf(medicationsExpected), String.valueOf(medicationsFound),
                String.valueOf(questionsAsked), String.valueOf(repeatedQuestions), String.valueOf(unmatchedQuestions),
                String.valueOf(factsExpected), String.valueOf(factsPresent), pct(factsPresent, factsExpected),
                String.valueOf(verifierWarnings), String.valueOf(llmCalls), String.valueOf(failedLlmCalls),
                String.format(java.util.Locale.ROOT, "%.1f", totalLatencySeconds),
                csvQuote(nullToEmpty(error)));
    }

    public boolean ok() {
        return "OK".equals(status);
    }

    static String pct(int part, int whole) {
        return whole == 0 ? "" : String.format(java.util.Locale.ROOT, "%.1f", 100.0 * part / whole);
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }

    private static String csvQuote(String s) {
        return s.isEmpty() ? s : "\"" + s.replace("\"", "\"\"").replace("\n", " ") + "\"";
    }
}
