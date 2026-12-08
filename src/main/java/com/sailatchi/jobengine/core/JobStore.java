package com.sailatchi.jobengine.core;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Durable job state. Every state change is a conditional update, so two workers
 * racing on the same job id can never both win.
 */
public interface JobStore {

    Job insert(Job job);

    Optional<Job> find(UUID id);

    /**
     * Atomically moves a runnable job (QUEUED, or RETRY_SCHEDULED whose time has come)
     * to RUNNING and counts the attempt. Empty if the job is missing, already claimed,
     * finished, or not due yet.
     */
    Optional<Job> claim(UUID id, String workerId, Instant now);

    boolean markSucceeded(UUID id, String result, Instant now);

    boolean markRetry(UUID id, String error, Instant runAt, Instant now);

    boolean markDead(UUID id, String error, Instant now);

    /** Puts a DEAD job back in the queue with a fresh set of attempts. */
    Optional<Job> requeueDead(UUID id, Instant now);

    /** Puts a RUNNING job whose worker stopped reporting back in the queue. */
    boolean requeueStale(UUID id, Instant runningSince, Instant now);

    /** RUNNING jobs last touched before {@code before}: their worker probably died. */
    List<Job> findStaleRunning(Instant before, int limit);

    /**
     * Runnable jobs that should already have been picked up: QUEUED and untouched since
     * {@code before}, or RETRY_SCHEDULED and due before {@code before}. Used to repair
     * jobs whose queue entry was lost.
     */
    List<UUID> findOrphaned(Instant before, int limit);

    List<Job> list(JobStatus status, int limit);

    Map<JobStatus, Long> countByStatus();
}
