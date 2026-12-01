package com.medibrief.question;

import java.util.List;
import java.util.Optional;

/**
 * The categories a doctor's follow-up questions belong to. The Summary Agent puts every
 * visit in one of them (by its main complaint), and the Follow-up Agent then uses the
 * doctor's questions of that category plus the "general" ones, which apply to every visit.
 *
 * @param id    stored in the database and used by the agents, e.g. "fever"
 * @param title shown on the doctor website
 * @param hint  what kind of visit the category is for
 */
public record QuestionCategory(String id, String title, String hint) {

    public static final String GENERAL = "general";

    public static final List<QuestionCategory> ALL = List.of(
            new QuestionCategory(GENERAL, "General", "Asked in every visit, whatever the complaint"),
            new QuestionCategory("fever", "Fever", "Fever, temperature, chills"),
            new QuestionCategory("cough", "Cough", "Cough, phlegm, breathing trouble"),
            new QuestionCategory("cold", "Cold", "Runny or blocked nose, sneezing, sore throat"),
            new QuestionCategory("headache", "Headache", "Headache, migraine, head pain"),
            new QuestionCategory("stomach-pain", "Stomach pain", "Stomach or abdominal pain, vomiting, loose motions"),
            new QuestionCategory("diabetes-follow-up", "Diabetes follow-up", "Routine diabetes review, sugar readings"));

    public static Optional<QuestionCategory> find(String id) {
        if (id == null) {
            return Optional.empty();
        }
        String wanted = id.strip().toLowerCase();
        return ALL.stream().filter(c -> c.id().equals(wanted)).findFirst();
    }

    /** The category with this id, or "general" when the id is unknown. */
    public static QuestionCategory findOrGeneral(String id) {
        return find(id).orElse(ALL.get(0));
    }

    /** "fever (Fever: Fever, temperature, chills)" lines for a prompt. */
    public static String toPromptText() {
        StringBuilder sb = new StringBuilder();
        for (QuestionCategory c : ALL) {
            sb.append("- ").append(c.id()).append(": ").append(c.hint()).append('\n');
        }
        return sb.toString().strip();
    }
}
