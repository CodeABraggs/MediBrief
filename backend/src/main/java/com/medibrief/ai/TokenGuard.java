package com.medibrief.ai;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.medibrief.config.AiProperties;

/**
 * A simple tokens-per-minute guard (used for Groq, whose free tier allows about 8K
 * tokens/minute for gpt-oss-120b).
 *
 * Before a call we estimate its size (characters / 4 + the maximum answer length).
 * If that would push the last 60 seconds over the provider's limit, we wait until
 * enough older calls have left the window. After the call, the estimate is replaced
 * by the real token count from the response. Providers without a limit are not guarded.
 */
@Component
public class TokenGuard {

    private static final Logger log = LoggerFactory.getLogger(TokenGuard.class);
    private static final long WINDOW_MS = 60_000;

    /** One call inside the window. tokens is updated once the real usage is known. */
    public static final class Reservation {
        private final long timeMs;
        private int tokens;

        Reservation(long timeMs, int tokens) {
            this.timeMs = timeMs;
            this.tokens = tokens;
        }
    }

    private final AiProperties properties;
    private final RateLimitRetry.Sleeper sleeper;
    private final Map<String, Deque<Reservation>> windows = new ConcurrentHashMap<>();

    @Autowired
    public TokenGuard(AiProperties properties) {
        this(properties, d -> Thread.sleep(d.toMillis()));
    }

    public TokenGuard(AiProperties properties, RateLimitRetry.Sleeper sleeper) {
        this.properties = properties;
        this.sleeper = sleeper;
    }

    /** Waits if needed, then records the call. Returns null for providers without a limit. */
    public Reservation reserve(String provider, int estimatedTokens) {
        Integer limit = properties.provider(provider).tokensPerMinute();
        if (limit == null) {
            return null;
        }
        Deque<Reservation> window = windows.computeIfAbsent(provider, p -> new ArrayDeque<>());
        while (true) {
            long waitMs;
            synchronized (window) {
                long now = System.currentTimeMillis();
                while (!window.isEmpty() && window.peekFirst().timeMs <= now - WINDOW_MS) {
                    window.pollFirst();
                }
                int used = window.stream().mapToInt(r -> r.tokens).sum();
                // A call bigger than the whole limit is still allowed when the window is empty.
                if (window.isEmpty() || used + estimatedTokens <= limit) {
                    Reservation r = new Reservation(now, estimatedTokens);
                    window.addLast(r);
                    return r;
                }
                waitMs = window.peekFirst().timeMs + WINDOW_MS - now + 100;
            }
            log.info("{}: waiting {} s to stay under {} tokens/minute", provider, waitMs / 1000, limit);
            try {
                sleeper.sleep(Duration.ofMillis(waitMs));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while waiting for the token limit", e);
            }
        }
    }

    /** Replaces the estimate with the real number of tokens the call used. */
    public void recordActual(String provider, Reservation reservation, Integer actualTokens) {
        if (reservation == null || actualTokens == null || actualTokens <= 0) {
            return;
        }
        Deque<Reservation> window = windows.get(provider);
        synchronized (window) {
            reservation.tokens = actualTokens;
        }
    }
}
