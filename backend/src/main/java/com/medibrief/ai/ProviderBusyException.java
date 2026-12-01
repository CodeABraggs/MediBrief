package com.medibrief.ai;

import java.time.Duration;

/** HTTP 429 (rate limit) or 5xx (busy): worth waiting and trying again. */
public class ProviderBusyException extends RuntimeException {

    private final String provider;
    private final int status;
    private final Duration retryAfter;

    public ProviderBusyException(String provider, int status, Duration retryAfter, String detail) {
        super(provider + " returned HTTP " + status + ": " + detail);
        this.provider = provider;
        this.status = status;
        this.retryAfter = retryAfter;
    }

    public String getProvider() {
        return provider;
    }

    public int getStatus() {
        return status;
    }

    /** The provider's "retry-after" value, or null if it did not send one. */
    public Duration getRetryAfter() {
        return retryAfter;
    }
}
