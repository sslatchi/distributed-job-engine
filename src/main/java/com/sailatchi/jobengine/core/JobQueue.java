package com.sailatchi.jobengine.core;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Carries job ids between processes. It may deliver an id more than once;
 * {@link JobStore#claim} makes duplicates harmless.
 */
public interface JobQueue {

    void enqueue(UUID id);

    /** Blocks up to {@code timeout} for the next ready job id. */
    Optional<UUID> poll(Duration timeout) throws InterruptedException;

    /** Holds the id back until {@code runAt}, then {@link #promoteDue} moves it to the ready queue. */
    void scheduleRetry(UUID id, Instant runAt);

    /** Moves every delayed id that is due into the ready queue. Returns how many moved. */
    int promoteDue(Instant now);

    long readySize();

    long delayedSize();
}
