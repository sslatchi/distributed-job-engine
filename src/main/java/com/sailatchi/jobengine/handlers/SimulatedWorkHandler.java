package com.sailatchi.jobengine.handlers;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sailatchi.jobengine.core.Job;
import com.sailatchi.jobengine.core.JobHandler;
import com.sailatchi.jobengine.core.NonRetryableJobException;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Base for the demo handlers. Each one "works" for {@code durationMs} and fails with
 * probability {@code failRate}, both read from the payload, so retries and the
 * dead-letter path are easy to watch. Replace with real handlers in a real system.
 */
abstract class SimulatedWorkHandler implements JobHandler {

    private final ObjectMapper json;

    SimulatedWorkHandler(ObjectMapper json) {
        this.json = json;
    }

    protected abstract String describeResult(JsonNode payload);

    protected void validate(JsonNode payload) throws NonRetryableJobException {
        // Subclasses reject payloads that can never succeed.
    }

    @Override
    public String handle(Job job) throws Exception {
        JsonNode payload;
        try {
            payload = json.readTree(job.payload());
        } catch (Exception e) {
            throw new NonRetryableJobException("Payload is not valid JSON", e);
        }
        validate(payload);

        long duration = payload.path("durationMs").asLong(300);
        double failRate = payload.path("failRate").asDouble(0.0);
        Thread.sleep(Math.max(0, Math.min(duration, 60_000)));

        if (ThreadLocalRandom.current().nextDouble() < failRate) {
            throw new IllegalStateException("Simulated failure on attempt " + job.attempts());
        }
        return describeResult(payload);
    }
}
