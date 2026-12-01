package com.medibrief.config;

import java.util.List;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The "ai:" section of application.yml: which providers exist, and which provider
 * and model each agent uses. Nothing about models is hard-coded in Java.
 */
@ConfigurationProperties(prefix = "ai")
public record AiProperties(Map<String, Provider> providers, Agents agents, Retry retry) {

    /** An OpenAI-compatible API (Groq or Gemini). */
    public record Provider(
            String baseUrl,
            String completionsPath,      // null = Spring AI's default /v1/chat/completions
            String apiKey,
            Integer tokensPerMinute) {   // null = no client-side token limit
    }

    /** One agent's settings. Not every field applies to every agent. */
    public record Agent(
            String provider,
            String model,
            Integer maxOutputTokens,
            String reasoningEffort,      // e.g. "low" for gpt-oss reasoning models
            String language,             // transcription only
            Integer maxQuestions) {      // follow-up only
    }

    public record Agents(Agent transcription, Agent reportExtraction, Agent summary, Agent followUp,
                         Agent formatter) {
    }

    public record Retry(List<Integer> backoffSeconds) {
    }

    public Provider provider(String name) {
        Provider p = providers == null ? null : providers.get(name);
        if (p == null) {
            throw new IllegalStateException("Unknown AI provider '" + name + "' in application.yml (ai.providers)");
        }
        return p;
    }
}
