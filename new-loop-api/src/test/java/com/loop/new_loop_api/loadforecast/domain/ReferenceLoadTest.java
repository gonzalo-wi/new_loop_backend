package com.loop.new_loop_api.loadforecast.domain;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ReferenceLoadTest {

    private static final LocalDate DAY = LocalDate.of(2026, 11, 10);

    private static LoadedProduct product(int quantity) {
        return new LoadedProduct(UUID.randomUUID(), "B20", "Bidón 20 L", 1, quantity);
    }

    @Test
    void shouldCarryProducts_when_atLeastOneHasQuantity() {
        assertThat(new ReferenceLoad(DAY, List.of(product(0), product(3))).carriedProducts()).isTrue();
    }

    @Test
    void shouldNotCarryProducts_when_everyProductIsInZero() {
        assertThat(new ReferenceLoad(DAY, List.of(product(0), product(0))).carriedProducts()).isFalse();
    }

    @Test
    void shouldNotCarryProducts_when_thereAreNoProducts() {
        assertThat(new ReferenceLoad(DAY, List.of()).carriedProducts()).isFalse();
    }
}
