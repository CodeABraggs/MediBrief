package com.medibrief.agents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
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
import com.medibrief.ai.AgentCall;
import com.medibrief.ai.AgentStepException;
import com.medibrief.ai.PromptLoader;
import com.medibrief.ai.RateLimitRetry;
import com.medibrief.ai.TokenGuard;
import com.medibrief.config.AiProperties;
import com.medibrief.support.FakeLlm;

/** Each agent with a mocked model returning sample JSON (no Spring context, no real API). */
class AgentsTest {

    private final AiProperties props = FakeLlm.properties(null);
    private final PatientContext patient = new PatientContext("Test", 40, "Female", null);
    private ChatModel model;
    private AgentCall agentCall;

    @BeforeEach
    void setUp() {
        model = mock(ChatModel.class);
        when(model.getDefaultOptions()).thenReturn(ChatOptions.builder().build());
        agentCall = new AgentCall(new RateLimitRetry(List.of(0, 0, 0), d -> { }),
                new TokenGuard(props, d -> { }), mock(AgentLogService.class));
    }

    @Test
    void summaryAgentReturnsSummaryAndCategory() {
        when(model.call(any(Prompt.class))).thenReturn(FakeLlm.reply("""
                {"summary": "- Fever for 3 days [Patient]", "complaintCategory": "fever", "reasoning": "fever"}"""));
        SummaryAgent agent = new SummaryAgent(agentCall, ChatClient.create(model), props, new PromptLoader());

        SummaryAgent.SummaryResult r = agent.run(1L, patient, "I have fever for 3 days.",
                List.of("Haemoglobin: 10.2 g/dL"));

        assertThat(r.summary()).contains("[Patient]");
        assertThat(r.complaintCategory()).isEqualTo("fever");
        Prompt sent = sentPrompt();
        assertThat(sent.getSystemMessage().getText()).startsWith("You are the Summary Agent")
                .contains("Medicine photos");
        assertThat(sent.getUserMessage().getText()).contains("COMPLAINT CATEGORIES")
                .contains("- fever:").contains("- general:").contains("Haemoglobin: 10.2 g/dL");
    }

    @Test
    void summaryAgentSecondPassAddsTheQuestionsAndCorrections() {
        when(model.call(any(Prompt.class))).thenReturn(FakeLlm.reply("""
                {"summary": "- Fever for 5 days [Patient, corrected]\\n- Chills at night [Answer to Q1]",
                 "reasoning": "Added Q1."}"""));
        SummaryAgent agent = new SummaryAgent(agentCall, ChatClient.create(model), props, new PromptLoader());

        SummaryAgent.UpdateResult r = agent.update(1L, patient, "- Fever for 3 days [Patient]", "Fever for 5 days",
                List.of(new QaPair("Any chills?", "Yes, at night")),
                List.of("The patient corrected their description to: fever for 5 days"));

        assertThat(r.summary()).contains("[Answer to Q1]");
        Prompt sent = sentPrompt();
        assertThat(sent.getSystemMessage().getText()).contains("SECOND pass");
        assertThat(sent.getUserMessage().getText()).contains("INITIAL SUMMARY").contains("Q1: Any chills?")
                .contains("A1: Yes, at night").contains("fever for 5 days").contains("PATIENT'S CURRENT DESCRIPTION");
    }

    @Test
    void followUpAgentReadsTheSummaryDocumentsAndTheDoctorsQuestions() {
        when(model.call(any(Prompt.class))).thenReturn(FakeLlm.reply("""
                {"done": false, "question": "Did you check your temperature?", "fromDoctorList": true,
                 "reasoning": "doctor's question"}"""));
        ChatClient chat = ChatClient.create(model);
        FollowUpAgent agent = new FollowUpAgent(agentCall, chat, chat, props, new PromptLoader(), false);

        FollowUpAgent.FollowUpResult r = agent.run(1L, new FollowUpAgent.Input("- Fever [Patient]",
                "I have fever since Monday", List.of("Report type: MEDICINE\nMedicine pack shows:\n- Dolo 650 mg"),
                List.of(new QaPair("How many days?", "Three")), "Fever",
                List.of("Did you check your temperature at home?"), 1, 6));

        assertThat(r.done()).isFalse();
        assertThat(r.question()).isEqualTo("Did you check your temperature?");
        assertThat(r.fromDoctorList()).isTrue();
        assertThat(sentPrompt().getSystemMessage().getText()).contains("Imagine you are the doctor");
        String input = sentPrompt().getUserMessage().getText();
        assertThat(input).contains("INITIAL SUMMARY (from the Summary Agent)").contains("I have fever since Monday")
                .contains("Dolo 650 mg").contains("Q1: How many days?").contains("A1: Three")
                .contains("DOCTOR'S OWN QUESTIONS (visit type: Fever)")
                .contains("1. Did you check your temperature at home?").contains("Questions left: 5");
    }

    @Test
    void followUpAgentWithEmptyQuestionCountsAsDone() {
        when(model.call(any(Prompt.class))).thenReturn(FakeLlm.reply("{\"done\": false, \"question\": \"\"}"));
        ChatClient chat = ChatClient.create(model);
        FollowUpAgent agent = new FollowUpAgent(agentCall, chat, chat, props, new PromptLoader(), false);

        assertThat(agent.run(1L, new FollowUpAgent.Input("summary", "words", List.of(), List.of(), "General",
                List.of(), 0, 6)).done()).isTrue();
    }

    @Test
    void formatterAgentFollowsTemplateAndGivesAChiefComplaint() {
        when(model.call(any(Prompt.class))).thenReturn(FakeLlm.reply("""
                {"formattedSummary": "### 1. Chief complaint\\n* Fever for 3 days [Patient]\\n### 2. History\\n* Chills [Answer to Q1]",
                 "reasoning": "no contradictions"}"""));
        FormatterAgent agent = new FormatterAgent(agentCall, ChatClient.create(model), props, new PromptLoader());

        FormatterAgent.FormatterResult r = agent.run(1L, "1. Chief complaint\n2. History", patient,
                "- Fever [Patient]\n- Q1: Chills? - Yes [Answer to Q1]", List.of("CBC text"));

        assertThat(r.formattedSummary()).contains("[Answer to Q1]");
        assertThat(FormatterAgent.chiefComplaintOf(r.formattedSummary())).isEqualTo("Fever for 3 days");
        assertThat(sentPrompt().getUserMessage().getText()).contains("COMPLETE SUMMARY")
                .contains("RAW REPORT EXTRACTIONS").contains("CBC text");
    }

    @Test
    void malformedAgentAnswerIsRetriedOnceThenFails() {
        when(model.call(any(Prompt.class))).thenReturn(FakeLlm.reply("I think it is a fever."));
        SummaryAgent agent = new SummaryAgent(agentCall, ChatClient.create(model), props, new PromptLoader());

        assertThatThrownBy(() -> agent.run(1L, patient, "fever", List.of()))
                .isInstanceOf(AgentStepException.class).hasMessageContaining("SummaryAgent");
        org.mockito.Mockito.verify(model, org.mockito.Mockito.times(2)).call(any(Prompt.class));
    }

    private Prompt sentPrompt() {
        ArgumentCaptor<Prompt> captor = ArgumentCaptor.forClass(Prompt.class);
        org.mockito.Mockito.verify(model, org.mockito.Mockito.atLeastOnce()).call(captor.capture());
        return captor.getAllValues().get(0);
    }
}
