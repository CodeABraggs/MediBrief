package com.medibrief.agents;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiPredicate;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import com.medibrief.visit.dto.ClinicalBrief;
import com.medibrief.visit.dto.ClinicalBrief.Evidence;
import com.medibrief.visit.dto.ClinicalBrief.Fact;
import com.medibrief.visit.dto.ClinicalBrief.Medication;
import com.medibrief.visit.dto.ClinicalBrief.Medications;
import com.medibrief.visit.dto.ClinicalBrief.Problem;

/** Keeps only displayable claims that cite actual excerpts from the submitted visit. */
final class BriefGrounding {
    private static final Pattern NUMBERS = Pattern.compile("\\d+(?:[.,]\\d+)*|\\.\\d+");
    private static final Pattern SPACES = Pattern.compile("\\s+", Pattern.UNICODE_CHARACTER_CLASS);
    private static final Pattern MISSING = Pattern.compile("(?i)^(?:not provided|not reported|unknown|n/?a|none recorded)[.!]?$");
    private static final Fact SOURCE_REVIEW = new Fact("Source review",
            "Verify omitted details against the submitted record.", null, true, List.of());

    private final Map<String, String> sources;
    private final Map<String, String> questions;

    BriefGrounding(Map<String, String> sources, Map<String, String> questions) {
        this.sources = new LinkedHashMap<>();
        this.questions = questions;
        sources.forEach((ref, text) -> {
            String normalized = clean(text);
            if (normalized != null) this.sources.put(ref, normalized);
        });
    }

    ClinicalBrief apply(ClinicalBrief brief) {
        return new ClinicalBrief(problem(brief.mainProblem()), facts(brief.symptoms()), medications(brief.currentMedication()),
                List.of(), facts(brief.healthHistory()));
    }

    private Problem problem(Problem raw) {
        if (raw == null) return new Problem(null, List.of(), List.of());
        String title = clean(raw.title());
        List<Evidence> evidence = grounded(raw.evidence()).stream()
                .filter(ref -> "description".equals(ref.ref()) || ref.ref().startsWith("answer:")).toList();
        List<Fact> details = facts(raw.details());
        if (title != null && !supportsNumbers(title, evidence)) {
            details = withReview(details);
            title = null;
        }
        return new Problem(title, details, title == null ? List.of() : evidence);
    }

    private Medications medications(Medications raw) {
        if (raw == null) return new Medications(List.of(), List.of());
        boolean withheld = false;
        Map<List<String>, Medication> rows = new LinkedHashMap<>();
        for (Medication row : present(raw.items())) {
            String name = clean(row.name());
            List<Evidence> evidence = grounded(row.evidence());
            if (name == null || !cites(name, evidence)) {
                withheld = true;
                continue;
            }

            String frequency = clean(row.frequency());
            String duration = clean(row.duration());
            if (frequency != null && !supportsMedicationField(name, frequency, evidence)) {
                withheld = true;
                frequency = null;
            }
            if (duration != null && !supportsMedicationField(name, duration, evidence)) {
                withheld = true;
                duration = null;
            }
            var key = List.of(key(name), key(frequency), key(duration));
            Medication medication = new Medication(name, frequency, duration,
                    facts(row.details(), (value, refs) -> supportsMedicationField(name, value, refs)), null, evidence);
            rows.merge(key, medication, (first, second) ->
                    new Medication(first.name(), first.frequency(), first.duration(),
                            mergeFacts(Stream.concat(first.details().stream(), second.details().stream())),
                            null, mergeEvidence(first.evidence(), second.evidence())));
        }
        List<Fact> notes = facts(raw.notes());
        return new Medications(List.copyOf(rows.values()), withheld ? withReview(notes) : notes);
    }

    private List<Fact> facts(List<Fact> values) {
        return facts(values, (value, evidence) -> true);
    }

    private List<Fact> facts(List<Fact> values, BiPredicate<String, List<Evidence>> supported) {
        List<Fact> facts = new ArrayList<>();
        boolean withheld = false;
        for (Fact fact : present(values)) {
            String label = clean(fact.label());
            String value = clean(fact.value());
            List<Evidence> evidence = grounded(fact.evidence());
            if (label == null || value == null || !supportsNumbers(label + " " + value, evidence)
                    || !supported.test(value, evidence)) {
                withheld = true;
                continue;
            }
            facts.add(new Fact(label, value, null, fact.verify(), evidence));
        }
        if (withheld) facts.add(SOURCE_REVIEW);
        return mergeFacts(facts.stream());
    }

    private static List<Fact> mergeFacts(Stream<Fact> values) {
        Map<List<String>, Fact> unique = new LinkedHashMap<>();
        values.forEach(fact -> unique.merge(List.of(key(fact.label()), key(fact.value())), fact,
                (first, second) -> new Fact(first.label(), first.value(), null, first.verify() || second.verify(),
                        mergeEvidence(first.evidence(), second.evidence()))));
        return List.copyOf(unique.values());
    }

    private static List<Evidence> mergeEvidence(List<Evidence> first, List<Evidence> second) {
        return Stream.concat(first.stream(), second.stream()).distinct().toList();
    }

    private List<Evidence> grounded(List<Evidence> citations) {
        List<Evidence> evidence = new ArrayList<>();
        for (Evidence citation : present(citations)) {
            String ref = clean(citation.ref());
            String quote = clean(citation.quote());
            String source = sources.get(ref);
            if (source == null || quote == null || quote.length() > 240 || MISSING.matcher(quote).matches()
                    || quote.codePoints().noneMatch(Character::isLetterOrDigit)) continue;
            var match = exactWords(quote).matcher(source);
            if (match.find()) evidence.add(new Evidence(ref, match.group()));
        }
        return evidence.stream().distinct().toList();
    }

    /** Literal numeric comparison catches invented lengths, counts, dates and doses in generated prose. */
    private static boolean supportsNumbers(String claim, List<Evidence> evidence) {
        if (evidence.isEmpty()) return false;
        var sourceNumbers = evidence.stream().flatMap(entry -> NUMBERS.matcher(entry.quote()).results())
                .map(number -> number.group()).collect(java.util.stream.Collectors.toSet());
        return NUMBERS.matcher(claim).results().allMatch(number -> sourceNumbers.contains(number.group()));
    }

    private static boolean cites(String phrase, List<Evidence> evidence) {
        Pattern pattern = exactWords(phrase);
        return evidence.stream().anyMatch(entry -> pattern.matcher(entry.quote()).find());
    }

    private boolean supportsMedicationField(String name, String value, List<Evidence> evidence) {
        Pattern drug = exactWords(name);
        Pattern field = exactWords(value);
        return evidence.stream().anyMatch(entry -> field.matcher(entry.quote()).find()
                && (drug.matcher(entry.quote()).find()
                        || drug.matcher(Objects.toString(questions.get(entry.ref()), "")).find()));
    }

    private static Pattern exactWords(String phrase) {
        String before = Character.isDigit(phrase.codePointAt(0))
                ? "(?<![\\p{L}\\p{N}.])(?<!\\d,)" : "(?<![\\p{L}\\p{N}])";
        String after = Character.isDigit(phrase.codePointBefore(phrase.length()))
                ? "(?![\\p{L}\\p{N}]|[.,]\\d)" : "(?![\\p{L}\\p{N}])";
        return Pattern.compile(before + Pattern.quote(phrase) + after,
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }

    private static List<Fact> withReview(List<Fact> details) {
        return Stream.concat(details.stream(), Stream.of(SOURCE_REVIEW)).distinct().toList();
    }

    private static <T> List<T> present(List<T> items) {
        return items == null ? List.of() : items.stream().filter(Objects::nonNull).toList();
    }

    private static String key(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT);
    }

    private static String clean(String text) {
        if (text == null) return null;
        String condensed = SPACES.matcher(text).replaceAll(" ").strip();
        return condensed.isEmpty() ? null : condensed;
    }
}
