package com.medibrief.ai;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import org.springframework.http.HttpMethod;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.ResponseErrorHandler;

/**
 * Turns an error response from Groq or Gemini into one of our own exceptions:
 * <ul>
 *   <li>429 (rate limit) and 5xx (busy / overloaded) become {@link ProviderBusyException},
 *       including the {@code retry-after} header if the provider sent one;</li>
 *   <li>any other error (bad request, wrong key...) becomes {@link ProviderException}.</li>
 * </ul>
 * Spring AI's own handler would lose the retry-after header, so we use this one instead.
 */
public class ProviderErrorHandler implements ResponseErrorHandler {

    private final String provider;

    public ProviderErrorHandler(String provider) {
        this.provider = provider;
    }

    @Override
    public boolean hasError(ClientHttpResponse response) throws IOException {
        return response.getStatusCode().isError();
    }

    @Override
    public void handleError(URI url, HttpMethod method, ClientHttpResponse response) throws IOException {
        int status = response.getStatusCode().value();
        String body = shorten(new String(response.getBody().readAllBytes(), StandardCharsets.UTF_8));
        if (status == 429 || status >= 500) {
            throw new ProviderBusyException(provider, status,
                    parseRetryAfter(response.getHeaders().getFirst("retry-after")), body);
        }
        if (status == 401 || status == 403) {
            throw new ProviderException(provider, status,
                    "the " + provider + " API key was rejected. Check it in backend/.env (" + body + ")");
        }
        throw new ProviderException(provider, status, body);
    }

    /** The header is a number of seconds (both Groq and Gemini send it that way). */
    static Duration parseRetryAfter(String header) {
        if (header == null || header.isBlank()) {
            return null;
        }
        try {
            return Duration.ofMillis(Math.round(Double.parseDouble(header.strip()) * 1000));
        } catch (NumberFormatException e) {
            return null; // an HTTP date or something unexpected: fall back to our own backoff
        }
    }

    private static String shorten(String text) {
        String oneLine = text.replaceAll("\\s+", " ").strip();
        return oneLine.length() <= 300 ? oneLine : oneLine.substring(0, 300) + "...";
    }
}
