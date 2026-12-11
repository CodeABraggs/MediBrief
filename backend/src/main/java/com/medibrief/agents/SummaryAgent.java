package com.medibrief.agents;

import java.util.List;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import com.medibrief.ai.AgentCall;
import com.medibrief.ai.PromptLoader;
import com.medibrief.config.AiProperties;
import com.medibrief.question.QuestionCategory;

/**
 * SUMMARY AGENT (Groq, openai/gpt-oss-120b by default). Runs twice per visit.
 *
 * 1. run():    patient profile + transcript + every attached document (reports, prescriptions,
 *              medicine photos) -> the INITIAL SUMMARY (medicine photos matched to the
 *              prescription) and the complaint category. The Follow-up Agent reads this summary.
 * 2. update(): initial summary + every follow-up question and answer + the patient's
 *              corrections from the review page -> the COMPLETE SUMMARY, which the
 *              Formatter Agent puts into the doctor's template.
 *
 * Each result is appended to the case log once (INITIAL_SUMMARY, UPDATED_SUMMARY), never edited.
 */
@Service
public class SummaryAgent {

    public static final String NAME = "SummaryAgent";
    private static final String PROMPT = "summary-agent.md";
    private static final String UPDATE_PROMPT = "summary-update.md";

    /** The JSON the model must return on the first pass. */
    public record SummaryResult(String summary, String complaintCategory, String reasoning,
                                List<String> clarificationQuestions) {
    }

    /** The JSON the model must return on the second pass. */
    public record UpdateResult(String summary, String reasoning) {
    }

    private final AgentCall agentCall;
    private final ChatClient client;
    private final AiProperties.Agent settings;
    private final PromptLoader prompts;

    public SummaryAgent(AgentCall agentCall, @Qualifier("summaryChatClient") ChatClient client,
                        AiProperties ai, PromptLoader prompts) {
        this.agentCall = agentCall;
        this.client = client;
        this.settings = ai.agents().summary();
        this.prompts = prompts;
    }

    public SummaryResult run(Long visitId, PatientContext patient, String transcript, List<String> reportTexts) {
        String input = """
                PATIENT PROFILE:
                %s

                TRANSCRIPT (the patient's own words):
                %s

                DOCUMENTS (reports, prescriptions, medicine photos):
                %s

                COMPLAINT CATEGORIES (id: what it is for):
                %s
                """.formatted(patient.toPromptText(), transcript, formatReports(reportTexts),
                QuestionCategory.toPromptText());

        SummaryResult result = agentCall.run(new AgentCall.Request(NAME, settings, client, PROMPT,
                        prompts.load("summary-agent"), input, List.of(), visitId, null),
                SummaryResult.class, SummaryResult::reasoning);
        if (result.summary() == null || result.summary().isBlank()) {
            throw new IllegalStateException(NAME + " returned an empty summary");
        }
        return result;
    }

    /** corrections: what the patient changed on the review page, one per line (may be empty). */
    public UpdateResult update(Long visitId, PatientContext patient, String initialSummary, String currentDescription,
                               List<QaPair> qaLog, List<String> corrections) {
        String input = """
                PATIENT PROFILE:
                %s

                INITIAL SUMMARY (your first pass):
                %s

                PATIENT'S CURRENT DESCRIPTION (including any review correction):
                %s

                INTAKE CLARIFICATIONS AND FOLLOW-UP ANSWERS (in order):
                %s

                PATIENT'S CORRECTIONS ON THE REVIEW PAGE:
                %s
                """.formatted(patient.toPromptText(), initialSummary, currentDescription, QaPair.toPromptText(qaLog),
                corrections.isEmpty() ? "(none)" : String.join("\n", corrections));

        UpdateResult result = agentCall.run(new AgentCall.Request(NAME, settings, client, UPDATE_PROMPT,
                        prompts.load("summary-update"), input, List.of(), visitId, null),
                UpdateResult.class, UpdateResult::reasoning);
        if (result.summary() == null || result.summary().isBlank()) {
            throw new IllegalStateException(NAME + " returned an empty updated summary");
        }
        return result;
    }

    static String formatReports(List<String> reportTexts) {
        if (reportTexts.isEmpty()) {
            return "(no documents attached)";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < reportTexts.size(); i++) {
            sb.append("--- Document ").append(i + 1).append(" ---\n").append(reportTexts.get(i).strip()).append("\n\n");
        }
        return sb.toString().strip();
    }
}
