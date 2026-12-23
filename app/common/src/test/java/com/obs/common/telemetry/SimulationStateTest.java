package com.obs.common.telemetry;

import com.obs.common.simulation.SimulationState;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SimulationStateTest {

    @Test
    void errorInjectionAtFullRateAlwaysFires() {
        SimulationState state = new SimulationState();
        assertThat(state.shouldInjectError()).isFalse();
        state.setErrorRatePercent(100);
        assertThat(state.shouldInjectError()).isTrue();
        state.reset();
        assertThat(state.shouldInjectError()).isFalse();
    }

    @Test
    void valuesAreClampedAndReportedInSnapshot() {
        SimulationState state = new SimulationState();
        state.setErrorRatePercent(150);
        state.setLatencyMs(-50);
        state.setDependencyFailure(true);

        assertThat(state.getErrorRatePercent()).isEqualTo(100.0);
        assertThat(state.getLatencyMs()).isZero();
        assertThat(state.snapshot())
                .containsEntry("errorRatePercent", 100.0)
                .containsEntry("latencyMs", 0L)
                .containsEntry("dependencyFailure", true);
    }
}
