package com.obs.gateway.simulation;

import com.obs.common.simulation.SimulationState;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/simulate")
public class SimulationController {

    private final SimulationState state;

    public SimulationController(SimulationState state) {
        this.state = state;
    }

    /** rate values <= 1 are treated as a fraction (0.5 = 50%); values > 1 as percent (50 = 50%). */
    @PostMapping("/errors")
    public Map<String, Object> errors(@RequestParam double rate) {
        double percent = rate <= 1.0 ? rate * 100.0 : rate;
        state.setErrorRatePercent(percent);
        return state.snapshot();
    }

    @PostMapping("/latency")
    public Map<String, Object> latency(@RequestParam long ms) {
        state.setLatencyMs(ms);
        return state.snapshot();
    }

    @PostMapping("/dependency-failure")
    public Map<String, Object> dependencyFailure(@RequestParam boolean enabled) {
        state.setDependencyFailure(enabled);
        return state.snapshot();
    }

    @PostMapping("/reset")
    public Map<String, Object> reset() {
        state.reset();
        return state.snapshot();
    }

    @GetMapping("/state")
    public Map<String, Object> state() {
        return state.snapshot();
    }
}
