package com.obs.common.telemetry;

import io.micrometer.core.instrument.MeterRegistry;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.api.baggage.propagation.W3CBaggagePropagator;
import io.opentelemetry.context.propagation.ContextPropagators;
import io.opentelemetry.context.propagation.TextMapPropagator;
import io.opentelemetry.exporter.otlp.trace.OtlpGrpcSpanExporter;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.resources.Resource;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.SdkTracerProviderBuilder;
import io.opentelemetry.sdk.trace.export.BatchSpanProcessor;
import io.opentelemetry.sdk.trace.samplers.Sampler;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

import java.time.Duration;

@Configuration
public class TelemetryConfig {

    @Bean
    public Resource otelResource(
            @Value("${spring.application.name:unknown}") String serviceName,
            @Value("${app.environment:local}") String environment) {
        return Resource.getDefault().merge(Resource.create(Attributes.of(
                AttributeKey.stringKey("service.name"), serviceName,
                AttributeKey.stringKey("deployment.environment"), environment)));
    }

    @Bean(destroyMethod = "close")
    public OpenTelemetrySdk openTelemetry(
            Resource resource,
            @Value("${app.telemetry.tracing-enabled:true}") boolean tracingEnabled,
            @Value("${app.telemetry.otlp-endpoint:http://localhost:4317}") String otlpEndpoint,
            @Value("${app.telemetry.sample-ratio:1.0}") double sampleRatio) {
        SdkTracerProviderBuilder builder = SdkTracerProvider.builder().setResource(resource);
        if (sampleRatio < 1.0) {
            builder.setSampler(Sampler.parentBased(Sampler.traceIdRatioBased(sampleRatio)));
        }
        if (tracingEnabled) {
            OtlpGrpcSpanExporter exporter = OtlpGrpcSpanExporter.builder()
                    .setEndpoint(otlpEndpoint)
                    .build();
            builder.addSpanProcessor(BatchSpanProcessor.builder(exporter)
                    .setScheduleDelay(Duration.ofSeconds(2))
                    .build());
        }
        SdkTracerProvider tracerProvider = builder.build();
        return OpenTelemetrySdk.builder()
                .setTracerProvider(tracerProvider)
                .setPropagators(ContextPropagators.create(TextMapPropagator.composite(
                        W3CTraceContextPropagator.getInstance(),
                        W3CBaggagePropagator.getInstance())))
                .build();
    }

    @Bean
    public Tracer tracer(OpenTelemetrySdk openTelemetry) {
        return openTelemetry.getTracer("com.obs.telemetry");
    }

    @Bean
    public TextMapPropagator textMapPropagator(OpenTelemetrySdk openTelemetry) {
        return openTelemetry.getPropagators().getTextMapPropagator();
    }

    @Bean
    public FilterRegistrationBean<TelemetryFilter> telemetryFilter(
            Tracer tracer,
            TextMapPropagator propagator,
            @Value("${spring.application.name:unknown}") String serviceName,
            @Value("${app.environment:local}") String environment) {
        FilterRegistrationBean<TelemetryFilter> registration =
                new FilterRegistrationBean<>(new TelemetryFilter(tracer, propagator, serviceName, environment));
        registration.addUrlPatterns("/*");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        return registration;
    }

    @Bean
    public FilterRegistrationBean<HttpMetricsFilter> httpMetricsFilter(MeterRegistry registry) {
        FilterRegistrationBean<HttpMetricsFilter> registration =
                new FilterRegistrationBean<>(new HttpMetricsFilter(registry));
        registration.addUrlPatterns("/*");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 20);
        return registration;
    }
}
