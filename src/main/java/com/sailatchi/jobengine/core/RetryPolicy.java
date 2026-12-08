package com.sailatchi.jobengine.core;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.DoubleSupplier;

/**
 * Exponential backoff with jitter: base * 2^(attempt - 1), capped at {@code max},
 * then spread by up to plus or minus {@code jitter} so failed jobs don't all retry at once.
 */
public final class RetryPolicy {

    private final Duration base;
    private final Duration max;
    private final double jitter;
    private final DoubleSupplier random;

    public RetryPolicy(Duration base, Duration max, double jitter) {
        this(base, max, jitter, () -> ThreadLocalRandom.current().nextDouble());
    }

    public RetryPolicy(Duration base, Duration max, double jitter, DoubleSupplier random) {
        if (base.isNegative() || base.isZero()) {
            throw new IllegalArgumentException("base must be positive");
        }
        if (max.compareTo(base) < 0) {
            throw new IllegalArgumentException("max must be at least base");
        }
        if (jitter < 0 || jitter > 1) {
            throw new IllegalArgumentException("jitter must be between 0 and 1");
        }
        this.base = base;
        this.max = max;
        this.jitter = jitter;
        this.random = random;
    }

    /** Delay before the next try, given how many attempts have already been made (1 or more). */
    public Duration backoff(int attemptsMade) {
        if (attemptsMade < 1) {
            throw new IllegalArgumentException("attemptsMade must be at least 1");
        }
        int exponent = Math.min(attemptsMade - 1, 30);
        double raw = base.toMillis() * Math.pow(2, exponent);
        double capped = Math.min(raw, max.toMillis());
        double spread = 1 + jitter * (random.getAsDouble() * 2 - 1);
        return Duration.ofMillis(Math.max(0, Math.round(capped * spread)));
    }
}
