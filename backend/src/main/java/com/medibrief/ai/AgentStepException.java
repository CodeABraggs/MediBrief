package com.medibrief.ai;

/**
 * An AI step (agent, extraction or transcription) failed after its retries. It has
 * already been written to the agent log; the visit or report is marked FAILED.
 */
public class AgentStepException extends RuntimeException {

    public AgentStepException(String message, Throwable cause) {
        super(message, cause);
    }
}
