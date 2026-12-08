package com.sailatchi.jobengine.config;

import com.sailatchi.jobengine.core.Maintenance;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs the repair sweeps on a timer. Every node runs them; they are safe to run concurrently. */
@Component
public class MaintenanceScheduler {

    private final Maintenance maintenance;

    public MaintenanceScheduler(Maintenance maintenance) {
        this.maintenance = maintenance;
    }

    @Scheduled(fixedDelayString = "${jobs.maintenance.promote-interval-ms:500}")
    public void promoteDueRetries() {
        maintenance.promoteDueRetries();
    }

    @Scheduled(fixedDelayString = "${jobs.maintenance.reap-interval-ms:15000}", initialDelay = 5000)
    public void reap() {
        maintenance.reap();
    }
}
