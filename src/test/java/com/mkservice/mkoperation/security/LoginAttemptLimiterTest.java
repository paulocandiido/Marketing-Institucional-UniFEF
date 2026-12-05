package com.mkservice.mkoperation.security;

import java.time.Clock;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LoginAttemptLimiterTest {

    @Test
    void permitsTenAttemptsAndRejectsTheEleventh() {
        LoginAttemptLimiter limiter = new LoginAttemptLimiter();

        for (int attempt = 0; attempt < 10; attempt++) {
            assertThat(limiter.allow("192.0.2.1", "coordinator")).isTrue();
        }
        assertThat(limiter.allow("192.0.2.1", "coordinator")).isFalse();
    }

    @Test
    void changingTheAccountDoesNotBypassTheAddressLimit() {
        LoginAttemptLimiter limiter = new LoginAttemptLimiter();

        for (int attempt = 0; attempt < 10; attempt++) {
            assertThat(limiter.allow("192.0.2.1", "account" + attempt)).isTrue();
        }
        assertThat(limiter.allow("192.0.2.1", "different-account")).isFalse();
    }

    @Test
    void changingAddressOrUsernameCaseDoesNotBypassTheAccountLimit() {
        LoginAttemptLimiter limiter = new LoginAttemptLimiter();

        for (int attempt = 0; attempt < 10; attempt++) {
            assertThat(limiter.allow("192.0.2." + (attempt + 1), "Coordinator")).isTrue();
        }
        assertThat(limiter.allow("192.0.2.100", " coordinator ")).isFalse();
    }

    @Test
    void fiveMinuteWindowRestoresAccessAtTheBoundary() {
        Clock clock = mock(Clock.class);
        when(clock.millis()).thenReturn(0L);
        LoginAttemptLimiter limiter = new LoginAttemptLimiter(clock);
        for (int attempt = 0; attempt < 10; attempt++) {
            assertThat(limiter.allow("192.0.2.1", "coordinator")).isTrue();
        }

        when(clock.millis()).thenReturn(299_999L);
        assertThat(limiter.allow("192.0.2.1", "coordinator")).isFalse();

        when(clock.millis()).thenReturn(300_000L);
        assertThat(limiter.allow("192.0.2.1", "coordinator")).isTrue();
    }

    @Test
    void changingSpacesCaseOrAddressDoesNotBypassTheSameAccountLimit() {
        LoginAttemptLimiter limiter = new LoginAttemptLimiter();
        for (int attempt = 0; attempt < 10; attempt++) {
            String name = attempt % 2 == 0 ? "  GUILHERME   Moraes " : "guilherme moraes";
            assertThat(limiter.allow("192.0.2." + (attempt + 1), name)).isTrue();
        }
        assertThat(limiter.allow("192.0.2.100", "Guilherme     Moraes")).isFalse();
        assertThat(limiter.allow("192.0.2.101", "guilherme.moraes")).isTrue();
    }
}
