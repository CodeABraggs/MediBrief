package com.medibrief.agents;

import java.util.List;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import com.medibrief.ai.AgentCall;
import com.medibrief.ai.PromptLoader;
import com.medibrief.config.AiProperties;

/**
 * FOLLOW-UP AGENT (Gemini by default). The agent loop.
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
    private final PromptLoader prompts;

    public FollowUpAgent(AgentCall agentCall, @Qualifier("followUpChatClient") ChatClient client,
                         AiProperties ai, PromptLoader prompts) {
        this.agentCall = agentCall;
        this.client = client;
        this.settings = ai.agents().followUp();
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

        FollowUpResult result = agentCall.run(new AgentCall.Request(NAME, settings, client, PROMPT,
                        prompts.load("follow-up-agent"), input, List.of(), visitId, null),
                FollowUpResult.class, FollowUpResult::reasoning);

        // "Not done" but no question means there is nothing to ask: treat it as done.
        if (!result.done() && (result.question() == null || result.question().isBlank())) {
            return new FollowUpResult(true, null, false, result.reasoning());
        }
        return result;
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
