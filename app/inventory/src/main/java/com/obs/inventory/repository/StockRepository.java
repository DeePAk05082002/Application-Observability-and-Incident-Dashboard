package com.obs.inventory.repository;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Scope;
import org.springframework.stereotype.Repository;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * In-memory stock store that simulates a database query and emits a {@code db.query}
 * span so traces show API -> inventory -> dependency hops.
 */
@Repository
public class StockRepository {

    private final Tracer tracer;
    private final ConcurrentHashMap<String, Integer> stock = new ConcurrentHashMap<>();

    public StockRepository(Tracer tracer) {
        this.tracer = tracer;
        stock.put("sku-001", 500);
        stock.put("sku-002", 250);
        stock.put("sku-003", 100);
    }

    public int reserve(String sku, int quantity) {
        Span span = tracer.spanBuilder("db.query")
                .setSpanKind(SpanKind.CLIENT)
                .setAttribute("db.system", "postgresql")
                .setAttribute("db.operation", "UPDATE")
                .setAttribute("db.collection.name", "stock")
                .setAttribute("app.operation", "reserve")
                .startSpan();
        try (Scope ignored = span.makeCurrent()) {
            simulateDbLatency();
            AtomicInteger remaining = new AtomicInteger();
            stock.compute(sku, (key, available) -> {
                int current = available == null ? 0 : available;
                if (current < quantity) {
                    throw new InsufficientStockException(sku, quantity, current);
                }
                remaining.set(current - quantity);
                return current - quantity;
            });
            span.setAttribute("stock.remaining", remaining.get());
            return remaining.get();
        } catch (RuntimeException e) {
            span.recordException(e);
            span.setStatus(StatusCode.ERROR,
                    e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            throw e;
        } finally {
            span.end();
        }
    }

    public int remaining(String sku) {
        return stock.getOrDefault(sku, 0);
    }

    private void simulateDbLatency() {
        try {
            Thread.sleep(ThreadLocalRandom.current().nextInt(5, 25));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public static class InsufficientStockException extends RuntimeException {
        public InsufficientStockException(String sku, int requested, int available) {
            super("Insufficient stock for sku " + sku + ": requested " + requested + ", available " + available);
        }
    }
}
