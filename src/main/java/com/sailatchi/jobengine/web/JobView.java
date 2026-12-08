package com.sailatchi.jobengine.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sailatchi.jobengine.core.Job;
import com.sailatchi.jobengine.core.JobStatus;
import java.time.Instant;
import java.util.UUID;

/** API shape of a job: the payload is returned as JSON rather than as an escaped string. */
public record JobView(
        UUID id,
        String type,
        JsonNode payload,
        JobStatus status,
        int attempts,
        int maxAttempts,
        String lastError,
        String result,
        String workerId,
        Instant createdAt,
        Instant updatedAt,
        Instant nextRunAt,
        Instant completedAt) {

    static JobView of(Job j, ObjectMapper json) {
        JsonNode payload;
        try {
            payload = json.readTree(j.payload());
        } catch (Exception e) {
            payload = json.getNodeFactory().textNode(j.payload());
        }
        return new JobView(j.id(), j.type(), payload, j.status(), j.attempts(), j.maxAttempts(), j.lastError(),
                j.result(), j.workerId(), j.createdAt(), j.updatedAt(), j.nextRunAt(), j.completedAt());
    }
}
