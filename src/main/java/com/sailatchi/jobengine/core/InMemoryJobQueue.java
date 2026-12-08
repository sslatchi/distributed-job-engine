package com.sailatchi.jobengine.core;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.TimeUnit;

/** Single-process queue for tests and local runs. Mirrors the Redis list plus sorted set. */
public final class InMemoryJobQueue implements JobQueue {

    private record Delayed(UUID id, Instant runAt) {}

    private final LinkedBlockingDeque<UUID> ready = new LinkedBlockingDeque<>();
    private final PriorityQueue<Delayed> delayed =
            new PriorityQueue<>((a, b) -> a.runAt().compareTo(b.runAt()));

    @Override
    public void enqueue(UUID id) {
        ready.addFirst(id); // LPUSH
    }

    @Override
    public Optional<UUID> poll(Duration timeout) throws InterruptedException {
        return Optional.ofNullable(ready.pollLast(timeout.toMillis(), TimeUnit.MILLISECONDS)); // BRPOP
    }

    @Override
    public synchronized void scheduleRetry(UUID id, Instant runAt) {
        delayed.add(new Delayed(id, runAt));
    }

    @Override
    public synchronized int promoteDue(Instant now) {
        int moved = 0;
        while (!delayed.isEmpty() && !delayed.peek().runAt().isAfter(now)) {
            enqueue(delayed.poll().id());
            moved++;
        }
        return moved;
    }

    @Override
    public long readySize() {
        return ready.size();
    }

    @Override
    public synchronized long delayedSize() {
        return delayed.size();
    }
}
