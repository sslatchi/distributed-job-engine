package com.sailatchi.jobengine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class RetryPolicyTest {

    @Test
    void doublesEachAttemptWithoutJitter() {
        RetryPolicy p = new RetryPolicy(Duration.ofMillis(500), Duration.ofMinutes(5), 0.0, () -> 0.5);
        assertEquals(500, p.backoff(1).toMillis());
        assertEquals(1000, p.backoff(2).toMillis());
        assertEquals(2000, p.backoff(3).toMillis());
        assertEquals(4000, p.backoff(4).toMillis());
    }

    @Test
    void capsAtMaximum() {
        RetryPolicy p = new RetryPolicy(Duration.ofSeconds(1), Duration.ofSeconds(10), 0.0, () -> 0.5);
        assertEquals(10_000, p.backoff(5).toMillis());
        assertEquals(10_000, p.backoff(60).toMillis());
    }

    @Test
    void jitterStaysWithinBounds() {
        RetryPolicy low = new RetryPolicy(Duration.ofSeconds(1), Duration.ofMinutes(1), 0.2, () -> 0.0);
        RetryPolicy high = new RetryPolicy(Duration.ofSeconds(1), Duration.ofMinutes(1), 0.2, () -> 0.999999);
        assertEquals(800, low.backoff(1).toMillis());
        assertTrue(high.backoff(1).toMillis() <= 1200);
        assertTrue(high.backoff(1).toMillis() >= 1199);
    }

    @Test
    void rejectsBadArguments() {
        assertThrows(IllegalArgumentException.class, () -> new RetryPolicy(Duration.ZERO, Duration.ofSeconds(1), 0));
        assertThrows(IllegalArgumentException.class,
                () -> new RetryPolicy(Duration.ofSeconds(2), Duration.ofSeconds(1), 0));
        assertThrows(IllegalArgumentException.class,
                () -> new RetryPolicy(Duration.ofSeconds(1), Duration.ofSeconds(2), 1.5));
        RetryPolicy p = new RetryPolicy(Duration.ofSeconds(1), Duration.ofSeconds(2), 0);
        assertThrows(IllegalArgumentException.class, () -> p.backoff(0));
    }
}
