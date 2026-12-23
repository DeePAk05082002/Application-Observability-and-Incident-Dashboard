package com.obs.gateway.simulation;

import com.obs.common.logging.StructuredLogger;
import com.obs.common.simulation.SimulationState;
import com.obs.common.telemetry.RouteNormalizer;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Applies configured failure simulation to /api/** requests only.
 * Runs inside telemetry and metrics filters so simulated failures are observable.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 30)
public class FailureSimulationFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(FailureSimulationFilter.class);

    private final SimulationState state;

    public FailureSimulationFilter(SimulationState state) {
        this.state = state;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        if (state.shouldInjectError()) {
            String route = RouteNormalizer.normalize(request.getRequestURI());
            request.setAttribute("obs.error_type", "SimulatedFailure");
            StructuredLogger.error(log, "SimulatedFailure", route,
                    "Simulated failure injected for {} {}", request.getMethod(), route);
            response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
            response.setContentType("application/json");
            response.getWriter().write(
                    "{\"error\":{\"code\":\"SIMULATED_FAILURE\",\"message\":\"Simulated failure injected\"}}");
            return;
        }

        long delayMs = state.getLatencyMs();
        if (delayMs > 0) {
            try {
                Thread.sleep(delayMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        filterChain.doFilter(request, response);
    }
}
