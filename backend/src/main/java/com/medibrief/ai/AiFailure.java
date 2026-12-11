package com.medibrief.ai;

import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;

import com.medibrief.common.ApiException;

/** A short explanation without provider payloads or patient input. */
public final class AiFailure {

    private AiFailure() {
    }

    public static String describe(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof ProviderException provider) {
                int status = provider.getStatus();
                String reason = switch (status) {
                    case 401, 403 -> "credentials or access rejected";
                    case 404 -> "model or endpoint unavailable";
                    case 429 -> "rate or quota limit reached";
                    default -> status >= 500 ? "provider temporarily unavailable" : "request rejected";
                };
                return provider.getProvider() + " HTTP " + status + " | " + reason + ".";
            }
            if (cause instanceof HttpTimeoutException || cause instanceof SocketTimeoutException) {
                return "The AI provider did not respond in time.";
            }
        }
        if (failure instanceof ApiException
                || (failure instanceof AgentStepException && failure.getCause() == null)) {
            return failure.getMessage();
        }
        return "Processing failed (" + failure.getClass().getSimpleName() + ").";
    }
}
