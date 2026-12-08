package com.sailatchi.jobengine.core;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * Background repair work. Safe to run on every node at once: each step is a
 * conditional update or an idempotent enqueue.
 */
public final class Maintenance {

    private static final Logger LOG = Logger.getLogger(Maintenance.class.getName());
    private static final int BATCH = 200;

    private final JobStore store;
    private final JobQueue queue;
    private final Clock clock;
    private final Duration runningLease;
    private final Duration orphanGrace;

    /**
     * @param runningLease how long a job may stay RUNNING before its worker is presumed dead
     * @param orphanGrace  how long a runnable job may sit untouched before it is enqueued again
     */
    public Maintenance(JobStore store, JobQueue queue, Clock clock, Duration runningLease, Duration orphanGrace) {
        this.store = store;
        this.queue = queue;
        this.clock = clock;
        this.runningLease = runningLease;
        this.orphanGrace = orphanGrace;
    }

    /** Moves retries whose backoff has passed into the ready queue. Run often (every second or less). */
    public int promoteDueRetries() {
        return queue.promoteDue(clock.instant());
    }

    /** Recovers jobs from crashed workers and lost queue entries. Run every few seconds. */
    public int reap() {
        Instant now = clock.instant();
        int fixed = 0;

        for (Job job : store.findStaleRunning(now.minus(runningLease), BATCH)) {
            if (!job.hasAttemptsLeft()) {
                if (store.markDead(job.id(), "Worker stopped responding on the final attempt", now)) {
                    fixed++;
                }
            } else if (store.requeueStale(job.id(), now.minus(runningLease), now)) {
                queue.enqueue(job.id());
                fixed++;
            }
        }

        for (UUID id : store.findOrphaned(now.minus(orphanGrace), BATCH)) {
            queue.enqueue(id); // duplicates are fine; claim() lets only one through
            fixed++;
        }

        if (fixed > 0) {
            int count = fixed;
            LOG.info(() -> "Maintenance re-queued or closed " + count + " jobs");
        }
        return fixed;
    }
}
