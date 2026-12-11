package com.medibrief.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.medibrief.support.FakeLlm;

class TokenGuardTest {

    @Test
    void waitsWhenTheMinuteWouldGoOverTheLimit() {
        List<Duration> waits = new ArrayList<>();
        // The fake sleeper cannot move the clock, so the second reserve would loop forever;
        // instead it throws after the first wait so we can see that a wait was requested.
        TokenGuard guard = new TokenGuard(FakeLlm.properties(7000), d -> {
            waits.add(d);
            throw new InterruptedException("stop the test here");
        });

        guard.reserve("groq", 5000);
        try {
            guard.reserve("groq", 3000); // 5000 + 3000 > 7000 within the same minute
        } catch (IllegalStateException expected) {
            // thrown by the fake sleeper
        }
        assertThat(waits).hasSize(1);
        assertThat(waits.get(0)).isGreaterThan(Duration.ofSeconds(50));
    }

    @Test
    void smallCallsAndUnguardedProvidersDoNotWait() {
        List<Duration> waits = new ArrayList<>();
        TokenGuard guard = new TokenGuard(FakeLlm.properties(7000), waits::add);

        TokenGuard.Reservation r = guard.reserve("groq", 3000);
        guard.recordActual("groq", r, 1000); // the call really used fewer tokens
        guard.reserve("groq", 5000);         // 1000 + 5000 fits
        assertThat(guard.reserve("deepseek", 100_000)).isNull(); // no limit configured for DeepSeek
        assertThat(waits).isEmpty();
    }
}
