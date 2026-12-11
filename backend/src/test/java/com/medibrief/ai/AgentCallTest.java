package com.medibrief.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;

import com.medibrief.agentlog.AgentLogService;
import com.medibrief.config.AiProperties;
import com.medibrief.support.FakeLlm;

/** The shared JSON-call logic: parsing, the one correction retry, and the agent log. */
class AgentCallTest {

    record Answer(String answer, String reasoning) {
    }

    private ChatModel model;
    private AgentLogService agentLogs;
    private AgentCall agentCall;
    private AgentCall.Request request;

    @BeforeEach
    void setUp() {
        model = mock(ChatModel.class);
        when(model.getDefaultOptions()).thenReturn(ChatOptions.builder().build());
        agentLogs = mock(AgentLogService.class);
        AiProperties props = FakeLlm.properties(null);
        agentCall = new AgentCall(new RateLimitRetry(List.of(0, 0, 0), d -> { }), new TokenGuard(props, d -> { }), agentLogs);
        request = new AgentCall.Request("TestAgent", props.agents().summary(), ChatClient.create(model),
                "test.md", "You are a test agent.", "the input", List.of(), 7L, null);
    }

    @Test
    void parsesJsonAndLogsProviderModelAndTokens() {
        when(model.call(any(Prompt.class))).thenReturn(FakeLlm.reply("{\"answer\":\"42\",\"reasoning\":\"easy\"}", 100, 20));

        Answer a = agentCall.run(request, Answer.class, Answer::reasoning);

        assertThat(a.answer()).isEqualTo("42");
        AgentLogService.Entry entry = loggedEntry();
        assertThat(entry.success()).isTrue();
        assertThat(entry.provider()).isEqualTo("groq");
        assertThat(entry.model()).isEqualTo("openai/gpt-oss-120b");
        assertThat(entry.reasoning()).isEqualTo("easy");
        assertThat(entry.promptTokens()).isEqualTo(100);
        assertThat(entry.completionTokens()).isEqualTo(20);
        assertThat(entry.totalTokens()).isEqualTo(120);
        assertThat(entry.visitId()).isEqualTo(7L);
    }

    @Test
    void stripsMarkdownCodeFences() {
        when(model.call(any(Prompt.class))).thenReturn(FakeLlm.reply("```json\n{\"answer\":\"ok\"}\n```"));
        assertThat(agentCall.run(request, Answer.class, Answer::reasoning).answer()).isEqualTo("ok");
    }

    @Test
    void malformedAnswerIsRetriedOnceWithACorrection() {
        when(model.call(any(Prompt.class)))
                .thenReturn(FakeLlm.reply("Sure! The answer is 42.", 50, 10))
                .thenReturn(FakeLlm.reply("{\"answer\":\"42\"}", 70, 10));

        Answer a = agentCall.run(request, Answer.class, Answer::reasoning);

        assertThat(a.answer()).isEqualTo("42");
        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(model, times(2)).call(prompts.capture());
        Prompt second = prompts.getAllValues().get(1);
        assertThat(second.getUserMessage().getText()).contains("Return valid JSON only");
        assertThat(second.getInstructions()).hasSize(4); // system, user, the bad answer, the correction

        AgentLogService.Entry entry = loggedEntry();
        assertThat(entry.success()).isTrue();
        assertThat(entry.totalTokens()).isEqualTo(140); // both calls counted
        assertThat(entry.outputText()).contains("Sure! The answer is 42.").contains("AFTER CORRECTION");
    }

    @Test
    void twoMalformedAnswersFailTheStepAndKeepTheRawOutput() {
        when(model.call(any(Prompt.class))).thenReturn(FakeLlm.reply("not json")).thenReturn(FakeLlm.reply("still not json"));

        assertThatThrownBy(() -> agentCall.run(request, Answer.class, Answer::reasoning))
                .isInstanceOf(AgentStepException.class)
                .hasMessageContaining("TestAgent failed");

        AgentLogService.Entry entry = loggedEntry();
        assertThat(entry.success()).isFalse();
        assertThat(entry.outputText()).contains("not json").contains("still not json");
    }

    @Test
    void blankAnswerResendsTheInputWithoutAnEmptyAssistantMessage() {
        when(model.call(any(Prompt.class))).thenReturn(FakeLlm.reply("   ")).thenReturn(FakeLlm.reply("{\"answer\":\"ok\"}"));

        assertThat(agentCall.run(request, Answer.class, Answer::reasoning).answer()).isEqualTo("ok");
        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(model, times(2)).call(prompts.capture());
        Prompt second = prompts.getAllValues().get(1);
        assertThat(second.getInstructions()).hasSize(2);
        assertThat(second.getUserMessage().getText()).contains("the input", "Return valid JSON only");
    }

    @Test
    void providerErrorsAreLoggedAndBecomeAStepFailure() {
        when(model.call(any(Prompt.class))).thenThrow(new ProviderException("groq", 400, "model not found"));

        assertThatThrownBy(() -> agentCall.run(request, Answer.class, Answer::reasoning))
                .isInstanceOf(AgentStepException.class)
                .hasMessageContaining("model not found");
        assertThat(loggedEntry().success()).isFalse();
    }

    private AgentLogService.Entry loggedEntry() {
        ArgumentCaptor<AgentLogService.Entry> captor = ArgumentCaptor.forClass(AgentLogService.Entry.class);
        verify(agentLogs).record(captor.capture());
        return captor.getValue();
    }
}
