package com.medibrief.agents;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import com.medibrief.ai.AgentCall;
import com.medibrief.ai.PromptLoader;
import com.medibrief.config.AiProperties;
import com.medibrief.visit.dto.ClinicalBrief;

/**
 * Produces the grounded clinical briefing for a visit and supports legacy template previews.
 */
@Service
public class FormatterAgent {

    public static final String NAME = "FormatterAgent";
    private static final String PROMPT = "formatter-agent.md";
    private static final Pattern REPORT_HEADER = Pattern.compile("^Report #(\\d+) \\(file: [^\\r\\n]*\\)\\R");

    /** The JSON the model must return. */
    public record FormatterResult(String formattedSummary, String reasoning) {
    }

    public record BriefResult(ClinicalBrief briefing, String reasoning) {}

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

                COMPLETE SUMMARY (from the Summary Agent, includes facts from the follow-up answers):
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

    public ClinicalBrief brief(Long visitId, PatientContext patient, String completeSummary, List<String> reportTexts,
                               String description, List<QaPair> answers) {
        String profile = patient.sharedHistoryForBrief();
        String input = """
                PATIENT PROFILE [profile] (shared history):
                %s

                SUBMITTED DESCRIPTION [description]:
                %s

                SUBMITTED FOLLOW-UP ANSWERS [answer:N] (use only the answer as the quote):
                %s

                DOCUMENT EXTRACTIONS [report:ID] (use the numeric Report # identifier):
                %s

                COMPLETE SUMMARY (working notes for context only; do not cite):
                %s
                """.formatted(profile, description, QaPair.toPromptText(answers),
                SummaryAgent.formatReports(reportTexts), completeSummary);

        BriefResult result = agentCall.run(new AgentCall.Request(NAME, settings, client, "clinical-brief.md",
                        prompts.load("clinical-brief"), input, List.of(), visitId, null),
                BriefResult.class, BriefResult::reasoning, reply -> {
                    ClinicalBrief brief = reply.briefing();
                    return brief != null && (brief.mainProblem() != null || brief.symptoms() != null
                            || brief.currentMedication() != null || brief.healthHistory() != null);
                });
        Map<String, String> questions = new LinkedHashMap<>();
        for (int index = 0; index < answers.size(); index++) {
            questions.put("answer:" + (index + 1), answers.get(index).question());
        }
        return new BriefGrounding(briefSources(patient.sharedHistoryEvidence(), description, answers, reportTexts),
                questions).apply(result.briefing());
    }

    private static Map<String, String> briefSources(String profile, String description, List<QaPair> answers,
                                                    List<String> reportTexts) {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put("profile", profile);
        sources.put("description", description);
        for (int index = 0; index < answers.size(); index++) {
            sources.put("answer:" + (index + 1), answers.get(index).answer());
        }
        for (String report : reportTexts) {
            var header = REPORT_HEADER.matcher(report);
            if (header.find()) {
                String body = report.substring(header.end());
                if (!body.startsWith("This report could not be read automatically (status:")) {
                    sources.put("report:" + header.group(1), body);
                }
            }
        }
        return sources;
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
