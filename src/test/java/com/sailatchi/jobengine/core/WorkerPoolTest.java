package com.sailatchi.jobengine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.Test;

/** Many jobs, several workers, random failures: every job ends exactly once and no job runs twice at once. */
class WorkerPoolTest {

    @Test
    void processesEveryJobToATerminalStateUnderConcurrency() throws Exception {
        InMemoryJobStore store = new InMemoryJobStore();
        InMemoryJobQueue queue = new InMemoryJobQueue();
        Set<UUID> inFlight = ConcurrentHashMap.newKeySet();
        Map<UUID, Integer> runs = new ConcurrentHashMap<>();
        Random random = new Random(42);

        JobHandler handler = new JobHandler() {
            public String type() { return "work"; }
            public String handle(Job job) throws Exception {
                if (!inFlight.add(job.id())) {
                    throw new AssertionError("job " + job.id() + " is running twice at once");
                }
                try {
                    runs.merge(job.id(), 1, Integer::sum);
                    Thread.sleep(1);
                    boolean fail;
                    synchronized (random) {
                        fail = random.nextDouble() < 0.35;
                    }
                    if (fail) {
                        throw new RuntimeException("simulated failure");
                    }
                    return "ok";
                } finally {
                    inFlight.remove(job.id());
                }
            }
        };

        RetryPolicy fast = new RetryPolicy(Duration.ofMillis(2), Duration.ofMillis(20), 0.5);
        JobProcessor processor = new JobProcessor(store, queue, List.of(handler), fast, Clock.systemUTC());
        Maintenance maintenance = new Maintenance(store, queue, Clock.systemUTC(), Duration.ofMinutes(1), Duration.ofMinutes(1));

        int total = 300;
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < total; i++) {
            UUID id = store.insert(Job.newJob("work", "{}", 3, Clock.systemUTC().instant())).id();
            ids.add(id);
            queue.enqueue(id);
            if (i % 7 == 0) {
                queue.enqueue(id); // duplicate delivery must be harmless
            }
        }

        try (WorkerPool pool = new WorkerPool(queue, processor, 6, "test-node",
                Duration.ofMillis(20), Duration.ofSeconds(5))) {
            pool.start();
            long deadline = System.currentTimeMillis() + 20_000;
            while (System.currentTimeMillis() < deadline) {
                maintenance.promoteDueRetries();
                Map<JobStatus, Long> c = store.countByStatus();
                if (c.get(JobStatus.SUCCEEDED) + c.get(JobStatus.DEAD) == total) {
                    break;
                }
                Thread.sleep(5);
            }
        }

        Map<JobStatus, Long> counts = store.countByStatus();
        assertEquals(total, counts.get(JobStatus.SUCCEEDED) + counts.get(JobStatus.DEAD));
        assertTrue(counts.get(JobStatus.DEAD) > 0, "with a 35% failure rate some jobs should exhaust retries");
        for (UUID id : ids) {
            Job job = store.find(id).orElseThrow();
            assertTrue(job.attempts() >= 1 && job.attempts() <= 3, "attempts out of range: " + job.attempts());
            assertEquals(job.attempts(), runs.get(id).intValue());
        }
    }
}
