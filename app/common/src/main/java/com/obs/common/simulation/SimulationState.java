package com.obs.common.simulation;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * In-memory failure-simulation toggles for the demo environment.
 * Basis points are used for error rate to avoid floating-point races.
 */
@Component
public class SimulationState {

    private final AtomicInteger errorRateBps = new AtomicInteger(0);
    private final AtomicLong latencyMs = new AtomicLong(0);
    private final AtomicBoolean dependencyFailure = new AtomicBoolean(false);

    /** @param percent 0..100 */
    public void setErrorRatePercent(double percent) {
        double clamped = Math.max(0.0, Math.min(100.0, percent));
        errorRateBps.set((int) Math.round(clamped * 100.0));
    }

    public double getErrorRatePercent() {
        return errorRateBps.get() / 100.0;
    }

    public boolean shouldInjectError() {
        int bps = errorRateBps.get();
        return bps > 0 && ThreadLocalRandom.current().nextInt(10_000) < bps;
    }

    public void setLatencyMs(long ms) {
        latencyMs.set(Math.max(0L, ms));
    }

    public long getLatencyMs() {
        return latencyMs.get();
    }

    public void setDependencyFailure(boolean enabled) {
        dependencyFailure.set(enabled);
    }

    public boolean isDependencyFailure() {
        return dependencyFailure.get();
    }

    public void reset() {
        errorRateBps.set(0);
        latencyMs.set(0);
        dependencyFailure.set(false);
    }

    public Map<String, Object> snapshot() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("errorRatePercent", getErrorRatePercent());
        out.put("latencyMs", getLatencyMs());
        out.put("dependencyFailure", isDependencyFailure());
        return out;
    }
}
