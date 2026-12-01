package com.medibrief.visit;

/**
 * A visit moves through these statuses in order:
 * CREATED -> TRANSCRIBING -> SUMMARISING -> FOLLOW_UP -> REVIEW -> FORMATTING -> READY.
 * REVIEW waits for the patient to check (and maybe edit) what they told us and press Submit.
 * FAILED can happen at any step.
 */
public enum VisitStatus {
    CREATED,
    TRANSCRIBING,
    SUMMARISING,
    FOLLOW_UP,
    REVIEW,
    FORMATTING,
    READY,
    FAILED
}
