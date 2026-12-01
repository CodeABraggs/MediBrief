package com.medibrief.agents;

import java.util.List;

/** One follow-up question and the patient's answer (answer is null while waiting). */
public record QaPair(String question, String answer) {

    /** Formats the Q&A log for a prompt, numbered in the order it happened. */
    public static String toPromptText(List<QaPair> pairs) {
        if (pairs.isEmpty()) {
            return "(no questions asked yet)";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < pairs.size(); i++) {
            QaPair qa = pairs.get(i);
            sb.append("Q").append(i + 1).append(": ").append(qa.question()).append('\n');
            sb.append("A").append(i + 1).append(": ")
                    .append(qa.answer() == null ? "(not answered yet)" : qa.answer()).append('\n');
        }
        return sb.toString().strip();
    }
}
