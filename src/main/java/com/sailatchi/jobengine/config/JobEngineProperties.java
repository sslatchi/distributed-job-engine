package com.sailatchi.jobengine.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Settings under {@code jobs.*} in application.yml. Defaults live in application.yml. */
@ConfigurationProperties(prefix = "jobs")
public record JobEngineProperties(
        String nodeId,
        String redisKeyPrefix,
        int defaultMaxAttempts,
        Worker worker,
        Retry retry,
        Maintenance maintenance) {

    public record Worker(boolean enabled, int threads, Duration pollTimeout, Duration shutdownGrace) {}

    public record Retry(Duration base, Duration max, double jitter) {}

    public record Maintenance(Duration runningLease, Duration orphanGrace) {}
}
