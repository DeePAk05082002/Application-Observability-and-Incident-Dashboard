package com.obs.inventory.api;

import com.obs.inventory.repository.StockRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class InventoryController {

    private final StockRepository stockRepository;

    public InventoryController(StockRepository stockRepository) {
        this.stockRepository = stockRepository;
    }

    @PostMapping("/inventory/reserve")
    public ReserveResponse reserve(@Valid @RequestBody ReserveRequest request) {
        if ("FAIL".equalsIgnoreCase(request.sku())) {
            throw new IllegalStateException("Simulated inventory failure for sku FAIL");
        }
        int remaining = stockRepository.reserve(request.sku(), request.quantity());
        return new ReserveResponse(request.sku(), request.quantity(), remaining, true);
    }

    @GetMapping("/inventory/stock/{sku}")
    public Map<String, Object> stock(@PathVariable String sku) {
        return Map.of("sku", sku, "remaining", stockRepository.remaining(sku));
    }

    public record ReserveRequest(@NotBlank String sku, @Min(1) int quantity) {
    }

    public record ReserveResponse(String sku, int quantity, int remaining, boolean reserved) {
    }
}
