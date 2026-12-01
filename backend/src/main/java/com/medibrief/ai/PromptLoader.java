package com.medibrief.ai;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * Loads system prompts from src/main/resources/prompts/. Prompts live in files,
 * not Java strings, so they are easy to read, review and change.
 */
@Component
public class PromptLoader {

    private final Map<String, String> cache = new ConcurrentHashMap<>();

    /** load("summary-agent") reads prompts/summary-agent.md */
    public String load(String name) {
        return cache.computeIfAbsent(name, n -> {
            try {
                return new ClassPathResource("prompts/" + n + ".md").getContentAsString(StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new UncheckedIOException("Missing prompt file prompts/" + n + ".md", e);
            }
        });
    }
}
