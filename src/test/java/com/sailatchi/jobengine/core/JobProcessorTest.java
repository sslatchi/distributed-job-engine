package com.sailatchi.jobengine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class JobProcessorTest {

    private MutableClock clock;
    private InMemoryJobStore store;
    private InMemoryJobQueue queue;
    private final AtomicInteger failuresLeft = new AtomicInteger();
    private JobProcessor processor;

    private final JobHandler flaky = new JobHandler() {
        public String type() { return "flaky"; }
        public String handle(Job job) {
            if (failuresLeft.getAndDecrement() > 0) {
                throw new IllegalStateException("downstream timeout");
            }
            return "done";
        }
    };

    private final JobHandler broken = new JobHandler() {
        public String type() { return "broken"; }
        public String handle(Job job) throws NonRetryableJobException {
            throw new NonRetryableJobException("payload is missing 'to'");
        }
    };

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        store = new InMemoryJobStore();
        queue = new InMemoryJobQueue();
        RetryPolicy noJitter = new RetryPolicy(Duration.ofSeconds(1), Duration.ofMinutes(1), 0, () -> 0.5);
        processor = new JobProcessor(store, queue, List.of(flaky, broken), noJitter, clock);
    }

    private UUID submit(String type, int maxAttempts) {
        Job job = store.insert(Job.newJob(type, "{}", maxAttempts, clock.instant()));
        return job.id();
    }

    @Test
    void successOnFirstTry() {
        UUID id = submit("flaky", 3);
        assertEquals(JobProcessor.Outcome.SUCCEEDED, processor.process(id, "w1"));
        Job job = store.find(id).orElseThrow();
        assertEquals(JobStatus.SUCCEEDED, job.status());
        assertEquals(1, job.attempts());
        assertEquals("done", job.result());
    }

    @Test
    void failureSchedulesRetryWithBackoff() {
        failuresLeft.set(1);
        UUID id = submit("flaky", 3);
        assertEquals(JobProcessor.Outcome.RETRY_SCHEDULED, processor.process(id, "w1"));

        Job job = store.find(id).orElseThrow();
        assertEquals(JobStatus.RETRY_SCHEDULED, job.status());
        assertEquals(clock.instant().plusSeconds(1), job.nextRunAt());
        assertTrue(job.lastError().contains("downstream timeout"));
        assertEquals(1, queue.delayedSize());

        // Not due yet: nothing moves and an early claim is refused.
        assertEquals(0, queue.promoteDue(clock.instant()));
        assertEquals(JobProcessor.Outcome.SKIPPED, processor.process(id, "w2"));

        clock.advance(Duration.ofSeconds(1));
        assertEquals(1, queue.promoteDue(clock.instant()));
        assertEquals(JobProcessor.Outcome.SUCCEEDED, processor.process(id, "w2"));
        assertEquals(2, store.find(id).orElseThrow().attempts());
    }

    @Test
    void lastFailedAttemptGoesToDeadLetter() {
        failuresLeft.set(10);
        UUID id = submit("flaky", 2);
        assertEquals(JobProcessor.Outcome.RETRY_SCHEDULED, processor.process(id, "w1"));
        clock.advance(Duration.ofSeconds(5));
        assertEquals(JobProcessor.Outcome.DEAD, processor.process(id, "w1"));
        Job job = store.find(id).orElseThrow();
        assertEquals(JobStatus.DEAD, job.status());
        assertEquals(2, job.attempts());
        assertTrue(job.completedAt() != null);
    }

    @Test
    void nonRetryableFailureSkipsRetries() {
        UUID id = submit("broken", 5);
        assertEquals(JobProcessor.Outcome.DEAD, processor.process(id, "w1"));
        assertEquals(0, queue.delayedSize());
        assertTrue(store.find(id).orElseThrow().lastError().contains("missing 'to'"));
    }

    @Test
    void unknownTypeIsDead() {
        UUID id = submit("nobody-handles-this", 3);
        assertEquals(JobProcessor.Outcome.DEAD, processor.process(id, "w1"));
    }

    @Test
    void duplicateDeliveryIsSkipped() {
        UUID id = submit("flaky", 3);
        assertEquals(JobProcessor.Outcome.SUCCEEDED, processor.process(id, "w1"));
        assertEquals(JobProcessor.Outcome.SKIPPED, processor.process(id, "w2"));
        assertEquals(1, store.find(id).orElseThrow().attempts());
    }

    @Test
    void deadJobCanBeRequeuedWithFreshAttempts() {
        UUID id = submit("broken", 3);
        processor.process(id, "w1");
        Job requeued = store.requeueDead(id, clock.instant()).orElseThrow();
        assertEquals(JobStatus.QUEUED, requeued.status());
        assertEquals(0, requeued.attempts());
    }
}
