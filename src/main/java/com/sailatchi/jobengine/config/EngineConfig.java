package com.sailatchi.jobengine.config;

import com.sailatchi.jobengine.core.JobHandler;
import com.sailatchi.jobengine.core.JobProcessor;
import com.sailatchi.jobengine.core.JobQueue;
import com.sailatchi.jobengine.core.JobStore;
import com.sailatchi.jobengine.core.Maintenance;
import com.sailatchi.jobengine.core.RetryPolicy;
import com.sailatchi.jobengine.core.WorkerPool;
import com.sailatchi.jobengine.queue.RedisJobQueue;
import com.sailatchi.jobengine.store.PostgresJobStore;
import java.time.Clock;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

/** Wires the framework-free engine in {@code core} to PostgreSQL, Redis and Spring. */
@Configuration
public class EngineConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    JobStore jobStore(JdbcTemplate jdbc) {
        return new PostgresJobStore(jdbc);
    }

    @Bean
    JobQueue jobQueue(StringRedisTemplate redis, JobEngineProperties props) {
        return new RedisJobQueue(redis, props.redisKeyPrefix());
    }

    @Bean
    RetryPolicy retryPolicy(JobEngineProperties props) {
        JobEngineProperties.Retry r = props.retry();
        return new RetryPolicy(r.base(), r.max(), r.jitter());
    }

    @Bean
    JobProcessor jobProcessor(JobStore store, JobQueue queue, List<JobHandler> handlers,
                              RetryPolicy retryPolicy, Clock clock) {
        return new JobProcessor(store, queue, handlers, retryPolicy, clock);
    }

    @Bean
    Maintenance maintenance(JobStore store, JobQueue queue, Clock clock, JobEngineProperties props) {
        return new Maintenance(store, queue, clock,
                props.maintenance().runningLease(), props.maintenance().orphanGrace());
    }

    /** Only nodes with {@code jobs.worker.enabled=true} run workers, so the API can scale separately. */
    @Bean(initMethod = "start", destroyMethod = "close")
    @ConditionalOnProperty(name = "jobs.worker.enabled", havingValue = "true")
    WorkerPool workerPool(JobQueue queue, JobProcessor processor, JobEngineProperties props) {
        JobEngineProperties.Worker w = props.worker();
        return new WorkerPool(queue, processor, w.threads(), props.nodeId(), w.pollTimeout(), w.shutdownGrace());
    }
}
