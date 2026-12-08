package com.sailatchi.jobengine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MaintenanceTest {

    private MutableClock clock;
    private InMemoryJobStore store;
    private InMemoryJobQueue queue;
    private Maintenance maintenance;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        store = new InMemoryJobStore();
        queue = new InMemoryJobQueue();
        maintenance = new Maintenance(store, queue, clock, Duration.ofMinutes(5), Duration.ofSeconds(30));
    }

    @Test
    void requeuesJobFromCrashedWorker() throws Exception {
        UUID id = store.insert(Job.newJob("x", "{}", 3, clock.instant())).id();
        store.claim(id, "node-a/worker-1", clock.instant()); // the worker then dies

        clock.advance(Duration.ofMinutes(4));
        assertEquals(0, maintenance.reap());

        clock.advance(Duration.ofMinutes(2));
        assertEquals(1, maintenance.reap());
        assertEquals(JobStatus.QUEUED, store.find(id).orElseThrow().status());
        assertEquals(id, queue.poll(Duration.ofMillis(10)).orElseThrow());
    }

    @Test
    void crashedFinalAttemptIsDead() {
        UUID id = store.insert(Job.newJob("x", "{}", 1, clock.instant())).id();
        store.claim(id, "node-a/worker-1", clock.instant());
        clock.advance(Duration.ofMinutes(10));
        maintenance.reap();
        assertEquals(JobStatus.DEAD, store.find(id).orElseThrow().status());
    }

    @Test
    void reEnqueuesJobsWhoseQueueEntryWasLost() throws Exception {
        UUID id = store.insert(Job.newJob("x", "{}", 3, clock.instant())).id(); // never enqueued
        clock.advance(Duration.ofSeconds(31));
        assertEquals(1, maintenance.reap());
        assertEquals(id, queue.poll(Duration.ofMillis(10)).orElseThrow());
    }

    @Test
    void promotesDueRetries() {
        UUID id = UUID.randomUUID();
        queue.scheduleRetry(id, clock.instant().plusSeconds(2));
        assertEquals(0, maintenance.promoteDueRetries());
        clock.advance(Duration.ofSeconds(2));
        assertEquals(1, maintenance.promoteDueRetries());
        assertEquals(1, queue.readySize());
    }
}
