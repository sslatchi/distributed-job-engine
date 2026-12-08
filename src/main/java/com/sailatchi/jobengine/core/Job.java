package com.sailatchi.jobengine.core;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** An immutable snapshot of a job's persisted state. */
public record Job(
        UUID id,
        String type,
        String payload,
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

    public Job {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(status, "status");
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be at least 1");
        }
    }

    public static Job newJob(String type, String payload, int maxAttempts, Instant now) {
        return new Job(UUID.randomUUID(), type, payload == null ? "{}" : payload, JobStatus.QUEUED,
                0, maxAttempts, null, null, null, now, now, null, null);
    }

    public boolean hasAttemptsLeft() {
        return attempts < maxAttempts;
    }

    Job claimedBy(String worker, Instant now) {
        return new Job(id, type, payload, JobStatus.RUNNING, attempts + 1, maxAttempts, lastError, result,
                worker, createdAt, now, null, completedAt);
    }

    Job succeeded(String output, Instant now) {
        return new Job(id, type, payload, JobStatus.SUCCEEDED, attempts, maxAttempts, lastError, output,
                workerId, createdAt, now, null, now);
    }

    Job retryAt(String error, Instant runAt, Instant now) {
        return new Job(id, type, payload, JobStatus.RETRY_SCHEDULED, attempts, maxAttempts, error, result,
                null, createdAt, now, runAt, null);
    }

    Job dead(String error, Instant now) {
        return new Job(id, type, payload, JobStatus.DEAD, attempts, maxAttempts, error, result, workerId,
                createdAt, now, null, now);
    }

    Job requeued(boolean resetAttempts, Instant now) {
        return new Job(id, type, payload, JobStatus.QUEUED, resetAttempts ? 0 : attempts, maxAttempts,
                lastError, null, null, createdAt, now, null, null);
    }
}
