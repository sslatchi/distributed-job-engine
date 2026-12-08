package com.sailatchi.jobengine.store;

import com.sailatchi.jobengine.core.Job;
import com.sailatchi.jobengine.core.JobStatus;
import com.sailatchi.jobengine.core.JobStore;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.RowMapper;

/**
 * Job state in PostgreSQL. Each transition is a single UPDATE guarded by the
 * expected current status, so concurrent workers on different machines are safe
 * without explicit locks.
 */
public class PostgresJobStore implements JobStore {

    private static final String COLUMNS = "id, type, payload::text AS payload, status, attempts, max_attempts, "
            + "last_error, result, worker_id, created_at, updated_at, next_run_at, completed_at";

    private static final RowMapper<Job> ROW = PostgresJobStore::mapRow;

    private final JdbcTemplate jdbc;

    public PostgresJobStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Job insert(Job job) {
        jdbc.update("INSERT INTO jobs (id, type, payload, status, attempts, max_attempts, created_at, updated_at) "
                        + "VALUES (?, ?, ?::jsonb, ?, ?, ?, ?, ?)",
                job.id(), job.type(), job.payload(), job.status().name(), job.attempts(), job.maxAttempts(),
                ts(job.createdAt()), ts(job.updatedAt()));
        return job;
    }

    @Override
    public Optional<Job> find(UUID id) {
        return first(jdbc.query("SELECT " + COLUMNS + " FROM jobs WHERE id = ?", ROW, id));
    }

    @Override
    public Optional<Job> claim(UUID id, String workerId, Instant now) {
        return first(jdbc.query("UPDATE jobs SET status = 'RUNNING', attempts = attempts + 1, worker_id = ?, "
                        + "updated_at = ?, next_run_at = NULL "
                        + "WHERE id = ? AND (status = 'QUEUED' OR (status = 'RETRY_SCHEDULED' AND next_run_at <= ?)) "
                        + "RETURNING " + COLUMNS,
                ROW, workerId, ts(now), id, ts(now)));
    }

    @Override
    public boolean markSucceeded(UUID id, String result, Instant now) {
        return jdbc.update("UPDATE jobs SET status = 'SUCCEEDED', result = ?, updated_at = ?, completed_at = ? "
                + "WHERE id = ? AND status = 'RUNNING'", result, ts(now), ts(now), id) == 1;
    }

    @Override
    public boolean markRetry(UUID id, String error, Instant runAt, Instant now) {
        return jdbc.update("UPDATE jobs SET status = 'RETRY_SCHEDULED', last_error = ?, next_run_at = ?, "
                + "worker_id = NULL, updated_at = ? WHERE id = ? AND status = 'RUNNING'",
                error, ts(runAt), ts(now), id) == 1;
    }

    @Override
    public boolean markDead(UUID id, String error, Instant now) {
        return jdbc.update("UPDATE jobs SET status = 'DEAD', last_error = ?, next_run_at = NULL, updated_at = ?, "
                + "completed_at = ? WHERE id = ? AND status NOT IN ('SUCCEEDED', 'DEAD')",
                error, ts(now), ts(now), id) == 1;
    }

    @Override
    public Optional<Job> requeueDead(UUID id, Instant now) {
        return first(jdbc.query("UPDATE jobs SET status = 'QUEUED', attempts = 0, result = NULL, worker_id = NULL, "
                        + "next_run_at = NULL, completed_at = NULL, updated_at = ? "
                        + "WHERE id = ? AND status = 'DEAD' RETURNING " + COLUMNS,
                ROW, ts(now), id));
    }

    @Override
    public boolean requeueStale(UUID id, Instant runningSince, Instant now) {
        return jdbc.update("UPDATE jobs SET status = 'QUEUED', worker_id = NULL, updated_at = ? "
                + "WHERE id = ? AND status = 'RUNNING' AND updated_at < ?", ts(now), id, ts(runningSince)) == 1;
    }

    @Override
    public List<Job> findStaleRunning(Instant before, int limit) {
        return jdbc.query("SELECT " + COLUMNS + " FROM jobs WHERE status = 'RUNNING' AND updated_at < ? "
                + "ORDER BY updated_at LIMIT ?", ROW, ts(before), limit);
    }

    @Override
    public List<UUID> findOrphaned(Instant before, int limit) {
        return jdbc.query("SELECT id FROM jobs WHERE (status = 'QUEUED' AND updated_at < ?) "
                        + "OR (status = 'RETRY_SCHEDULED' AND next_run_at < ?) ORDER BY updated_at LIMIT ?",
                (rs, n) -> rs.getObject("id", UUID.class), ts(before), ts(before), limit);
    }

    @Override
    public List<Job> list(JobStatus status, int limit) {
        if (status == null) {
            return jdbc.query("SELECT " + COLUMNS + " FROM jobs ORDER BY created_at DESC LIMIT ?", ROW, limit);
        }
        return jdbc.query("SELECT " + COLUMNS + " FROM jobs WHERE status = ? ORDER BY created_at DESC LIMIT ?",
                ROW, status.name(), limit);
    }

    @Override
    public Map<JobStatus, Long> countByStatus() {
        Map<JobStatus, Long> counts = new EnumMap<>(JobStatus.class);
        for (JobStatus s : JobStatus.values()) {
            counts.put(s, 0L);
        }
        jdbc.query("SELECT status, COUNT(*) AS n FROM jobs GROUP BY status",
                (RowCallbackHandler) rs -> counts.put(JobStatus.valueOf(rs.getString("status")), rs.getLong("n")));
        return counts;
    }

    private static Job mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new Job(
                rs.getObject("id", UUID.class),
                rs.getString("type"),
                rs.getString("payload"),
                JobStatus.valueOf(rs.getString("status")),
                rs.getInt("attempts"),
                rs.getInt("max_attempts"),
                rs.getString("last_error"),
                rs.getString("result"),
                rs.getString("worker_id"),
                instant(rs, "created_at"),
                instant(rs, "updated_at"),
                instant(rs, "next_run_at"),
                instant(rs, "completed_at"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp t = rs.getTimestamp(column);
        return t == null ? null : t.toInstant();
    }

    private static Timestamp ts(Instant i) {
        return i == null ? null : Timestamp.from(i);
    }

    private static <T> Optional<T> first(List<T> rows) {
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }
}
