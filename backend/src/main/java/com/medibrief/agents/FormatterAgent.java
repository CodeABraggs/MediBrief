package com.medibrief.agents;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import com.medibrief.ai.AgentCall;
import com.medibrief.ai.PromptLoader;
import com.medibrief.config.AiProperties;

/**
 * FORMATTER AGENT (Groq, openai/gpt-oss-120b by default). The last step.
 *
 * Input:  the doctor's summary template, patient profile, the COMPLETE SUMMARY from the
 *         Summary Agent's second pass (which already contains every follow-up question and
 *         answer), and the RAW report extractions.
 * Output: the final summary in exactly the doctor's format.
 *
 * This is the only place where the doctor's structure is created. Lab values are taken
 * from the raw extractions (not the summary), and SummaryVerifier checks them afterwards.
 */
@Service
public class FormatterAgent {

    public static final String NAME = "FormatterAgent";
    private static final String PROMPT = "formatter-agent.md";

    /** The JSON the model must return. */
    public record FormatterResult(String formattedSummary, String reasoning) {
    }

    private final AgentCall agentCall;
    private final ChatClient client;
    private final AiProperties.Agent settings;
    private final PromptLoader prompts;

    public FormatterAgent(AgentCall agentCall, @Qualifier("formatterChatClient") ChatClient client,
                          AiProperties ai, PromptLoader prompts) {
        this.agentCall = agentCall;
        this.client = client;
        this.settings = ai.agents().formatter();
        this.prompts = prompts;
    }

    /** visitId may be null (template preview): the call is then logged without a visit. */
    public FormatterResult run(Long visitId, String doctorTemplate, PatientContext patient, String completeSummary,
                               List<String> rawReportTexts) {
        String input = """
                DOCTOR'S SUMMARY TEMPLATE:
                %s

                PATIENT PROFILE:
                %s

                COMPLETE SUMMARY (from the Summary Agent, includes the follow-up questions and answers):
                %s

                RAW REPORT EXTRACTIONS (use these for all report values):
                %s
                """.formatted(doctorTemplate, patient.toPromptText(), completeSummary,
                SummaryAgent.formatReports(rawReportTexts));

        FormatterResult result = agentCall.run(new AgentCall.Request(NAME, settings, client, PROMPT,
                        prompts.load("formatter-agent"), input, List.of(), visitId, null),
                FormatterResult.class, FormatterResult::reasoning);
        if (result.formattedSummary() == null || result.formattedSummary().isBlank()) {
            throw new IllegalStateException(NAME + " returned an empty summary");
        }
        return result;
    }

    /**
     * One line for the doctor's queue, whatever template is used: the first line of the
     * section about the complaint ("Chief complaint"), or else about symptoms or history,
     * or else the first section. Bullets, labels like "Main complaint:" and source tags are removed.
     */
    public static String chiefComplaintOf(String formattedSummary) {
        // heading (lower case) -> the first content line under it
        Map<String, String> firstLines = new LinkedHashMap<>();
        String heading = "";
        for (String raw : formattedSummary.split("\\R")) {
            String line = raw.strip();
            if (line.isEmpty()) {
                continue;
            }
            boolean isHeading = line.startsWith("#") || line.matches("^\\d+\\.\\s.*")
                    || (line.startsWith("**") && line.endsWith("**"));
            if (isHeading) {
                heading = line.toLowerCase();
                continue;
            }
            String text = line.replaceFirst("^[-*•]\\s*", "")
                    .replaceAll("\\[[^\\]]*\\]", "")
                    .replace("**", "")
                    .replaceFirst("(?i)^(main|chief)\\s+complaint\\s*:\\s*", "")
                    .strip();
            if (!text.isEmpty()) {
                firstLines.putIfAbsent(heading, text);
            }
        }
        String best = null;
        for (String wanted : List.of("main problem", "complaint", "symptom", "history")) {
            best = firstLines.entrySet().stream().filter(e -> e.getKey().contains(wanted))
                    .map(Map.Entry::getValue).findFirst().orElse(null);
            if (best != null) {
                break;
            }
        }
        if (best == null) {
            best = firstLines.values().stream().findFirst().orElse(null);
        }
        return best == null || best.length() <= 120 ? best : best.substring(0, 117) + "...";
    }
}
