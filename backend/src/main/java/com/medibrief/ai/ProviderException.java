package com.medibrief.ai;

/** An error response that waiting will not fix (bad request, rejected key, unknown model...). */
public class ProviderException extends RuntimeException {

    public ProviderException(String provider, int status, String detail) {
        super(provider + " returned HTTP " + status + ": " + detail);
    }
}
