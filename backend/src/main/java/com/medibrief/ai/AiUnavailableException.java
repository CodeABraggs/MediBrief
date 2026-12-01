package com.medibrief.ai;

/**
 * The AI service stayed busy or rate-limited after all retries. The message is
 * written so it can be shown to the patient as it is.
 */
public class AiUnavailableException extends RuntimeException {

    public AiUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
