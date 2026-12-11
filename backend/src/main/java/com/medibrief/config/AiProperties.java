package com.medibrief.config;

import java.util.List;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The "ai:" section of application.yml: which providers exist, and which provider
 * and model each agent uses. Nothing about models is hard-coded in Java.
 */
@ConfigurationProperties(prefix = "ai")
public record AiProperties(Map<String, Provider> providers, Agents agents, Retry retry, DeepSeekWorkflow deepseekWorkflow) {

    public AiProperties {
        if (deepseekWorkflow != null && deepseekWorkflow.isActive(providers)) {
            agents = new Agents(agents.transcription(),
                    deepseekWorkflow.useFor(agents.reportExtraction()), agents.reportExtractionFallback(),
                    deepseekWorkflow.useFor(agents.summary()), deepseekWorkflow.useFor(agents.followUp()),
                    agents.followUpFallback(), deepseekWorkflow.useFor(agents.formatter()));
        }
    }

    /** An OpenAI-compatible API. */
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

    public record Agents(Agent transcription, Agent reportExtraction, Agent reportExtractionFallback,
                         Agent summary, Agent followUp, Agent followUpFallback, Agent formatter) {
    }

    public record Retry(List<Integer> backoffSeconds) {
    }

    /** By default, providing a DeepSeek key selects it for the primary chat and vision steps. */
    public record DeepSeekWorkflow(Boolean enabled, String model) {
        private boolean isActive(Map<String, Provider> providers) {
            if (enabled != null) return enabled;
            Provider provider = providers == null ? null : providers.get("deepseek");
            return provider != null && provider.apiKey() != null && !provider.apiKey().isBlank();
        }

        private Agent useFor(Agent agent) {
            if (agent == null) return null;
            return new Agent("deepseek", model, agent.maxOutputTokens(), null, null, agent.maxQuestions());
        }
    }

    public Provider provider(String name) {
        Provider p = providers == null ? null : providers.get(name);
        if (p == null) {
            throw new IllegalStateException("Unknown AI provider '" + name + "' in application.yml (ai.providers)");
        }
        return p;
    }
}
