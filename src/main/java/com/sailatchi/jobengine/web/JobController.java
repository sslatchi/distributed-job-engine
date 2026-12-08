package com.sailatchi.jobengine.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sailatchi.jobengine.core.JobStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/jobs")
public class JobController {

    public record SubmitRequest(
            @NotBlank String type,
            JsonNode payload,
            @Min(1) @Max(20) Integer maxAttempts) {}

    private final JobService service;
    private final ObjectMapper json;

    public JobController(JobService service, ObjectMapper json) {
        this.service = service;
        this.json = json;
    }

    /** Accepts a job and returns at once; a worker runs it later. */
    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public JobView submit(@Valid @RequestBody SubmitRequest request) {
        return JobView.of(service.submit(request.type(), request.payload(), request.maxAttempts()), json);
    }

    @GetMapping("/{id}")
    public JobView get(@PathVariable UUID id) {
        return JobView.of(service.get(id), json);
    }

    @GetMapping
    public List<JobView> list(@RequestParam(required = false) JobStatus status,
                              @RequestParam(defaultValue = "50") int limit) {
        return service.list(status, limit).stream().map(j -> JobView.of(j, json)).toList();
    }

    /** Gives a dead-lettered job a fresh set of attempts. */
    @PostMapping("/{id}/retry")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public JobView retry(@PathVariable UUID id) {
        return JobView.of(service.retryDead(id), json);
    }

    @GetMapping("/stats")
    public Map<String, Object> stats() {
        return service.stats();
    }
}
