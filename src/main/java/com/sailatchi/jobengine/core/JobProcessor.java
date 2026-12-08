package com.sailatchi.jobengine.core;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Runs one job end to end: claim, execute, then record success, a retry, or a dead job. */
public final class JobProcessor {

    public enum Outcome { SUCCEEDED, RETRY_SCHEDULED, DEAD, SKIPPED }

    private static final Logger LOG = Logger.getLogger(JobProcessor.class.getName());
    private static final int MAX_ERROR_LENGTH = 2000;

    private final JobStore store;
    private final JobQueue queue;
    private final Map<String, JobHandler> handlers = new HashMap<>();
    private final RetryPolicy retryPolicy;
    private final Clock clock;

    public JobProcessor(JobStore store, JobQueue queue, Collection<? extends JobHandler> handlers,
                        RetryPolicy retryPolicy, Clock clock) {
        this.store = store;
        this.queue = queue;
        this.retryPolicy = retryPolicy;
        this.clock = clock;
        for (JobHandler h : handlers) {
            if (this.handlers.putIfAbsent(h.type(), h) != null) {
                throw new IllegalArgumentException("Two handlers registered for job type " + h.type());
            }
        }
    }

    public boolean supports(String type) {
        return handlers.containsKey(type);
    }

    public java.util.Set<String> jobTypes() {
        return java.util.Collections.unmodifiableSet(handlers.keySet());
    }

    public Outcome process(UUID id, String workerId) {
        Optional<Job> claimed = store.claim(id, workerId, clock.instant());
        if (claimed.isEmpty()) {
            return Outcome.SKIPPED; // duplicate delivery, not due yet, or already finished
        }
        Job job = claimed.get();
        JobHandler handler = handlers.get(job.type());
        if (handler == null) {
            store.markDead(id, "No handler registered for job type '" + job.type() + "'", clock.instant());
            return Outcome.DEAD;
        }

        try {
            String result = handler.handle(job);
            store.markSucceeded(id, result, clock.instant());
            return Outcome.SUCCEEDED;
        } catch (NonRetryableJobException e) {
            store.markDead(id, describe(e), clock.instant());
            return Outcome.DEAD;
        } catch (InterruptedException e) {
            // Shutting down mid-job: give the attempt back to the queue right away.
            Thread.currentThread().interrupt();
            return scheduleRetry(job, "Interrupted during shutdown", clock.instant());
        } catch (Exception e) {
            if (!job.hasAttemptsLeft()) {
                LOG.log(Level.WARNING, "Job {0} failed its last attempt", id);
                store.markDead(id, describe(e), clock.instant());
                return Outcome.DEAD;
            }
            Instant runAt = clock.instant().plus(retryPolicy.backoff(job.attempts()));
            return scheduleRetry(job, describe(e), runAt);
        }
    }

    private Outcome scheduleRetry(Job job, String error, Instant runAt) {
        // Write the database first. If the process dies before the queue write,
        // the maintenance sweep finds the overdue retry and enqueues it again.
        store.markRetry(job.id(), error, runAt, clock.instant());
        queue.scheduleRetry(job.id(), runAt);
        return Outcome.RETRY_SCHEDULED;
    }

    private static String describe(Throwable e) {
        String text = e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage());
        return text.length() > MAX_ERROR_LENGTH ? text.substring(0, MAX_ERROR_LENGTH) : text;
    }
}
