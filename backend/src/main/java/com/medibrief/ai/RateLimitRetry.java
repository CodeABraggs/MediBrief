package com.medibrief.ai;

import java.time.Duration;
import java.util.List;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.medibrief.config.AiProperties;

/**
 * Retries an AI call that failed because the provider is rate-limiting (HTTP 429) or busy (5xx).
 *
 * Wait time: the provider's "retry-after" header if it sent one, otherwise exponential
 * backoff (2 s, 4 s, 8 s by default). After the last retry the step fails gracefully
 * with an {@link AiUnavailableException} whose message can be shown to the patient.
 * Other errors (bad request, wrong key) are not retried: waiting would not help.
 */
@Component
public class RateLimitRetry {

    private static final Logger log = LoggerFactory.getLogger(RateLimitRetry.class);

    /** If the provider asks us to wait longer than this, it is a daily limit: don't block the request. */
    private static final Duration MAX_SINGLE_WAIT = Duration.ofSeconds(60);

    /** Lets tests replace Thread.sleep. */
    public interface Sleeper {
        void sleep(Duration duration) throws InterruptedException;
    }

    private final List<Integer> backoffSeconds;
    private final Sleeper sleeper;

    @Autowired
    public RateLimitRetry(AiProperties properties) {
        this(properties.retry() == null || properties.retry().backoffSeconds() == null
                ? List.of(2, 4, 8) : properties.retry().backoffSeconds(),
                d -> Thread.sleep(d.toMillis()));
    }

    public RateLimitRetry(List<Integer> backoffSeconds, Sleeper sleeper) {
        this.backoffSeconds = backoffSeconds;
        this.sleeper = sleeper;
    }

    public <T> T call(String what, Supplier<T> action) {
        for (int attempt = 0; ; attempt++) {
            try {
                return action.get();
            } catch (RuntimeException e) {
                ProviderBusyException busy = findBusy(e);
                if (busy == null) {
                    throw e;
                }
                Duration wait = busy.getRetryAfter() != null
                        ? busy.getRetryAfter()
                        : Duration.ofSeconds(attempt < backoffSeconds.size() ? backoffSeconds.get(attempt) : 0);
                if (attempt >= backoffSeconds.size() || wait.compareTo(MAX_SINGLE_WAIT) > 0) {
                    throw new AiUnavailableException("The AI service (" + busy.getProvider()
                            + ") is busy or its usage limit has been reached. Please try again in a few minutes.", e);
                }
                log.atLevel(attempt == 0 ? Level.WARN : Level.DEBUG)
                        .log("{} | {} HTTP {} | retry {} of {} in {} s", what, busy.getProvider(),
                                busy.getStatus(), attempt + 1, backoffSeconds.size(), wait.toMillis() / 1000.0);
                sleep(wait);
            }
        }
    }

    private void sleep(Duration wait) {
        try {
            sleeper.sleep(wait);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting to retry", e);
        }
    }

    /** Spring AI may wrap our exception, so look through the causes. */
    private static ProviderBusyException findBusy(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof ProviderBusyException busy) {
                return busy;
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return null;
    }
}
