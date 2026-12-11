package com.medibrief.agents;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.medibrief.ai.AgentCall;
import com.medibrief.ai.AgentStepException;
import com.medibrief.ai.AiFailure;
import com.medibrief.ai.PromptLoader;
import com.medibrief.config.AiProperties;

/**
 * FOLLOW-UP AGENT. The agent loop.
 *
 * It plays the doctor taking a history. Each call is one turn of OBSERVE -> DECIDE -> ACT:
 *   observe: the Summary Agent's initial summary, the patient's own words, the documents,
 *            all Q&A so far, and the doctor's own questions for this kind of visit
 *   decide:  is anything important still missing?
 *   act:     return ONE next question (the doctor's, or its own), or done = true
 *
 * No question is hard-coded: the doctor's questions come from the database, and the rest
 * the agent works out itself. The backend (VisitOrchestrator), not the model, enforces the
 * maximum number of questions.
 */
@Service
public class FollowUpAgent {

    public static final String NAME = "FollowUpAgent";
    private static final String PROMPT = "follow-up-agent.md";
    private static final Logger log = LoggerFactory.getLogger(FollowUpAgent.class);

    /** The JSON the model must return. fromDoctorList: the question is one of the doctor's own. */
    public record FollowUpResult(boolean done, String question, Boolean fromDoctorList, String reasoning) {
    }

    /** Everything the agent reads in one turn. */
    public record Input(String initialSummary, String transcript, List<String> reportTexts, List<QaPair> qaSoFar,
                        String categoryTitle, List<String> doctorQuestions, int questionsAsked, int maxQuestions) {
    }

    private final AgentCall agentCall;
    private final ChatClient client;
    private final AiProperties.Agent settings;
    private final ChatClient fallbackClient;
    private final AiProperties.Agent fallbackSettings;
    private final boolean fallbackEnabled;
    private final PromptLoader prompts;

    public FollowUpAgent(AgentCall agentCall, @Qualifier("followUpChatClient") ChatClient client,
                         @Qualifier("followUpFallbackChatClient") ChatClient fallbackClient,
                         AiProperties ai, PromptLoader prompts,
                         @Value("${app.visit.follow-up-fallback-enabled}") boolean fallbackEnabled) {
        this.agentCall = agentCall;
        this.client = client;
        this.settings = ai.agents().followUp();
        this.fallbackClient = fallbackClient;
        this.fallbackSettings = ai.agents().followUpFallback();
        this.fallbackEnabled = fallbackEnabled
                && !(settings.provider().equals(fallbackSettings.provider())
                        && settings.model().equals(fallbackSettings.model()));
        this.prompts = prompts;
    }

    public FollowUpResult run(Long visitId, Input in) {
        String input = """
                INITIAL SUMMARY (from the Summary Agent):
                %s

                THE PATIENT'S OWN WORDS:
                %s

                DOCUMENTS (reports, prescriptions, medicine photos):
                %s

                QUESTIONS AND ANSWERS SO FAR:
                %s

                DOCTOR'S OWN QUESTIONS (visit type: %s):
                %s

                Questions asked so far: %d of a maximum of %d. Questions left: %d.
                """.formatted(in.initialSummary(), in.transcript(), SummaryAgent.formatReports(in.reportTexts()),
                QaPair.toPromptText(in.qaSoFar()), in.categoryTitle(), numbered(in.doctorQuestions()),
                in.questionsAsked(), in.maxQuestions(), in.maxQuestions() - in.questionsAsked());

        FollowUpResult result = askWithFallback(visitId, prompts.load("follow-up-agent"), input);

        // "Not done" but no question means there is nothing to ask: treat it as done.
        if (!result.done() && (result.question() == null || result.question().isBlank())) {
            return new FollowUpResult(true, null, false, result.reasoning());
        }
        return result;
    }

    private FollowUpResult askWithFallback(Long visitId, String systemPrompt, String input) {
        try {
            return ask(visitId, systemPrompt, input, settings, client, !fallbackEnabled);
        } catch (AgentStepException primaryFailure) {
            if (!fallbackEnabled || Thread.currentThread().isInterrupted()) {
                throw primaryFailure;
            }
            log.warn("Visit #{} | follow-up | {} | trying {} / {}", visitId, AiFailure.describe(primaryFailure),
                    fallbackSettings.provider(), fallbackSettings.model());
            try {
                return ask(visitId, systemPrompt, input, fallbackSettings, fallbackClient, true);
            } catch (AgentStepException fallbackFailure) {
                fallbackFailure.addSuppressed(primaryFailure);
                throw fallbackFailure;
            }
        }
    }

    private FollowUpResult ask(Long visitId, String systemPrompt, String input,
                               AiProperties.Agent providerSettings, ChatClient chat, boolean retryProviderFailures) {
        return agentCall.run(new AgentCall.Request(NAME, providerSettings, chat, PROMPT,
                        systemPrompt, input, List.of(), visitId, null),
                FollowUpResult.class, FollowUpResult::reasoning, retryProviderFailures);
    }

    private static String numbered(List<String> questions) {
        if (questions.isEmpty()) {
            return "(the doctor has no questions of their own for this kind of visit)";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < questions.size(); i++) {
            sb.append(i + 1).append(". ").append(questions.get(i)).append('\n');
        }
        return sb.toString().strip();
    }
}
