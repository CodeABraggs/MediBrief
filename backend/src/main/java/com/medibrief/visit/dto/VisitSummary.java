package com.medibrief.visit.dto;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/** Shared presentation of the stored final summary for both clients. */
public record VisitSummary(List<Section> sections, List<String> warnings, ClinicalBrief briefing) {
    private static final Pattern HEADING = Pattern.compile("^ {0,3}(#{1,6})\\s+(.+?)\\s*#*\\s*$");
    private static final Pattern LEGACY_HEADING = Pattern.compile("^(?:\\d+[.)]\\s+(.+?)|\\*\\*(.+?)\\*\\*)\\s*:?$");
    private static final Pattern LEGACY_LABEL = Pattern.compile("(?i)^(?:main problem|chief complaint|symptoms|history of (?:the )?present illness|history and current symptoms|current medications?|medications?|lab reports|report summary|key (?:report )?findings|health history|relevant past history|allergies|needs clarification|points to clarify)$");
    private static final Pattern RAW_EXCHANGE = Pattern.compile("(?i)^(?:intake (?:and|&) )?follow[- ]up (?:questions(?: (?:and|&) answers)?|q\\s*(?:&|and)\\s*a)$");

    public record Section(String title, String body) {
    }

    public static VisitSummary from(String markdown, String warnings) {
        if (markdown == null || markdown.isBlank()) {
            return null;
        }
        List<String> warningLines = warnings == null || warnings.isBlank() ? List.of() : warnings.lines().toList();
        ClinicalBrief brief = ClinicalBrief.fromStored(markdown);
        if (brief != null) return new VisitSummary(brief.sections(), warningLines, brief);
        List<Section> sections = new ArrayList<>();
        String[] lines = markdown.split("\\R", -1);
        List<Heading> headings = headings(lines);
        int level = headings.stream().filter(h -> h.level() > 0).mapToInt(Heading::level).min().orElse(0);
        List<Heading> boundaries = headings.stream().filter(h -> h.level() == 0 || h.level() == level).toList();
        int start = 0;
        String title = "Overview";
        for (Heading heading : boundaries) {
            addSection(sections, title, lines, start, heading.line());
            title = heading.title();
            start = heading.line() + 1;
        }
        addSection(sections, title, lines, start, lines.length);
        return new VisitSummary(List.copyOf(sections), warningLines, null);
    }

    private static List<Heading> headings(String[] lines) {
        List<Heading> found = new ArrayList<>();
        String fence = "";
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].strip();
            if (!fence.isEmpty()) {
                char marker = fence.charAt(0);
                if (line.startsWith(fence) && line.chars().allMatch(c -> c == marker)) {
                    fence = "";
                }
                continue;
            }
            if (line.startsWith("```") || line.startsWith("~~~")) {
                char marker = line.charAt(0);
                int count = 3;
                while (count < line.length() && line.charAt(count) == marker) {
                    count++;
                }
                fence = line.substring(0, count);
                continue;
            }
            var markdown = HEADING.matcher(lines[i]);
            var legacy = LEGACY_HEADING.matcher(line);
            if (markdown.matches()) {
                found.add(new Heading(i, markdown.group(1).length(), cleanTitle(markdown.group(2))));
            } else if (legacy.matches()) {
                String title = cleanTitle(legacy.group(1) != null ? legacy.group(1) : legacy.group(2));
                if (LEGACY_LABEL.matcher(title).matches() || RAW_EXCHANGE.matcher(title).matches()) {
                    found.add(new Heading(i, 0, title));
                }
            }
        }
        if (found.size() > 1 && found.getFirst().level() == 1 && found.get(1).level() != 1
                && found.stream().filter(h -> h.level() == 1).count() == 1
                && found.getFirst().title().matches("(?i).*(?:summary|consultation|visit note).*")) {
            Heading documentTitle = found.removeFirst();
            lines[documentTitle.line()] = "";
        }
        removeRawExchanges(lines, found);
        return found;
    }

    private static String cleanTitle(String title) {
        return title.replace("**", "").replaceFirst("^\\d+[.)]\\s+", "").replaceFirst(":$", "").strip();
    }

    private static void removeRawExchanges(String[] lines, List<Heading> headings) {
        for (int i = headings.size() - 1; i >= 0; i--) {
            Heading heading = headings.get(i);
            if (RAW_EXCHANGE.matcher(heading.title()).matches()) {
                int next = i + 1;
                while (next < headings.size() && heading.level() != 0 && headings.get(next).level() > heading.level()) {
                    next++;
                }
                int end = next < headings.size() ? headings.get(next).line() : lines.length;
                Arrays.fill(lines, heading.line(), end, "");
                headings.subList(i, next).clear();
            }
        }
    }

    private static void addSection(List<Section> sections, String title, String[] lines, int start, int end) {
        String body = String.join("\n", Arrays.asList(lines).subList(start, end)).strip();
        if (!body.isEmpty()) {
            sections.add(new Section(title, body));
        }
    }

    private record Heading(int line, int level, String title) {
    }
}
