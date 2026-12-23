package com.obs.gateway.service;

import com.obs.common.logging.StructuredLogger;
import com.obs.common.simulation.SimulationState;
import com.obs.gateway.client.InventoryClient;
import com.obs.gateway.client.InventoryClient.ReserveResponse;
import com.obs.gateway.client.InventoryUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    private final InventoryClient inventoryClient;
    private final SimulationState simulationState;
    private final Map<String, Order> orders = new ConcurrentHashMap<>();

    public OrderService(InventoryClient inventoryClient, SimulationState simulationState) {
        this.inventoryClient = inventoryClient;
        this.simulationState = simulationState;
        orders.put("ord-1001", new Order("ord-1001", "sku-001", 2, "FULFILLED"));
        orders.put("ord-1002", new Order("ord-1002", "sku-002", 1, "PENDING"));
    }

    public List<Order> listOrders() {
        return orders.values().stream().toList();
    }

    public Order getOrder(String id) {
        Order order = orders.get(id);
        if (order == null) {
            throw new OrderNotFoundException(id);
        }
        return order;
    }

    public CheckoutResult checkout(String requestedSku, int requestedQuantity) {
        String sku = requestedSku == null || requestedSku.isBlank() ? "sku-001" : requestedSku;
        int quantity = requestedQuantity <= 0 ? 1 : requestedQuantity;
        String orderId = "ord-" + UUID.randomUUID();

        if (simulationState.isDependencyFailure()) {
            String message = "Simulated dependency failure: inventory unavailable";
            inventoryClient.recordSimulatedFailure(message);
            StructuredLogger.error(log, "InventoryUnavailableException", "checkout",
                    "Simulated dependency failure: inventory unavailable for order {}", orderId);
            throw new InventoryUnavailableException(message);
        }

        try {
            ReserveResponse inventory = inventoryClient.reserve(sku, quantity);
            Order order = new Order(orderId, sku, quantity, "CONFIRMED");
            orders.put(orderId, order);
            log.info("Order confirmed orderId={} sku={} quantity={}", orderId, sku, quantity);
            return new CheckoutResult(orderId, "CONFIRMED", inventory);
        } catch (InventoryUnavailableException e) {
            StructuredLogger.error(log, "InventoryUnavailableException", "checkout",
                    "Checkout failed orderId={} reason={}", orderId, e.getMessage());
            throw e;
        }
    }

    public record Order(String id, String sku, int quantity, String status) {
    }

    public record CheckoutResult(String orderId, String status, ReserveResponse inventory) {
    }

    public static class OrderNotFoundException extends RuntimeException {
        public OrderNotFoundException(String id) {
            super("Order not found: " + id);
        }
    }
}
