package com.medibrief.eval;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import com.medibrief.eval.EvalCase.ExpectedFact;
import com.medibrief.eval.EvalCase.ScriptedAnswer;
import com.medibrief.report.extraction.ReportExtraction.LabFinding;
import com.medibrief.report.extraction.ReportExtraction.Medication;

/**
 * The scoring rules of the evaluation, as small plain functions (no AI, no database),
 * so they are easy to explain and are unit-tested.
 */
public final class EvalScorer {

    /** Words too common in lab test names to identify a test on their own. */
    private static final Set<String> GENERIC_TEST_WORDS = Set.of(
            "total", "count", "serum", "blood", "level", "test", "the", "of");

    private static final Set<String> STOP_WORDS = Set.of(
            "have", "your", "with", "that", "this", "what", "when", "were", "does", "there", "about",
            "been", "from", "they", "them", "then", "than", "also", "anything", "any", "you", "the",
            "and", "are", "did", "how", "for", "much", "many", "could", "would", "please", "tell", "more");

    private EvalScorer() {
    }

    /**
     * The result of checking one expected lab value against what the vision model extracted.
     * flagInValue = the number was right but the model wrote the H/L flag inside the value
     * (e.g. "8.9 H") instead of in the separate flag field. Counted as correct, but reported.
     */
    public record LabCheck(String test, String expectedValue, String extractedTest, String extractedValue,
                           boolean correct, boolean flagInValue) {
    }

    /**
     * Finds the extracted finding whose test name matches the expected test BEST (an exact
     * or contained name first, then the most shared words), and checks its value.
     */
    public static LabCheck checkLabValue(String test, String expectedValue, List<LabFinding> extracted) {
        LabFinding match = null;
        int bestScore = 0;
        if (extracted != null) {
            for (LabFinding f : extracted) {
                int score = f.test() == null ? 0 : matchScore(test, f.test());
                if (score > bestScore) {
                    bestScore = score;
                    match = f;
                }
            }
        }
        if (match == null) {
            return new LabCheck(test, expectedValue, null, null, false, false);
        }
        if (valuesEqual(expectedValue, match.value())) {
            return new LabCheck(test, expectedValue, match.test(), match.value(), true, false);
        }
        boolean flagLeak = valuesEqual(expectedValue, stripFlag(match.value()));
        return new LabCheck(test, expectedValue, match.test(), match.value(), flagLeak, flagLeak);
    }

    /** 100 = same name, 50 = one name contains the other, otherwise the number of shared words. */
    static int matchScore(String expected, String extracted) {
        String a = normalise(expected);
        String b = normalise(extracted);
        if (a.equals(b)) {
            return 100;
        }
        if (a.contains(b) || b.contains(a)) {
            return 50;
        }
        Set<String> wordsA = significantWords(expected, GENERIC_TEST_WORDS, 2);
        wordsA.retainAll(significantWords(extracted, GENERIC_TEST_WORDS, 2));
        return wordsA.size();
    }

    /** "8.9 H" -> "8.9", "162 (High)" -> "162". */
    static String stripFlag(String value) {
        return value == null ? null
                : value.replaceAll("(?i)\\s*[(\\[]?\\s*(h|l|high|low|abnormal|\\*)\\s*[)\\]]?\\s*$", "").strip();
    }

    static boolean testsMatch(String expected, String extracted) {
        return matchScore(expected, extracted) > 0;
    }

    /** "11,900" = "11900", "10.20" = "10.2", "Positive" = "positive". */
    static boolean valuesEqual(String expected, String extracted) {
        if (extracted == null) {
            return false;
        }
        String a = expected.replace(",", "").replace(" ", "").toLowerCase(Locale.ROOT);
        String b = extracted.replace(",", "").replace(" ", "").toLowerCase(Locale.ROOT);
        try {
            return new BigDecimal(a).compareTo(new BigDecimal(b)) == 0;
        } catch (NumberFormatException e) {
            return a.equals(b);
        }
    }

    public static boolean medicationFound(String name, List<Medication> medications) {
        if (medications == null) {
            return false;
        }
        String wanted = name.toLowerCase(Locale.ROOT);
        return medications.stream().anyMatch(m -> m.name() != null && m.name().toLowerCase(Locale.ROOT).contains(wanted));
    }

    /** The first scripted answer whose keywords appear in the question, or null. */
    public static ScriptedAnswer pickAnswer(String question, List<ScriptedAnswer> answers) {
        String q = question.toLowerCase(Locale.ROOT);
        for (ScriptedAnswer a : answers) {
            if (a.keywords().stream().anyMatch(k -> q.contains(k.toLowerCase(Locale.ROOT)))) {
                return a;
            }
        }
        return null;
    }

    /**
     * A question counts as a repeat if it shares at least half of its meaningful words
     * with an earlier question (Jaccard similarity >= 0.5). Flagged for manual review.
     */
    public static boolean isRepeat(String question, List<String> earlierQuestions) {
        Set<String> words = significantWords(question, STOP_WORDS, 4);
        for (String earlier : earlierQuestions) {
            Set<String> other = significantWords(earlier, STOP_WORDS, 4);
            Set<String> union = new HashSet<>(words);
            union.addAll(other);
            Set<String> common = new HashSet<>(words);
            common.retainAll(other);
            if (!union.isEmpty() && (double) common.size() / union.size() >= 0.5) {
                return true;
            }
        }
        return false;
    }

    /** The expected facts that do NOT appear in the final summary. */
    public static List<ExpectedFact> missingFacts(String finalSummary, List<ExpectedFact> facts) {
        String text = finalSummary == null ? "" : finalSummary.toLowerCase(Locale.ROOT);
        return facts.stream()
                .filter(f -> f.any().stream().noneMatch(alt -> text.contains(alt.toLowerCase(Locale.ROOT))))
                .toList();
    }

    private static String normalise(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private static Set<String> significantWords(String s, Set<String> ignore, int minLength) {
        return Arrays.stream(s.toLowerCase(Locale.ROOT).split("[^a-z0-9]+"))
                .filter(w -> w.length() >= minLength && !ignore.contains(w))
                .collect(Collectors.toCollection(HashSet::new));
    }
}
