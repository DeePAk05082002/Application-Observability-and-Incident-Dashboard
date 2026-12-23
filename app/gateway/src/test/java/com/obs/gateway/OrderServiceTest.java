package com.obs.gateway;

import com.obs.common.simulation.SimulationState;
import com.obs.gateway.client.InventoryClient;
import com.obs.gateway.client.InventoryClient.ReserveResponse;
import com.obs.gateway.client.InventoryUnavailableException;
import com.obs.gateway.service.OrderService;
import com.obs.gateway.service.OrderService.CheckoutResult;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OrderServiceTest {

    @Test
    void simulatedDependencyFailureThrowsWithoutCallingInventory() {
        InventoryClient client = mock(InventoryClient.class);
        SimulationState state = new SimulationState();
        state.setDependencyFailure(true);
        OrderService service = new OrderService(client, state);

        assertThatThrownBy(() -> service.checkout("sku-001", 1))
                .isInstanceOf(InventoryUnavailableException.class);
        verify(client).recordSimulatedFailure(anyString());
        verify(client, never()).reserve("sku-001", 1);
    }

    @Test
    void successfulCheckoutCallsInventoryAndStoresOrder() {
        InventoryClient client = mock(InventoryClient.class);
        when(client.reserve("sku-001", 2)).thenReturn(new ReserveResponse("sku-001", 2, 98, true));
        OrderService service = new OrderService(client, new SimulationState());

        CheckoutResult result = service.checkout("sku-001", 2);

        assertThat(result.status()).isEqualTo("CONFIRMED");
        assertThat(result.inventory().remaining()).isEqualTo(98);
        assertThat(service.getOrder(result.orderId()).sku()).isEqualTo("sku-001");
    }
}
