package com.medibrief.support;

import java.util.List;
import java.util.Map;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;

import com.medibrief.config.AiProperties;

/** Builds fake model replies and settings, so tests never call a real AI service. */
public final class FakeLlm {

    private FakeLlm() {
    }

    public static ChatResponse reply(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }

    /** A reply that also reports token usage, like the real APIs do. */
    public static ChatResponse reply(String text, int promptTokens, int completionTokens) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))),
                ChatResponseMetadata.builder().usage(new DefaultUsage(promptTokens, completionTokens)).build());
    }

    /** Settings like application.yml's, for unit tests that do not start Spring. */
    public static AiProperties properties(Integer groqTokensPerMinute) {
        AiProperties.Agent groqAgent = new AiProperties.Agent("groq", "openai/gpt-oss-120b", 1200, "low", null, null);
        AiProperties.Agent followUp = new AiProperties.Agent("groq", "openai/gpt-oss-120b", 300, "low", null, 6);
        return new AiProperties(
                Map.of("groq", new AiProperties.Provider("https://groq.test", null, "k", groqTokensPerMinute),
                        "deepseek", new AiProperties.Provider("https://api.deepseek.com", "/chat/completions", "", null)),
                new AiProperties.Agents(
                        new AiProperties.Agent("groq", "whisper-large-v3-turbo", null, null, "en", null),
                        new AiProperties.Agent("groq", "qwen/qwen3.8-27b", 2000, null, null, null),
                        new AiProperties.Agent("groq", "qwen/qwen3.8-27b", 2000, null, null, null),
                        groqAgent, followUp,
                        new AiProperties.Agent("groq", "qwen/qwen3.8-27b", 600, null, null, null), groqAgent),
                new AiProperties.Retry(List.of(0, 0, 0)), null);
    }
}
