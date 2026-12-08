package com.sailatchi.jobengine.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.sailatchi.jobengine.config.JobEngineProperties;
import com.sailatchi.jobengine.core.Job;
import com.sailatchi.jobengine.core.JobProcessor;
import com.sailatchi.jobengine.core.JobQueue;
import com.sailatchi.jobengine.core.JobStatus;
import com.sailatchi.jobengine.core.JobStore;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class JobService {

    private final JobStore store;
    private final JobQueue queue;
    private final JobProcessor processor;
    private final JobEngineProperties props;
    private final Clock clock;

    public JobService(JobStore store, JobQueue queue, JobProcessor processor, JobEngineProperties props, Clock clock) {
        this.store = store;
        this.queue = queue;
        this.processor = processor;
        this.props = props;
        this.clock = clock;
    }

    public Job submit(String type, JsonNode payload, Integer maxAttempts) {
        if (!processor.supports(type)) {
            throw new IllegalArgumentException("Unknown job type '" + type + "'. Known types: " + processor.jobTypes());
        }
        int attempts = maxAttempts == null ? props.defaultMaxAttempts() : maxAttempts;
        String body = payload == null || payload.isNull() ? "{}" : payload.toString();
        // Save first, then enqueue. If the enqueue fails, the maintenance sweep
        // finds the QUEUED row and enqueues it again.
        Job job = store.insert(Job.newJob(type, body, attempts, clock.instant()));
        queue.enqueue(job.id());
        return job;
    }

    public Job get(UUID id) {
        return store.find(id).orElseThrow(() -> new NoSuchElementException("Job " + id + " not found"));
    }

    public List<Job> list(JobStatus status, int limit) {
        return store.list(status, Math.max(1, Math.min(limit, 200)));
    }

    public Job retryDead(UUID id) {
        Job job = store.requeueDead(id, clock.instant())
                .orElseThrow(() -> new JobStateException("Only DEAD jobs can be retried"));
        queue.enqueue(job.id());
        return job;
    }

    public Map<String, Object> stats() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("jobs", store.countByStatus());
        out.put("readyQueue", queue.readySize());
        out.put("delayedRetries", queue.delayedSize());
        out.put("jobTypes", processor.jobTypes());
        return out;
    }
}
