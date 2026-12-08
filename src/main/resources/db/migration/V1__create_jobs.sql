CREATE TABLE jobs (
    id           UUID PRIMARY KEY,
    type         VARCHAR(100) NOT NULL,
    payload      JSONB        NOT NULL DEFAULT '{}'::jsonb,
    status       VARCHAR(20)  NOT NULL,
    attempts     INT          NOT NULL DEFAULT 0,
    max_attempts INT          NOT NULL,
    last_error   TEXT,
    result       TEXT,
    worker_id    VARCHAR(120),
    created_at   TIMESTAMPTZ  NOT NULL,
    updated_at   TIMESTAMPTZ  NOT NULL,
    next_run_at  TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    CONSTRAINT jobs_status_check
        CHECK (status IN ('QUEUED', 'RUNNING', 'RETRY_SCHEDULED', 'SUCCEEDED', 'DEAD')),
    CONSTRAINT jobs_attempts_check
        CHECK (attempts >= 0 AND max_attempts >= 1 AND attempts <= max_attempts)
);

-- Listing by status and the maintenance sweeps both filter on status first.
CREATE INDEX jobs_status_updated_idx ON jobs (status, updated_at);
CREATE INDEX jobs_retry_due_idx ON jobs (next_run_at) WHERE status = 'RETRY_SCHEDULED';
CREATE INDEX jobs_created_idx ON jobs (created_at DESC);
