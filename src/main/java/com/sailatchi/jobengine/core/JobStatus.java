package com.sailatchi.jobengine.core;

public enum JobStatus {
    /** Waiting in the ready queue. */
    QUEUED,
    /** Claimed by a worker. */
    RUNNING,
    /** Failed; waiting for its backoff delay before it runs again. */
    RETRY_SCHEDULED,
    /** Finished successfully. */
    SUCCEEDED,
    /** Failed on its last attempt, or failed in a way that retrying cannot fix. */
    DEAD;

    public boolean isTerminal() {
        return this == SUCCEEDED || this == DEAD;
    }
}
