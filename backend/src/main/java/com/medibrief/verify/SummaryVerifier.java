package com.medibrief.verify;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

/**
 * Plain-code safety check (no LLM) that runs after the Formatter Agent.
 *
 * Every number in the final summary that looks like a lab value (a number
 * followed by a lab unit such as g/dL, mg/dL, %, cells/cu mm) must also appear
 * somewhere in the raw report extractions. If not, we add a visible warning such
 * as "Check value: Hb 12 g/dL not found in the reports".
 *
 * Warnings never block the doctor from seeing the summary. They only point at
 * places where the AI may have copied a number wrongly.
 */
@Component
public class SummaryVerifier {

    /** Lab units we check. Longer units come first so "mg/dL" wins over "mg". */
    private static final String UNITS = String.join("|",
            "x\\s?10\\^?\\d+\\s?/\\s?[uµ]l", "cells\\s?/\\s?cu\\.?\\s?mm", "/\\s?cu\\.?\\s?mm", "cells\\s?/\\s?[uµ]l",
            "lakh(?:s)?\\s?/\\s?cu\\.?\\s?mm", "lakhs?",
            "mg\\s?/\\s?dl", "g\\s?/\\s?dl", "g\\s?/\\s?l", "mg\\s?/\\s?l", "mmol\\s?/\\s?l", "[uµ]mol\\s?/\\s?l",
            "meq\\s?/\\s?l", "[uµ]?iu\\s?/\\s?ml", "miu\\s?/\\s?l", "iu\\s?/\\s?l", "u\\s?/\\s?l",
            "ng\\s?/\\s?ml", "pg\\s?/\\s?ml", "ng\\s?/\\s?dl", "mm\\s?/\\s?hr", "fl", "pg", "%");

    private static final Pattern LAB_VALUE = Pattern.compile(
            "(?<![\\d.])(\\d+(?:\\.\\d+)?)\\s*(?:" + UNITS + ")(?![a-z])", Pattern.CASE_INSENSITIVE);
    private static final Pattern ANY_NUMBER = Pattern.compile("(?<![\\d.])\\d+(?:\\.\\d+)?");
    private static final Pattern THOUSANDS_COMMA = Pattern.compile("(\\d),(\\d{3})");
    /** "(ref: 12.0 - 15.0)" as written by ReportExtraction.toReadableText(). */
    private static final Pattern REFERENCE_RANGE = Pattern.compile("\\(ref:[^)]*\\)", Pattern.CASE_INSENSITIVE);
    private static final Pattern STORAGE_HEADER = Pattern.compile("^Report #\\d+ \\(file: [^\\r\\n]*\\)(?:\\R|$)");

    public List<String> verify(String finalSummary, List<String> rawReportTexts) {
        Set<String> reportNumbers = new HashSet<>();
        for (String text : rawReportTexts) {
            // Reference ranges are not results: "Hb 12 g/dL" must not pass just
            // because the range "12.0 - 15.0" contains 12.
            String reportBody = STORAGE_HEADER.matcher(text).replaceFirst("");
            String withoutRanges = REFERENCE_RANGE.matcher(reportBody).replaceAll("");
            Matcher m = ANY_NUMBER.matcher(removeThousandsCommas(withoutRanges));
            while (m.find()) {
                reportNumbers.add(normalise(m.group()));
            }
        }

        Set<String> warnings = new LinkedHashSet<>();
        for (String line : removeThousandsCommas(finalSummary).split("\\R")) {
            // A value the patient told us (e.g. a home sugar reading) is not from a report,
            // so only check lines that are not purely patient statements.
            if (line.contains("[Patient]") && !line.contains("[Report")) {
                continue;
            }
            Matcher m = LAB_VALUE.matcher(line);
            while (m.find()) {
                if (!reportNumbers.contains(normalise(m.group(1)))) {
                    warnings.add("Check value: \"" + m.group().strip() + "\" in \"" + shorten(line.strip())
                            + "\" was not found in the attached reports");
                }
            }
        }
        return new ArrayList<>(warnings);
    }

    /** "10.20" and "10.2" are the same number. */
    private static String normalise(String number) {
        return new BigDecimal(number).stripTrailingZeros().toPlainString();
    }

    private static String removeThousandsCommas(String text) {
        return THOUSANDS_COMMA.matcher(text).replaceAll("$1$2");
    }

    private static String shorten(String line) {
        String clean = line.replaceFirst("^[-*\\s]+", "");
        return clean.length() <= 100 ? clean : clean.substring(0, 97) + "...";
    }
}
