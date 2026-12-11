package com.medibrief.config;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeSet;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.audio.transcription.TranscriptionModel;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.openai.OpenAiAudioTranscriptionModel;
import org.springframework.ai.openai.OpenAiAudioTranscriptionOptions;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.ai.openai.api.OpenAiAudioApi;
import org.springframework.ai.openai.api.ResponseFormat;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.web.client.RestClient;

import com.medibrief.ai.ProviderErrorHandler;

/**
 * Builds the AI clients from the "ai:" section of application.yml.
 *
 * Groq and DeepSeek offer OpenAI-compatible APIs, so each agent gets Spring AI's
 * OpenAI client pointed at its own provider (base URL + key) with its own model and
 * options. Agents receive their client by name, e.g. {@code @Qualifier("summaryChatClient")}.
 *
 * At startup this logs which provider and model each agent uses (never the key), and
 * stops with a clear message if a provider's key is missing.
 *
 * @EnableAsync turns on @Async, used so report extraction runs in the background.
 */
@Configuration
@EnableAsync
@EnableConfigurationProperties(AiProperties.class)
public class AiProvidersConfig {

    private static final Logger log = LoggerFactory.getLogger(AiProvidersConfig.class);

    /** Retries are done by our RateLimitRetry (it reads retry-after), so Spring AI must not retry too. */
    private static final RetryTemplate NO_RETRY = RetryTemplate.builder().maxAttempts(1).build();

    private final AiProperties ai;

    public AiProvidersConfig(AiProperties ai) {
        this.ai = ai;
        checkKeys();
        logAgents();
    }

    // ---- chat clients, one per agent ----

    @Bean
    public ChatModel reportExtractionChatModel() {
        return chatModel(ai.agents().reportExtraction(), 0.0);
    }

    @Bean
    public ChatModel reportExtractionFallbackChatModel() {
        return chatModel(ai.agents().reportExtractionFallback(), 0.0);
    }

    @Bean
    public ChatModel summaryChatModel() {
        return chatModel(ai.agents().summary(), 0.2);
    }

    @Bean
    public ChatModel followUpChatModel() {
        return chatModel(ai.agents().followUp(), 0.2);
    }

    @Bean
    public ChatModel followUpFallbackChatModel() {
        return chatModel(ai.agents().followUpFallback(), 0.2);
    }

    @Bean
    public ChatModel formatterChatModel() {
        return chatModel(ai.agents().formatter(), 0.2);
    }

    @Bean
    public ChatClient reportExtractionChatClient(@Qualifier("reportExtractionChatModel") ChatModel model) {
        return ChatClient.create(model);
    }

    @Bean
    public ChatClient reportExtractionFallbackChatClient(
            @Qualifier("reportExtractionFallbackChatModel") ChatModel model) {
        return ChatClient.create(model);
    }

    @Bean
    public ChatClient summaryChatClient(@Qualifier("summaryChatModel") ChatModel model) {
        return ChatClient.create(model);
    }

    @Bean
    public ChatClient followUpChatClient(@Qualifier("followUpChatModel") ChatModel model) {
        return ChatClient.create(model);
    }

    @Bean
    public ChatClient followUpFallbackChatClient(@Qualifier("followUpFallbackChatModel") ChatModel model) {
        return ChatClient.create(model);
    }

    @Bean
    public ChatClient formatterChatClient(@Qualifier("formatterChatModel") ChatModel model) {
        return ChatClient.create(model);
    }

    // ---- speech-to-text ----

    /** Groq's Whisper, through Spring AI's OpenAI transcription client (POST /v1/audio/transcriptions). */
    @Bean
    public TranscriptionModel transcriptionModel() {
        AiProperties.Agent agent = ai.agents().transcription();
        AiProperties.Provider provider = ai.provider(agent.provider());
        OpenAiAudioApi api = OpenAiAudioApi.builder()
                .baseUrl(provider.baseUrl())
                .apiKey(provider.apiKey())
                .restClientBuilder(restClient())
                .responseErrorHandler(new ProviderErrorHandler(agent.provider()))
                .build();
        OpenAiAudioTranscriptionOptions options = OpenAiAudioTranscriptionOptions.builder()
                .model(agent.model())
                .language(agent.language())
                .responseFormat(OpenAiAudioApi.TranscriptResponseFormat.JSON)
                .temperature(0f)
                .build();
        return new OpenAiAudioTranscriptionModel(api, options, NO_RETRY);
    }

    // ---- helpers ----

    private ChatModel chatModel(AiProperties.Agent agent, double temperature) {
        return chatModel(agent, temperature, restClient());
    }

    ChatModel chatModel(AiProperties.Agent agent, double temperature, RestClient.Builder transport) {
        AiProperties.Provider provider = ai.provider(agent.provider());
        OpenAiApi.Builder api = OpenAiApi.builder()
                .baseUrl(provider.baseUrl())
                .apiKey(provider.apiKey())
                .restClientBuilder(transport)
                .responseErrorHandler(new ProviderErrorHandler(agent.provider()));
        if (provider.completionsPath() != null) {
            api.completionsPath(provider.completionsPath());
        }

        // JSON mode: the provider only returns a JSON object, which we parse into a record.
        OpenAiChatOptions.Builder options = OpenAiChatOptions.builder()
                .model(agent.model())
                .temperature(temperature)
                .responseFormat(ResponseFormat.builder().type(ResponseFormat.Type.JSON_OBJECT).build());
        if (agent.maxOutputTokens() != null) {
            options.maxTokens(agent.maxOutputTokens());
        }
        if ("deepseek".equals(agent.provider())) {
            // Use the budget for the JSON response, including when retrying an empty response.
            options.extraBody(Map.of("thinking", Map.of("type", "disabled")));
        } else if (agent.reasoningEffort() != null && !agent.reasoningEffort().isBlank()) {
            options.reasoningEffort(agent.reasoningEffort());
        }
        return OpenAiChatModel.builder()
                .openAiApi(api.build())
                .defaultOptions(options.build())
                .retryTemplate(NO_RETRY)
                .build();
    }

    /** Timeouts, so a stuck provider cannot hang a patient's request forever. */
    private static RestClient.Builder restClient() {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build());
        factory.setReadTimeout(Duration.ofSeconds(120));
        return RestClient.builder().requestFactory(factory);
    }

    private Map<String, AiProperties.Agent> agents() {
        Map<String, AiProperties.Agent> m = new LinkedHashMap<>();
        m.put("transcription", ai.agents().transcription());
        m.put("report-extraction", ai.agents().reportExtraction());
        m.put("report-extraction-fallback", ai.agents().reportExtractionFallback());
        m.put("summary", ai.agents().summary());
        m.put("follow-up", ai.agents().followUp());
        m.put("follow-up-fallback", ai.agents().followUpFallback());
        m.put("formatter", ai.agents().formatter());
        return m;
    }

    /** Fail fast: a missing key would otherwise only show up when a patient starts a visit. */
    private void checkKeys() {
        Map<String, TreeSet<String>> usedBy = new LinkedHashMap<>();
        agents().forEach((name, agent) -> {
            if (agent == null || agent.provider() == null || agent.provider().isBlank()
                    || agent.model() == null || agent.model().isBlank()) {
                throw new IllegalStateException("AI agent '" + name + "' needs a provider and a model in application.yml");
            }
            usedBy.computeIfAbsent(agent.provider(), p -> new TreeSet<>()).add(name);
        });
        usedBy.forEach((providerName, agentNames) -> {
            AiProperties.Provider provider = ai.provider(providerName);
            if (provider.apiKey() == null || provider.apiKey().isBlank()) {
                throw new IllegalStateException("Missing API key for AI provider '" + providerName + "' (used by "
                        + String.join(", ", agentNames) + "). Set " + providerName.toUpperCase() + "_API_KEY in backend/.env.");
            }
        });
    }

    private void logAgents() {
        agents().forEach((name, a) -> log.info("AI agent {} -> {} / {}{}{}", name, a.provider(), a.model(),
                a.maxOutputTokens() == null ? "" : " (max " + a.maxOutputTokens() + " output tokens)",
                a.reasoningEffort() == null ? "" : " (reasoning effort " + a.reasoningEffort() + ")"));
    }
}
