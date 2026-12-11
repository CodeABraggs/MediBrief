package com.medibrief.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.client.MockClientHttpResponse;

class RateLimitRetryTest {

    private final List<Duration> waits = new ArrayList<>();
    private final RateLimitRetry retry = new RateLimitRetry(List.of(2, 4, 8), waits::add);

    /** What our error handler throws for a real 429 response from the provider. */
    private static ProviderBusyException rateLimited(String retryAfterHeader) {
        MockClientHttpResponse response = new MockClientHttpResponse(
                "{\"error\":{\"message\":\"Rate limit reached\"}}".getBytes(), HttpStatus.TOO_MANY_REQUESTS);
        if (retryAfterHeader != null) {
            response.getHeaders().add("retry-after", retryAfterHeader);
        }
        try {
            new ProviderErrorHandler("groq").handleError(URI.create("https://api.groq.com"), HttpMethod.POST, response);
        } catch (ProviderBusyException e) {
            return e;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        throw new AssertionError("429 should become ProviderBusyException");
    }

    @Test
    void waitsForRetryAfterHeaderThenSucceeds() {
        AtomicInteger calls = new AtomicInteger();
        String result = retry.call("test", () -> {
            if (calls.incrementAndGet() == 1) {
                throw rateLimited("3");
            }
            return "ok";
        });
        assertThat(result).isEqualTo("ok");
        assertThat(waits).containsExactly(Duration.ofSeconds(3));
    }

    @Test
    void usesExponentialBackoffWithoutHeaderAndGivesUpAfterThreeRetries() {
        AtomicInteger calls = new AtomicInteger();
        assertThatThrownBy(() -> retry.call("test", () -> {
            calls.incrementAndGet();
            throw rateLimited(null);
        })).isInstanceOf(AiUnavailableException.class).hasMessageContaining("try again");

        assertThat(calls.get()).isEqualTo(4); // first try + 3 retries
        assertThat(waits).containsExactly(Duration.ofSeconds(2), Duration.ofSeconds(4), Duration.ofSeconds(8));
    }

    @Test
    void aVeryLongRetryAfterFailsImmediately() {
        assertThatThrownBy(() -> retry.call("test", () -> {
            throw rateLimited("3600"); // e.g. a daily limit
        })).isInstanceOf(AiUnavailableException.class);
        assertThat(waits).isEmpty();
    }

    @Test
    void otherErrorsAreNotRetried() {
        AtomicInteger calls = new AtomicInteger();
        assertThatThrownBy(() -> retry.call("test", () -> {
            calls.incrementAndGet();
            throw new ProviderException("groq", 400, "bad request");
        })).isInstanceOf(ProviderException.class);
        assertThat(calls.get()).isEqualTo(1);
    }

    @Test
    void wrappedRateLimitErrorsAreFound() {
        AtomicInteger calls = new AtomicInteger();
        retry.call("test", () -> {
            if (calls.incrementAndGet() == 1) {
                throw new RuntimeException("Spring AI wrapper", rateLimited("1"));
            }
            return "ok";
        });
        assertThat(waits).containsExactly(Duration.ofSeconds(1));
    }

    @Test
    void errorHandlerSortsResponses() throws IOException {
        ProviderErrorHandler handler = new ProviderErrorHandler("deepseek");
        MockClientHttpResponse busy = new MockClientHttpResponse("overloaded".getBytes(), HttpStatus.SERVICE_UNAVAILABLE);
        MockClientHttpResponse badKey = new MockClientHttpResponse("invalid key".getBytes(), HttpStatus.UNAUTHORIZED);

        assertThatThrownBy(() -> handler.handleError(URI.create("https://x"), HttpMethod.POST, busy))
                .isInstanceOf(ProviderBusyException.class);
        assertThatThrownBy(() -> handler.handleError(URI.create("https://x"), HttpMethod.POST, badKey))
                .isInstanceOf(ProviderException.class).hasMessageContaining("API key was rejected");
        assertThat(ProviderErrorHandler.parseRetryAfter("2.5")).isEqualTo(Duration.ofMillis(2500));
    }
}
