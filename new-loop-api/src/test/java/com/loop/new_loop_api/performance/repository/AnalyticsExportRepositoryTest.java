package com.loop.new_loop_api.performance.repository;

import com.loop.new_loop_api.performance.domain.LoadBalanceCalculator.ControlLine;
import com.loop.new_loop_api.performance.domain.MetricsRange;
import com.loop.new_loop_api.performance.domain.MetricsScope;
import com.loop.new_loop_api.performance.domain.RouteArrivalsExport.ArrivalRow;
import com.loop.new_loop_api.products.entity.ProductType;
import com.loop.new_loop_api.stockcontrols.entity.ControlType;
import com.loop.new_loop_api.support.PostgresIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Every test works on its own fresh branch, routes and products: the test database is shared across runs. */
class AnalyticsExportRepositoryTest extends PostgresIntegrationTest {

    private static final LocalDate MON = LocalDate.of(2026, 10, 19);
    private static final LocalDate TUE = MON.plusDays(1);
    private static final LocalDate WED = MON.plusDays(2);

    @Autowired private AnalyticsExportRepository repository;
    @Autowired private JdbcTemplate              jdbc;

    private UUID branchId;

    @BeforeEach
    void setUp() {
        branchId = branch();
    }

    @Test
    void shouldReturnEveryLiveEntryInTheRangeAsAnArrival() {
        var r1 = route("R1");
        control(branchId, ControlType.ENTRY, r1, MON, "SENT_TO_AGUAS", MON.atTime(19, 5, 9));
        control(branchId, ControlType.ENTRY, r1, TUE, "REJECTED_BY_DRIVER", TUE.atTime(14, 0));
        control(branchId, ControlType.ENTRY, route("R2"), MON, "CANCELLED", MON.atTime(15, 0));
        control(branchId, ControlType.EXIT, route("R3"), MON, "SENT_TO_AGUAS", MON.atTime(16, 0));
        control(branchId, ControlType.ENTRY, route("R4"), WED, "SENT_TO_AGUAS", WED.atTime(16, 0));
        control(branch(), ControlType.ENTRY, route("R5"), MON, "SENT_TO_AGUAS", MON.atTime(17, 0));

        var arrivals = repository.findArrivals(scope(), new MetricsRange(MON, TUE, TUE));

        assertThat(arrivals).hasSize(2);
        assertThat(arrivals).allSatisfy(a -> {
            assertThat(a.routeCode()).startsWith("R1-");
            assertThat(a.branchName()).isEqualTo("Branch " + branchId);
        });
        assertThat(arrivals).extracting(ArrivalRow::controlDate, ArrivalRow::arrivedAt).containsExactlyInAnyOrder(
                org.assertj.core.groups.Tuple.tuple(MON, MON.atTime(19, 5, 9)),
                org.assertj.core.groups.Tuple.tuple(TUE, TUE.atTime(14, 0)));
    }

    @Test
    void shouldReturnArrivalsOfEveryBranchForTheAllBranchesScope() {
        var other = branch();
        control(branchId, ControlType.ENTRY, route("R1"), MON, "SENT_TO_AGUAS", MON.atTime(14, 0));
        control(other, ControlType.ENTRY, route("R2"), MON, "SENT_TO_AGUAS", MON.atTime(15, 0));

        var arrivals = repository.findArrivals(new MetricsScope(true, null), new MetricsRange(MON, MON, MON));

        assertThat(arrivals).extracting(ArrivalRow::branchName).contains("Branch " + branchId, "Branch " + other);
    }

    @Test
    void shouldReturnTheItemsOfLiveExitsAndEntriesWithTheirProduct() {
        var r1      = route("R1");
        var water   = product("Bidón 20 L", 3, false);
        var pallet  = product("Pallet", 9, true);
        var exit    = control(branchId, ControlType.EXIT, r1, MON, "SENT_TO_AGUAS", MON.minusDays(1).atTime(17, 0));
        item(exit, water, 100, 0);
        item(exit, pallet, 4, 0);
        var entry   = control(branchId, ControlType.ENTRY, r1, MON, "ACCEPTED_BY_DRIVER", MON.atTime(18, 0));
        item(entry, water, 110, 12);
        var cancelled = control(branchId, ControlType.EXIT, r1, MON, "CANCELLED", MON.minusDays(1).atTime(16, 0));
        item(cancelled, water, 999, 0);
        var outOfRange = control(branchId, ControlType.EXIT, r1, WED, "SENT_TO_AGUAS", TUE.atTime(17, 0));
        item(outOfRange, water, 50, 0);
        var otherBranch = control(branch(), ControlType.EXIT, route("R9"), MON, "SENT_TO_AGUAS", MON.atTime(7, 0));
        item(otherBranch, water, 70, 0);

        var lines = repository.findControlLines(scope(), new MetricsRange(MON, TUE, TUE));

        assertThat(lines).hasSize(3);
        assertThat(lines).allSatisfy(l -> {
            assertThat(l.routeId()).isEqualTo(r1);
            assertThat(l.routeCode()).startsWith("R1-");
            assertThat(l.branchName()).isEqualTo("Branch " + branchId);
            assertThat(l.controlDate()).isEqualTo(MON);
        });
        var exitWater = line(lines, ControlType.EXIT, water);
        assertThat(exitWater.totalQuantity()).isEqualTo(100);
        assertThat(exitWater.product().name()).isEqualTo("Bidón 20 L");
        assertThat(exitWater.product().code()).isEqualTo("P-" + water);
        assertThat(exitWater.product().displayOrder()).isEqualTo(3);
        assertThat(exitWater.product().fullEqualsTotal()).isFalse();
        assertThat(line(lines, ControlType.EXIT, pallet).product().fullEqualsTotal()).isTrue();
        var entryWater = line(lines, ControlType.ENTRY, water);
        assertThat(entryWater.totalQuantity()).isEqualTo(110);
        assertThat(entryWater.fullQuantity()).isEqualTo(12);
    }

    @Test
    void shouldNotReturnTheZeroFilledLinesOfTheCatalog() {
        var r1     = route("R1");
        var water  = product("Bidón 20 L", 1, false);
        var soda   = product("Soda", 2, false);
        var exit   = control(branchId, ControlType.EXIT, r1, MON, "SENT_TO_AGUAS", MON.minusDays(1).atTime(17, 0));
        item(exit, water, 100, 0);
        item(exit, soda, 0, 0);
        var entry  = control(branchId, ControlType.ENTRY, r1, MON, "SENT_TO_AGUAS", MON.atTime(18, 0));
        item(entry, water, 0, 12);
        item(entry, soda, 30, 0); // returned total without full units: not a load-balance line

        var lines = repository.findControlLines(scope(), new MetricsRange(MON, MON, MON));

        assertThat(lines).hasSize(2);
        assertThat(lines).allSatisfy(l -> assertThat(l.product().id()).isEqualTo(water));
        assertThat(line(lines, ControlType.EXIT, water).totalQuantity()).isEqualTo(100);
        assertThat(line(lines, ControlType.ENTRY, water).fullQuantity()).isEqualTo(12);
    }

    @Test
    void shouldKeepAControlWhoseItemsAreAllZeroAsASingleLineWithoutProduct() {
        var r1    = route("R1");
        var water = product("Bidón 20 L", 1, false);
        var soda  = product("Soda", 2, false);
        var entry = control(branchId, ControlType.ENTRY, r1, MON, "SENT_TO_AGUAS", MON.atTime(18, 0));
        item(entry, water, 0, 0);
        item(entry, soda, 0, 0);

        var lines = repository.findControlLines(scope(), new MetricsRange(MON, MON, MON));

        assertThat(lines).singleElement().satisfies(l -> {
            assertThat(l.type()).isEqualTo(ControlType.ENTRY);
            assertThat(l.routeId()).isEqualTo(r1);
            assertThat(l.product()).isNull();
            assertThat(l.totalQuantity()).isZero();
            assertThat(l.fullQuantity()).isZero();
        });
    }

    @Test
    void shouldKeepAControlWithoutItemsAsALineWithoutProduct() {
        var r1 = route("R1");
        control(branchId, ControlType.ENTRY, r1, MON, "SENT_TO_AGUAS", MON.atTime(18, 0));

        var lines = repository.findControlLines(scope(), new MetricsRange(MON, MON, MON));

        assertThat(lines).singleElement().satisfies(l -> {
            assertThat(l.type()).isEqualTo(ControlType.ENTRY);
            assertThat(l.routeId()).isEqualTo(r1);
            assertThat(l.product()).isNull();
            assertThat(l.totalQuantity()).isZero();
            assertThat(l.fullQuantity()).isZero();
        });
    }

    @Test
    void shouldReturnTheEquipmentProductsLikeAnyOtherProduct() {
        var r1     = route("R1");
        var pallet = product("Pallet", 9, true);
        var exit   = control(branchId, ControlType.EXIT, r1, MON, "SENT_TO_AGUAS", MON.minusDays(1).atTime(17, 0));
        item(exit, pallet, 4, 0);
        var entry  = control(branchId, ControlType.ENTRY, r1, MON, "SENT_TO_AGUAS", MON.atTime(18, 0));
        item(entry, pallet, 4, 4);

        var lines = repository.findControlLines(scope(), new MetricsRange(MON, MON, MON));

        assertThat(line(lines, ControlType.EXIT, pallet).totalQuantity()).isEqualTo(4);
        assertThat(line(lines, ControlType.ENTRY, pallet).fullQuantity()).isEqualTo(4);
        assertThat(line(lines, ControlType.ENTRY, pallet).product().fullEqualsTotal()).isTrue();
    }

    @Test
    void shouldReturnTheControllerNameTheTruckOrderedFlagAndTheProductType() {
        var r1       = route("R1");
        var cup      = product("Vaso", 4, false, ProductType.DESCARTABLE);
        var exit     = control(branchId, ControlType.EXIT, r1, MON, "SENT_TO_AGUAS", MON.minusDays(1).atTime(17, 0));
        item(exit, cup, 50, 0);
        controller(exit, user("Ana Perez"), true);
        var entry    = control(branchId, ControlType.ENTRY, r1, MON, "SENT_TO_AGUAS", MON.atTime(18, 0));
        item(entry, cup, 0, 8);
        controller(entry, user("Beto Gomez"), false);

        var lines = repository.findControlLines(scope(), new MetricsRange(MON, MON, MON));

        var exitLine = line(lines, ControlType.EXIT, cup);
        assertThat(exitLine.controllerName()).isEqualTo("Ana Perez");
        assertThat(exitLine.truckOrdered()).isTrue();
        assertThat(exitLine.product().type()).isEqualTo(ProductType.DESCARTABLE);
        var entryLine = line(lines, ControlType.ENTRY, cup);
        assertThat(entryLine.controllerName()).isEqualTo("Beto Gomez");
        assertThat(entryLine.truckOrdered()).isFalse();
    }

    @Test
    void shouldReturnANullControllerNameWhenTheControlHasNoController() {
        var r1    = route("R1");
        var water = product("Bidón 20 L", 1, false);
        var exit  = control(branchId, ControlType.EXIT, r1, MON, "SENT_TO_AGUAS", MON.minusDays(1).atTime(17, 0));
        item(exit, water, 10, 0);
        control(branchId, ControlType.ENTRY, r1, MON, "SENT_TO_AGUAS", MON.atTime(18, 0));

        var lines = repository.findControlLines(scope(), new MetricsRange(MON, MON, MON));

        assertThat(lines).hasSize(2).allSatisfy(l -> assertThat(l.controllerName()).isNull());
        assertThat(lines).allSatisfy(l -> assertThat(l.truckOrdered()).isTrue()); // column default
    }

    // ---------- helpers ----------

    private MetricsScope scope() {
        return new MetricsScope(false, branchId);
    }

    private UUID branch() {
        var id = UUID.randomUUID();
        jdbc.update("INSERT INTO branches (id, name, code, active) VALUES (?, ?, ?, true)",
                id, "Branch " + id, "B-" + id.toString().substring(0, 8));
        return id;
    }

    private UUID route(String prefix) {
        var id = UUID.randomUUID();
        jdbc.update("INSERT INTO routes (id, code, branch_id, active) VALUES (?, ?, ?, true)",
                id, prefix + "-" + id, branchId);
        return id;
    }

    private UUID product(String name, int displayOrder, boolean fullEqualsTotal) {
        return product(name, displayOrder, fullEqualsTotal, ProductType.RETORNABLE);
    }

    private UUID product(String name, int displayOrder, boolean fullEqualsTotal, ProductType type) {
        var id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO products (id, code, name, display_order, type, unit, full_equals_total)
                VALUES (?, ?, ?, ?, ?, 'UNIDAD', ?)""",
                id, "P-" + id, name, displayOrder, type.name(), fullEqualsTotal);
        return id;
    }

    private UUID user(String name) {
        var id = UUID.randomUUID();
        jdbc.update("INSERT INTO users (id, name, username, password, role, active) VALUES (?, ?, ?, 'x', 'CONTROLADOR', true)",
                id, name, "u-" + id);
        return id;
    }

    private void controller(UUID controlId, UUID userId, boolean truckOrdered) {
        jdbc.update("UPDATE stock_controls SET controller_id = ?, truck_ordered = ? WHERE id = ?", userId, truckOrdered, controlId);
    }

    private UUID control(UUID branch, ControlType type, UUID routeId, LocalDate date, String status,
                         LocalDateTime createdAt) {
        var id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO stock_controls (id, type, status, branch_id, route_id, control_date, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)""",
                id, type.name(), status, branch, routeId, date, createdAt, createdAt);
        return id;
    }

    private void item(UUID controlId, UUID productId, int total, int full) {
        jdbc.update("""
                INSERT INTO stock_control_items (id, stock_control_id, product_id, total_quantity, full_quantity)
                VALUES (?, ?, ?, ?, ?)""",
                UUID.randomUUID(), controlId, productId, total, full);
    }

    private static ControlLine line(List<ControlLine> lines, ControlType type, UUID productId) {
        return lines.stream()
                .filter(l -> l.type() == type && l.product() != null && l.product().id().equals(productId))
                .findFirst().orElseThrow();
    }
}
