package com.obs.incident.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class FingerprinterTest {

    private final Fingerprinter fingerprinter = new Fingerprinter();

    @Test
    void normalizesDynamicValuesInMessages() {
        String normalized = fingerprinter.normalize(
                "Order 123e4567-e89b-12d3-a456-426614174000 failed at 2026-12-22T10:15:30Z from 10.0.0.5 req-7f3c");

        assertThat(normalized).contains("<uuid>");
        assertThat(normalized).contains("<ts>");
        assertThat(normalized).contains("<ip>");
        assertThat(normalized).contains("<id>");
    }

    @Test
    void sameUnderlyingErrorWithDifferentIdsProducesSameFingerprint() {
        String first = fingerprinter.fingerprint("gateway", "InventoryUnavailableException", "checkout",
                "Order 123e4567-e89b-12d3-a456-426614174000 failed");
        String second = fingerprinter.fingerprint("gateway", "InventoryUnavailableException", "checkout",
                "Order 999e4567-e89b-12d3-a456-426614174999 failed");

        assertThat(first).isEqualTo(second).hasSize(16);
    }

    @Test
    void differentErrorTypeOrOperationProducesDifferentFingerprint() {
        String base = fingerprinter.fingerprint("gateway", "InventoryUnavailableException", "checkout",
                "Order failed");
        String otherType = fingerprinter.fingerprint("gateway", "TimeoutException", "checkout", "Order failed");
        String otherOp = fingerprinter.fingerprint("gateway", "InventoryUnavailableException", "reserve",
                "Order failed");

        assertThat(base).isNotEqualTo(otherType).isNotEqualTo(otherOp);
    }
}
