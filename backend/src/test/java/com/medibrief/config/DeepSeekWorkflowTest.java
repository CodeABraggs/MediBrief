package com.medibrief.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.content.Media;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.util.MimeTypeUtils;
import org.springframework.web.client.RestClient;

import com.medibrief.support.FakeLlm;

class DeepSeekWorkflowTest {

    @Test
    void deepSeekKeySwitchesThePrimaryWorkflowAndPreservesWhisperAndFallbacks() {
        AiProperties legacy = FakeLlm.properties(null);
        AiProperties ai = properties(null, "fixture-key");

        assertThat(ai.agents().transcription()).isEqualTo(legacy.agents().transcription());
        assertThat(ai.agents().reportExtractionFallback()).isEqualTo(legacy.agents().reportExtractionFallback());
        assertThat(ai.agents().followUpFallback()).isEqualTo(legacy.agents().followUpFallback());
        assertThat(ai.agents().followUp().maxQuestions()).isEqualTo(legacy.agents().followUp().maxQuestions());
        assertThat(List.of(ai.agents().reportExtraction(), ai.agents().summary(), ai.agents().followUp(), ai.agents().formatter()))
                .allSatisfy(agent -> {
                    assertThat(agent.provider()).isEqualTo("deepseek");
                    assertThat(agent.model()).isEqualTo("deepseek-flash");
                });
        assertThatCode(() -> new AiProvidersConfig(ai)).doesNotThrowAnyException();
    }

    @Test
    void blankFlagUsesAutomaticSelectionAndExplicitFlagsStillWork() {
        var source = new MapConfigurationPropertySource(Map.of("ai.deepseek-workflow.enabled", "",
                "ai.deepseek-workflow.model", "deepseek-flash"));
        var auto = new Binder(source).bind("ai.deepseek-workflow", Bindable.of(AiProperties.DeepSeekWorkflow.class)).get();
        assertThat(auto.enabled()).isNull();
        AiProperties groqOnly = properties(auto.enabled(), "");
        assertThat(groqOnly.agents()).isEqualTo(FakeLlm.properties(null).agents());
        assertThatCode(() -> new AiProvidersConfig(groqOnly)).doesNotThrowAnyException();
        assertThat(properties(false, "fixture-key").agents()).isEqualTo(groqOnly.agents());
        assertThatThrownBy(() -> new AiProvidersConfig(properties(true, "")))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("DEEPSEEK_API_KEY");
    }

    @Test
    void multimodalRequestUsesDeepSeekJsonModeWithThinkingDisabled() {
        AiProperties ai = properties(null, "fixture-key");
        RestClient.Builder transport = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(transport).build();
        server.expect(requestTo("https://api.deepseek.com/chat/completions"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer fixture-key"))
                .andExpect(jsonPath("$.model").value("deepseek-flash"))
                .andExpect(jsonPath("$.response_format.type").value("json_object"))
                .andExpect(jsonPath("$.thinking.type").value("disabled"))
                .andExpect(jsonPath("$.reasoning_effort").doesNotExist())
                .andExpect(jsonPath("$.max_tokens").value(2000))
                .andExpect(jsonPath("$.messages[1].content[0].text").value("Read the image"))
                .andExpect(jsonPath("$.messages[1].content[1].image_url.url", startsWith("data:image/png;base64,")))
                .andRespond(withSuccess("""
                        {"id":"sample","object":"chat.completion","model":"deepseek-flash","created":1,
                         "choices":[{"index":0,"message":{"role":"assistant","content":"{\\"answer\\":\\"ok\\"}"},
                                     "finish_reason":"stop"}],
                         "usage":{"prompt_tokens":20,"completion_tokens":5,"total_tokens":25}}
                        """, MediaType.APPLICATION_JSON));

        var model = new AiProvidersConfig(ai).chatModel(ai.agents().reportExtraction(), 0.0, transport);
        var image = new Media(MimeTypeUtils.IMAGE_PNG, new ByteArrayResource(new byte[] {1, 2, 3}));
        var prompt = new Prompt(List.of(new SystemMessage("Return JSON"),
                UserMessage.builder().text("Read the image").media(List.of(image)).build()));

        var result = model.call(prompt);
        assertThat(result.getResult().getOutput().getText()).isEqualTo("{\"answer\":\"ok\"}");
        assertThat(result.getMetadata().getUsage().getTotalTokens()).isEqualTo(25);
        server.verify();
    }

    private static AiProperties properties(Boolean enabled, String key) {
        var legacy = FakeLlm.properties(null);
        var providers = new HashMap<>(legacy.providers());
        providers.put("deepseek", new AiProperties.Provider("https://api.deepseek.com", "/chat/completions", key, null));
        return new AiProperties(providers, legacy.agents(), legacy.retry(), new AiProperties.DeepSeekWorkflow(enabled, "deepseek-flash"));
    }
}
