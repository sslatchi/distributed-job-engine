package com.sailatchi.jobengine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/** Runs the whole app against real PostgreSQL and Redis containers. Needs Docker. */
@Testcontainers
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "jobs.worker.enabled=true",
            "jobs.worker.threads=3",
            "jobs.retry.base=100ms",
            "jobs.retry.max=400ms",
            "jobs.maintenance.promote-interval-ms=100"
        })
class JobEngineIntegrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Container
    static GenericContainer<?> redis = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    @DynamicPropertySource
    static void connections(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
    }

    @Autowired
    TestRestTemplate http;

    private String submit(Map<String, Object> body) {
        ResponseEntity<JsonNode> r = http.postForEntity("/jobs", body, JsonNode.class);
        assertEquals(HttpStatus.ACCEPTED, r.getStatusCode());
        return r.getBody().path("id").asText();
    }

    private JsonNode waitFor(String id, String status) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
        JsonNode job = null;
        while (System.nanoTime() < deadline) {
            job = http.getForObject("/jobs/" + id, JsonNode.class);
            if (status.equals(job.path("status").asText())) {
                return job;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("Job " + id + " never reached " + status + ", last seen: " + job);
    }

    @Test
    void jobRunsToSuccess() throws Exception {
        String id = submit(Map.of("type", "report.build", "payload", Map.of("name", "weekly", "durationMs", 50)));
        JsonNode job = waitFor(id, "SUCCEEDED");
        assertEquals(1, job.path("attempts").asInt());
        assertEquals("Built report weekly", job.path("result").asText());
        assertEquals("weekly", job.path("payload").path("name").asText());
    }

    @Test
    void failingJobRetriesThenGoesToDeadLetterAndCanBeRetried() throws Exception {
        String id = submit(Map.of(
                "type", "image.resize",
                "payload", Map.of("durationMs", 10, "failRate", 1.0),
                "maxAttempts", 3));
        JsonNode dead = waitFor(id, "DEAD");
        assertEquals(3, dead.path("attempts").asInt());
        assertTrue(dead.path("lastError").asText().contains("Simulated failure"));

        ResponseEntity<JsonNode> retried = http.postForEntity("/jobs/" + id + "/retry", null, JsonNode.class);
        assertEquals(HttpStatus.ACCEPTED, retried.getStatusCode());
        assertEquals(0, retried.getBody().path("attempts").asInt());
    }

    @Test
    void invalidPayloadIsNotRetried() throws Exception {
        String id = submit(Map.of("type", "email.send", "payload", Map.of("to", "not-an-address")));
        JsonNode dead = waitFor(id, "DEAD");
        assertEquals(1, dead.path("attempts").asInt());
    }

    @Test
    void unknownTypeIsRejected() {
        ResponseEntity<JsonNode> r = http.postForEntity("/jobs", Map.of("type", "nope"), JsonNode.class);
        assertEquals(HttpStatus.BAD_REQUEST, r.getStatusCode());
    }

    @Test
    void retryingAJobThatIsNotDeadIsAConflict() throws Exception {
        String id = submit(Map.of("type", "report.build", "payload", Map.of("durationMs", 1)));
        waitFor(id, "SUCCEEDED");
        ResponseEntity<JsonNode> r = http.postForEntity("/jobs/" + id + "/retry", null, JsonNode.class);
        assertEquals(HttpStatus.CONFLICT, r.getStatusCode());
    }

    @Test
    void statsReportCountsAndQueueDepth() {
        JsonNode stats = http.getForObject("/jobs/stats", JsonNode.class);
        assertTrue(stats.has("jobs"));
        assertTrue(stats.path("jobTypes").isArray());
    }
}
