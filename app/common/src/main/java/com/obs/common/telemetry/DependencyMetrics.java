package com.obs.common.telemetry;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Metrics for outbound dependency calls:
 * {@code app_dependency_calls_total{dependency,outcome}} and
 * {@code app_dependency_duration_seconds{dependency}}.
 */
@Component
public class DependencyMetrics {

    private final MeterRegistry registry;

    public DependencyMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public void recordCall(String dependency, String outcome, Duration duration) {
        registry.counter("app.dependency.calls", "dependency", dependency, "outcome", outcome).increment();
        Timer.builder("app.dependency.duration")
                .tags("dependency", dependency)
                .serviceLevelObjectives(
                        Duration.ofMillis(10), Duration.ofMillis(25), Duration.ofMillis(50),
                        Duration.ofMillis(100), Duration.ofMillis(250), Duration.ofMillis(500),
                        Duration.ofMillis(1000), Duration.ofMillis(2500))
                .register(registry)
                .record(duration);
    }
}
