package com.medibrief.ai;

/** An HTTP error response from an AI provider. */
public class ProviderException extends RuntimeException {

    private final String provider;
    private final int status;

    public ProviderException(String provider, int status, String detail) {
        super(provider + " returned HTTP " + status + ": " + detail);
        this.provider = provider;
        this.status = status;
    }

    public String getProvider() {
        return provider;
    }

    public int getStatus() {
        return status;
    }
}
