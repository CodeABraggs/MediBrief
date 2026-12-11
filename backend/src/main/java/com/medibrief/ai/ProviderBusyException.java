package com.medibrief.ai;

import java.time.Duration;

/** HTTP 429 (rate limit) or 5xx (busy): worth waiting and trying again. */
public class ProviderBusyException extends ProviderException {

    private final Duration retryAfter;

    public ProviderBusyException(String provider, int status, Duration retryAfter, String detail) {
        super(provider, status, detail);
        this.retryAfter = retryAfter;
    }

    /** The provider's "retry-after" value, or null if it did not send one. */
    public Duration getRetryAfter() {
        return retryAfter;
    }
}
