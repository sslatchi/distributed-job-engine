package com.sailatchi.jobengine.core;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * A fixed set of worker threads in one process. Each thread blocks on the queue,
 * then hands the job id to the {@link JobProcessor}. Run several processes for
 * more capacity: they coordinate through the shared queue and store.
 */
public final class WorkerPool implements AutoCloseable {

    private static final Logger LOG = Logger.getLogger(WorkerPool.class.getName());

    private final JobQueue queue;
    private final JobProcessor processor;
    private final int threads;
    private final String nodeId;
    private final Duration pollTimeout;
    private final Duration shutdownGrace;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicLong processed = new AtomicLong();
    private final List<Thread> workers = new ArrayList<>();

    public WorkerPool(JobQueue queue, JobProcessor processor, int threads, String nodeId) {
        this(queue, processor, threads, nodeId, Duration.ofSeconds(1), Duration.ofSeconds(30));
    }

    public WorkerPool(JobQueue queue, JobProcessor processor, int threads, String nodeId,
                      Duration pollTimeout, Duration shutdownGrace) {
        if (threads < 1) {
            throw new IllegalArgumentException("threads must be at least 1");
        }
        this.queue = queue;
        this.processor = processor;
        this.threads = threads;
        this.nodeId = nodeId;
        this.pollTimeout = pollTimeout;
        this.shutdownGrace = shutdownGrace;
    }

    public synchronized void start() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        for (int i = 1; i <= threads; i++) {
            String workerId = nodeId + "/worker-" + i;
            Thread t = new Thread(() -> loop(workerId), workerId);
            t.setDaemon(false);
            workers.add(t);
            t.start();
        }
        LOG.info(() -> "Started " + threads + " workers on " + nodeId);
    }

    private void loop(String workerId) {
        while (running.get()) {
            try {
                Optional<UUID> next = queue.poll(pollTimeout);
                if (next.isPresent()) {
                    processor.process(next.get(), workerId);
                    processed.incrementAndGet();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (RuntimeException e) {
                // A broken queue or database connection must not kill the worker thread.
                LOG.log(Level.WARNING, workerId + " hit an error; backing off", e);
                sleepQuietly(pollTimeout);
            }
        }
    }

    /** Stops taking new jobs, lets running jobs finish within the grace period, then interrupts. */
    @Override
    public synchronized void close() {
        if (!running.compareAndSet(true, false)) {
            return;
        }
        long deadline = System.nanoTime() + shutdownGrace.toNanos();
        for (Thread t : workers) {
            long left = Math.max(0, deadline - System.nanoTime());
            try {
                t.join(Math.max(1, left / 1_000_000));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        workers.stream().filter(Thread::isAlive).forEach(Thread::interrupt);
        workers.clear();
        LOG.info(() -> "Stopped workers on " + nodeId);
    }

    public boolean isRunning() {
        return running.get();
    }

    public long processedCount() {
        return processed.get();
    }

    public int threadCount() {
        return threads;
    }

    private static void sleepQuietly(Duration d) {
        try {
            Thread.sleep(d.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
