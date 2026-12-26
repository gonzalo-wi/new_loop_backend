package com.loop.new_loop_api.stockcontrols.domain;

import com.loop.new_loop_api.common.entity.Business;
import com.loop.new_loop_api.products.entity.Product;
import com.loop.new_loop_api.stockcontrols.domain.ControlLinesPlanner.Line;
import com.loop.new_loop_api.stockcontrols.domain.ControlLinesPlanner.Mode;
import com.loop.new_loop_api.stockcontrols.entity.ControlType;
import com.loop.new_loop_api.stockcontrols.exception.BusinessWithoutProductsException;
import com.loop.new_loop_api.stockcontrols.exception.EmptyCoffeeControlException;
import com.loop.new_loop_api.stockcontrols.exception.InactiveProductException;
import com.loop.new_loop_api.stockcontrols.exception.ProductBusinessMismatchException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

class ControlLinesPlannerTest {

    private final Product bottle   = product("B20", Business.WATER, true);
    private final Product soda     = product("S1", Business.WATER, true);
    private final Product capsules = product("K", Business.COFFEE, true);
    private final Product machines = product("P", Business.COFFEE, true);

    private static Product product(String code, Business business, boolean active) {
        return Product.builder().id(UUID.randomUUID()).code(code).business(business).active(active).build();
    }

    private static Line line(Product product, int total, int full, int exchange) {
        return new Line(product, total, full, exchange, null);
    }

    private static List<Line> plan(Mode mode, Business business, ControlType type, List<Line> requested,
                                   List<Product> existing, List<Product> active) {
        return ControlLinesPlanner.plan(mode, business, type, requested, existing, active);
    }

    @Test
    void shouldZeroFillOnlyTheActiveProductsOfTheBusiness() {
        var requested = line(capsules, 3, 0, 0);

        var lines = plan(Mode.CREATE, Business.COFFEE, ControlType.EXIT, List.of(requested),
                List.of(), List.of(capsules, machines));

        assertThat(lines).containsExactly(requested, line(machines, 0, 0, 0));
    }

    @Test
    void shouldRejectAnotherBusinessProductWithQuantityNamingItsCode() {
        assertThatThrownBy(() -> plan(Mode.CREATE, Business.WATER, ControlType.EXIT,
                List.of(line(capsules, 1, 0, 0)), List.of(), List.of(bottle)))
                .isInstanceOf(ProductBusinessMismatchException.class)
                .hasMessage("El producto K no pertenece al negocio del reparto");
    }

    @Test
    void shouldRejectAnotherBusinessEntryLineWithOnlyExchange() {
        assertThatThrownBy(() -> plan(Mode.CREATE, Business.WATER, ControlType.ENTRY,
                List.of(line(capsules, 0, 0, 1)), List.of(), List.of(bottle)))
                .isInstanceOf(ProductBusinessMismatchException.class);
    }

    @Test
    void shouldDropAnotherBusinessLineWithEveryQuantityAtZero() {
        var lines = plan(Mode.CREATE, Business.WATER, ControlType.ENTRY,
                List.of(line(bottle, 2, 1, 0), line(capsules, 0, 0, 0)), List.of(), List.of(bottle, soda));

        assertThat(lines).extracting(Line::product).containsExactly(bottle, soda);
    }

    @Test
    void shouldRejectAnInactiveProductThatWasNotOnTheControl() {
        var retired = product("OLD", Business.WATER, false);

        assertThatThrownBy(() -> plan(Mode.EDIT, Business.WATER, ControlType.EXIT,
                List.of(line(retired, 1, 0, 0)), List.of(bottle), List.of(bottle)))
                .isInstanceOf(InactiveProductException.class);
    }

    @ParameterizedTest
    @EnumSource(value = Mode.class, names = "CREATE", mode = EnumSource.Mode.EXCLUDE)
    void shouldAcceptRequestedLinesAlreadyOnTheControlEvenIfInactiveOrFromAnotherBusiness(Mode mode) {
        var retired = product("OLD", Business.WATER, false);
        var moved   = line(capsules, 4, 0, 0);
        var old     = line(retired, 2, 0, 0);

        var water = plan(mode, Business.WATER, ControlType.EXIT, List.of(moved, old),
                List.of(capsules, retired), List.of(bottle));
        var coffee = plan(mode, Business.COFFEE, ControlType.EXIT, List.of(line(bottle, 1, 0, 0), old),
                List.of(bottle, retired), List.of(capsules));

        assertThat(water).containsExactly(moved, old, line(bottle, 0, 0, 0));
        assertThat(coffee).extracting(Line::product).containsExactly(bottle, retired, capsules);
    }

    @Test
    void shouldKeepExistingLinesTheRequestOmitsWithoutRepeatingProducts() {
        var retired = product("OLD", Business.WATER, false);

        var lines = plan(Mode.EDIT, Business.WATER, ControlType.EXIT, List.of(),
                List.of(bottle, retired), List.of(bottle, soda));

        assertThat(lines).extracting(Line::product, Line::total)
                .containsExactly(tuple(bottle, 0), tuple(soda, 0), tuple(retired, 0));
    }

    @Test
    void shouldRejectCreationWhenTheBusinessHasNoActiveProducts() {
        assertThatThrownBy(() -> plan(Mode.CREATE, Business.COFFEE, ControlType.EXIT, List.of(),
                List.of(), List.of()))
                .isInstanceOf(BusinessWithoutProductsException.class)
                .hasMessage("El negocio Café no tiene productos activos");
        assertThatThrownBy(() -> plan(Mode.CREATE, Business.WATER, ControlType.EXIT, List.of(),
                List.of(), List.of()))
                .hasMessage("El negocio Agua no tiene productos activos");
    }

    @ParameterizedTest
    @EnumSource(value = Mode.class, names = "CREATE", mode = EnumSource.Mode.EXCLUDE)
    void shouldNotRequireActiveProductsAfterCreation(Mode mode) {
        var requested = line(capsules, 1, 0, 0);

        var lines = plan(mode, Business.COFFEE, ControlType.EXIT, List.of(requested),
                List.of(capsules), List.of());

        assertThat(lines).containsExactly(requested);
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void shouldRejectACoffeeControlWithEveryQuantityAtZero(Mode mode) {
        for (var type : ControlType.values()) {
            assertThatThrownBy(() -> plan(mode, Business.COFFEE, type, List.of(line(capsules, 0, 0, 0)),
                    List.of(capsules), List.of(capsules, machines)))
                    .isInstanceOf(EmptyCoffeeControlException.class)
                    .hasMessage("Un control de café necesita al menos un producto con cantidad");
        }
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void shouldAcceptAWaterControlWithEveryQuantityAtZero(Mode mode) {
        var lines = plan(mode, Business.WATER, ControlType.ENTRY, List.of(), List.of(), List.of(bottle));

        assertThat(lines).containsExactly(line(bottle, 0, 0, 0));
    }

    @Test
    void shouldKeepFullAndExchangeOfACoffeeEntry() {
        var requested = line(capsules, 0, 2, 3);

        var lines = plan(Mode.CREATE, Business.COFFEE, ControlType.ENTRY, List.of(requested),
                List.of(), List.of(capsules));

        assertThat(lines).containsExactly(requested);
    }
}
