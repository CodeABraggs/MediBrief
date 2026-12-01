package com.medibrief.doctor;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

/**
 * The predefined summary templates a doctor can choose from, loaded once at startup
 * from resources/templates/catalog/*.md.
 *
 * Each file has a small header (id, order, title, description), a "---" line, and then
 * the template text that the Formatter Agent follows. To add a template, add a file:
 * no code change. (Doctors cannot write their own templates yet.)
 */
@Component
public class TemplateCatalog {

    /** The template new doctors start with. */
    public static final String DEFAULT_ID = "consultation";

    private static final Pattern SECTION = Pattern.compile("^(?:#{1,3}\\s+|\\d+\\.\\s+)(.+)$", Pattern.MULTILINE);

    /** One template: what the doctor sees in the gallery, and the text given to the Formatter Agent. */
    public record SummaryTemplate(String id, String title, String description, List<String> sections, String content) {
    }

    private final Map<String, SummaryTemplate> templates;

    public TemplateCatalog() {
        List<Map.Entry<Integer, SummaryTemplate>> loaded = new ArrayList<>();
        try {
            for (Resource file : new PathMatchingResourcePatternResolver().getResources("classpath:templates/catalog/consultation.md")) {
                loaded.add(parse(file.getFilename(), file.getContentAsString(StandardCharsets.UTF_8)));
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Could not load the summary templates", e);
        }
        Map<String, SummaryTemplate> byId = new LinkedHashMap<>();
        loaded.stream()
                .sorted(Comparator.comparing(Map.Entry::getKey))
                .forEach(e -> byId.put(e.getValue().id(), e.getValue()));
        if (!byId.containsKey(DEFAULT_ID)) {
            throw new IllegalStateException("templates/catalog must contain the default template '" + DEFAULT_ID + "'");
        }
        this.templates = byId;
    }

    public List<SummaryTemplate> all() {
        return List.copyOf(templates.values());
    }

    public Optional<SummaryTemplate> find(String id) {
        return Optional.ofNullable(id == null ? null : templates.get(id));
    }

    public SummaryTemplate defaultTemplate() {
        return templates.get(DEFAULT_ID);
    }

    private static Map.Entry<Integer, SummaryTemplate> parse(String fileName, String text) {
        int split = text.indexOf("\n---");
        if (split < 0) {
            throw new IllegalStateException("Template " + fileName + " needs a header and a '---' line");
        }
        Map<String, String> header = new LinkedHashMap<>();
        for (String line : text.substring(0, split).split("\\R")) {
            int colon = line.indexOf(':');
            if (colon > 0) {
                header.put(line.substring(0, colon).strip(), line.substring(colon + 1).strip());
            }
        }
        String content = text.substring(text.indexOf('\n', split + 1) + 1).strip();

        List<String> sections = new ArrayList<>();
        Matcher m = SECTION.matcher(content);
        while (m.find()) {
            // "Chief complaint (one line)" -> "Chief complaint"; "1. History..." -> "History..."
            sections.add(m.group(1).replaceAll("\\s*\\(.*\\)\\s*$", "").replaceFirst("^\\d+\\.\\s+", "").strip());
        }
        String id = header.getOrDefault("id", fileName.replace(".md", ""));
        int order = Integer.parseInt(header.getOrDefault("order", "99"));
        return Map.entry(order, new SummaryTemplate(id, header.getOrDefault("title", id),
                header.getOrDefault("description", ""), List.copyOf(sections), content));
    }
}
