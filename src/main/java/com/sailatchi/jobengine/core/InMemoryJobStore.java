package com.sailatchi.jobengine.core;

import java.time.Instant;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/** Thread-safe store for tests and local runs. Each transition is one atomic {@code compute}. */
public final class InMemoryJobStore implements JobStore {

    private final ConcurrentHashMap<UUID, Job> jobs = new ConcurrentHashMap<>();

    @Override
    public Job insert(Job job) {
        if (jobs.putIfAbsent(job.id(), job) != null) {
            throw new IllegalStateException("Job " + job.id() + " already exists");
        }
        return job;
    }

    @Override
    public Optional<Job> find(UUID id) {
        return Optional.ofNullable(jobs.get(id));
    }

    @Override
    public Optional<Job> claim(UUID id, String workerId, Instant now) {
        AtomicBoolean won = new AtomicBoolean(false);
        Job after = jobs.computeIfPresent(id, (k, j) -> {
            boolean runnable = j.status() == JobStatus.QUEUED
                    || (j.status() == JobStatus.RETRY_SCHEDULED && !j.nextRunAt().isAfter(now));
            if (!runnable) {
                return j;
            }
            won.set(true);
            return j.claimedBy(workerId, now);
        });
        return won.get() ? Optional.of(after) : Optional.empty();
    }

    @Override
    public boolean markSucceeded(UUID id, String result, Instant now) {
        return transition(id, JobStatus.RUNNING, j -> j.succeeded(result, now));
    }

    @Override
    public boolean markRetry(UUID id, String error, Instant runAt, Instant now) {
        return transition(id, JobStatus.RUNNING, j -> j.retryAt(error, runAt, now));
    }

    @Override
    public boolean markDead(UUID id, String error, Instant now) {
        AtomicBoolean changed = new AtomicBoolean(false);
        jobs.computeIfPresent(id, (k, j) -> {
            if (j.status().isTerminal()) {
                return j;
            }
            changed.set(true);
            return j.dead(error, now);
        });
        return changed.get();
    }

    @Override
    public Optional<Job> requeueDead(UUID id, Instant now) {
        return transition(id, JobStatus.DEAD, j -> j.requeued(true, now)) ? find(id) : Optional.empty();
    }

    @Override
    public boolean requeueStale(UUID id, Instant runningSince, Instant now) {
        AtomicBoolean changed = new AtomicBoolean(false);
        jobs.computeIfPresent(id, (k, j) -> {
            if (j.status() != JobStatus.RUNNING || !j.updatedAt().isBefore(runningSince)) {
                return j;
            }
            changed.set(true);
            return j.requeued(false, now);
        });
        return changed.get();
    }

    @Override
    public List<Job> findStaleRunning(Instant before, int limit) {
        return jobs.values().stream()
                .filter(j -> j.status() == JobStatus.RUNNING && j.updatedAt().isBefore(before))
                .limit(limit).toList();
    }

    @Override
    public List<UUID> findOrphaned(Instant before, int limit) {
        return jobs.values().stream()
                .filter(j -> (j.status() == JobStatus.QUEUED && j.updatedAt().isBefore(before))
                        || (j.status() == JobStatus.RETRY_SCHEDULED && j.nextRunAt().isBefore(before)))
                .map(Job::id).limit(limit).toList();
    }

    @Override
    public List<Job> list(JobStatus status, int limit) {
        return jobs.values().stream()
                .filter(j -> status == null || j.status() == status)
                .sorted(Comparator.comparing(Job::createdAt).reversed())
                .limit(limit).toList();
    }

    @Override
    public Map<JobStatus, Long> countByStatus() {
        Map<JobStatus, Long> counts = new EnumMap<>(JobStatus.class);
        for (JobStatus s : JobStatus.values()) {
            counts.put(s, 0L);
        }
        jobs.values().forEach(j -> counts.merge(j.status(), 1L, Long::sum));
        return counts;
    }

    private boolean transition(UUID id, JobStatus from, java.util.function.UnaryOperator<Job> change) {
        AtomicBoolean changed = new AtomicBoolean(false);
        jobs.computeIfPresent(id, (k, j) -> {
            if (j.status() != from) {
                return j;
            }
            changed.set(true);
            return change.apply(j);
        });
        return changed.get();
    }
}
