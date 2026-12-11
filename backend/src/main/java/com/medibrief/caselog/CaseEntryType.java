package com.medibrief.caselog;

/** What a case-log entry holds, roughly in the order they appear in a visit. */
public enum CaseEntryType {
    /** What the patient said (Whisper transcript) or typed at the start. */
    TRANSCRIPT,
    /** A completed clip, in upload order, for retrying a partially transcribed intake. */
    RECORDING_TRANSCRIPT,
    /** A snapshot of one attached report, as read by the vision model. */
    REPORT_EXTRACTION,
    /** Summary Agent, first pass: transcript + reports. */
    INITIAL_SUMMARY,
    PATIENT_PROFILE,
    CLARIFICATION_PLAN,
    CLARIFICATION_QUESTION,
    QUESTION,
    ANSWER,
    /** The patient changed their description on the review page. */
    DESCRIPTION_EDIT,
    /** The patient changed an answer on the review page: "Q<n>: <new answer>". */
    ANSWER_EDIT,
    /** The patient checked everything and pressed Submit. */
    SUBMITTED,
    /** Summary Agent, second pass: the initial summary with the follow-up Q&A added. */
    UPDATED_SUMMARY,
    /** Formatter Agent: the updated summary in the doctor's template. */
    FINAL_SUMMARY;

    public boolean isQuestion() {
        return this == QUESTION || this == CLARIFICATION_QUESTION;
    }
}
