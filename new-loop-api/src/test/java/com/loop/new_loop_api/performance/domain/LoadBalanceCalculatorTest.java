package com.loop.new_loop_api.performance.domain;

import com.loop.new_loop_api.performance.domain.LoadBalanceCalculator.ControlLine;
import com.loop.new_loop_api.performance.domain.LoadBalanceCalculator.Product;
import com.loop.new_loop_api.performance.dto.LoadBalanceResponse.Row;
import com.loop.new_loop_api.stockcontrols.entity.ControlType;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

class LoadBalanceCalculatorTest {

    private static final LocalDate DEC_1 = LocalDate.of(2026, 12, 1);
    private static final LocalDate DEC_2 = DEC_1.plusDays(1);

    private static final Product WATER_20 = new Product(UUID.randomUUID(), "B20", "Bidón 20 L", 1, false);
    private static final Product WATER_12 = new Product(UUID.randomUUID(), "B12", "Bidón 12 L", 2, false);
    private static final Product SODA     = new Product(UUID.randomUUID(), "SOD", "Soda", 2, false);
    private static final Product PALLET   = new Product(UUID.randomUUID(), "PM", "Pallet", 9, true);

    private final UUID route1  = UUID.randomUUID();
    private final UUID route2  = UUID.randomUUID();
    private final UUID route10 = UUID.randomUUID();

    @Test
    void shouldPairTheExitAndTheEntryOfATripPerProduct() {
        var result = LoadBalanceCalculator.calculate(DEC_1, DEC_2, List.of(
                exit(route1, "Rto 1", DEC_1, WATER_20, 100),
                entry(route1, "Rto 1", DEC_1, WATER_20, 120, 15)));

        assertThat(result.from()).isEqualTo(DEC_1);
        assertThat(result.to()).isEqualTo(DEC_2);
        assertThat(result.rows()).containsExactly(new Row(DEC_1, "Rto 1", "Ciudadela", "B20", "Bidón 20 L", 100, 15));
    }

    @Test
    void shouldLeaveOutTripsMissingTheExitOrTheEntry() {
        var result = LoadBalanceCalculator.calculate(DEC_1, DEC_2, List.of(
                exit(route1, "Rto 1", DEC_1, WATER_20, 100),
                entry(route2, "Rto 2", DEC_1, WATER_20, 50, 5),
                exit(route10, "Rto 10", DEC_1, WATER_20, 80),
                entry(route10, "Rto 10", DEC_2, WATER_20, 80, 8)));

        assertThat(result.rows()).isEmpty();
    }

    @Test
    void shouldKeepATripWhoseEntryHasNoItemsWithNothingReturned() {
        var result = LoadBalanceCalculator.calculate(DEC_1, DEC_1, List.of(
                exit(route1, "Rto 1", DEC_1, WATER_20, 100),
                new ControlLine(ControlType.ENTRY, "Ciudadela", route1, "Rto 1", DEC_1, null, 0, 0)));

        assertThat(result.rows()).extracting(Row::productCode, Row::loaded, Row::returnedFull)
                .containsExactly(tuple("B20", 100, 0));
    }

    @Test
    void shouldKeepATripWhoseEntryLinesAreAllZeroWithNothingReturned() {
        var result = LoadBalanceCalculator.calculate(DEC_1, DEC_1, List.of(
                exit(route1, "Rto 1", DEC_1, WATER_20, 100),
                exit(route1, "Rto 1", DEC_1, SODA, 40),
                entry(route1, "Rto 1", DEC_1, WATER_20, 0, 0),
                entry(route1, "Rto 1", DEC_1, SODA, 0, 0)));

        assertThat(result.rows()).extracting(Row::productCode, Row::loaded, Row::returnedFull)
                .containsExactlyInAnyOrder(tuple("B20", 100, 0), tuple("SOD", 40, 0));
    }

    @Test
    void shouldLeaveOutEquipmentProducts() {
        var result = LoadBalanceCalculator.calculate(DEC_1, DEC_1, List.of(
                exit(route1, "Rto 1", DEC_1, PALLET, 4),
                exit(route1, "Rto 1", DEC_1, WATER_20, 100),
                entry(route1, "Rto 1", DEC_1, PALLET, 4, 4),
                entry(route1, "Rto 1", DEC_1, WATER_20, 100, 0)));

        assertThat(result.rows()).extracting(Row::productCode).containsExactly("B20");
    }

    @Test
    void shouldLeaveOutRowsWithNothingLoadedAndNothingReturnedFull() {
        var result = LoadBalanceCalculator.calculate(DEC_1, DEC_1, List.of(
                exit(route1, "Rto 1", DEC_1, WATER_20, 0),
                exit(route1, "Rto 1", DEC_1, WATER_12, 10),
                entry(route1, "Rto 1", DEC_1, WATER_20, 30, 0),
                entry(route1, "Rto 1", DEC_1, WATER_12, 10, 0)));

        assertThat(result.rows()).extracting(Row::productCode, Row::loaded, Row::returnedFull)
                .containsExactly(tuple("B12", 10, 0));
    }

    @Test
    void shouldUseZeroForAProductPresentInOnlyOneControl() {
        var result = LoadBalanceCalculator.calculate(DEC_1, DEC_1, List.of(
                exit(route1, "Rto 1", DEC_1, WATER_20, 100),
                entry(route1, "Rto 1", DEC_1, WATER_12, 6, 6)));

        assertThat(result.rows()).extracting(Row::productCode, Row::loaded, Row::returnedFull)
                .containsExactly(tuple("B20", 100, 0), tuple("B12", 0, 6));
    }

    @Test
    void shouldAddTheQuantitiesOfDuplicatedLiveControls() {
        var result = LoadBalanceCalculator.calculate(DEC_1, DEC_1, List.of(
                exit(route1, "Rto 1", DEC_1, WATER_20, 100),
                exit(route1, "Rto 1", DEC_1, WATER_20, 20),
                entry(route1, "Rto 1", DEC_1, WATER_20, 0, 7),
                entry(route1, "Rto 1", DEC_1, WATER_20, 0, 3)));

        assertThat(result.rows()).extracting(Row::loaded, Row::returnedFull).containsExactly(tuple(120, 10));
    }

    @Test
    void shouldOrderByDayThenRouteNumberThenProductOrderThenName() {
        var result = LoadBalanceCalculator.calculate(DEC_1, DEC_2, List.of(
                exit(route1, "Rto 1", DEC_2, WATER_20, 1), entry(route1, "Rto 1", DEC_2, WATER_20, 0, 0),
                exit(route10, "Rto 10", DEC_1, WATER_20, 1), entry(route10, "Rto 10", DEC_1, WATER_20, 0, 0),
                exit(route2, "Rto 2", DEC_1, SODA, 1), exit(route2, "Rto 2", DEC_1, WATER_12, 1),
                exit(route2, "Rto 2", DEC_1, WATER_20, 1), entry(route2, "Rto 2", DEC_1, null, 0, 0)));

        assertThat(result.rows()).extracting(Row::date, Row::routeCode, Row::productCode).containsExactly(
                tuple(DEC_1, "Rto 2", "B20"),
                tuple(DEC_1, "Rto 2", "B12"),
                tuple(DEC_1, "Rto 2", "SOD"),
                tuple(DEC_1, "Rto 10", "B20"),
                tuple(DEC_2, "Rto 1", "B20"));
    }

    @Test
    void shouldReturnNoRowsWhenThereAreNoControls() {
        assertThat(LoadBalanceCalculator.calculate(DEC_1, DEC_2, List.of()).rows()).isEmpty();
    }

    private static ControlLine exit(UUID routeId, String code, LocalDate date, Product product, int total) {
        return new ControlLine(ControlType.EXIT, "Ciudadela", routeId, code, date, product, total, 0);
    }

    private static ControlLine entry(UUID routeId, String code, LocalDate date, Product product, int total, int full) {
        return new ControlLine(ControlType.ENTRY, "Ciudadela", routeId, code, date, product, total, full);
    }
}
