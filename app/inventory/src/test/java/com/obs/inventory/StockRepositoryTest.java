package com.obs.inventory;

import com.obs.inventory.repository.StockRepository;
import com.obs.inventory.repository.StockRepository.InsufficientStockException;
import io.opentelemetry.api.OpenTelemetry;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StockRepositoryTest {

    @Test
    void reserveDecrementsStockAndRejectsInsufficientQuantity() {
        StockRepository repository = new StockRepository(OpenTelemetry.noop().getTracer("test"));

        int remaining = repository.reserve("sku-003", 10);
        assertThat(remaining).isEqualTo(90);
        assertThat(repository.remaining("sku-003")).isEqualTo(90);

        assertThatThrownBy(() -> repository.reserve("sku-003", 500))
                .isInstanceOf(InsufficientStockException.class);
        assertThat(repository.remaining("sku-003")).isEqualTo(90);
    }
}
