package com.loop.new_loop_api.performance.domain;

import com.loop.new_loop_api.performance.dto.LoadBalanceResponse;
import com.loop.new_loop_api.performance.dto.LoadBalanceResponse.Row;
import com.loop.new_loop_api.products.entity.ProductType;
import com.loop.new_loop_api.stockcontrols.entity.ControlType;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Pairs the EXIT and the ENTRY control of each trip (route and control date) and compares, per product,
 * what was loaded with what came back full (spec 010). Pure: no I/O and no clock.
 */
public final class LoadBalanceCalculator {

    private static final Comparator<ProductBalance> ORDER = Comparator
            .comparing((ProductBalance b) -> b.trip.controlDate())
            .thenComparing(b -> b.trip.routeCode(), RouteCodeOrder.COMPARATOR)
            .thenComparing(b -> b.trip.branchName(), Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparingInt(b -> b.product.displayOrder())
            .thenComparing(b -> b.product.name(), String.CASE_INSENSITIVE_ORDER)
            .thenComparing(b -> b.product.code());

    /** {@code fullEqualsTotal}: equipment (pallets, racks, carts); it is returned flagged as always returning. */
    public record Product(UUID id, String code, String name, int displayOrder, boolean fullEqualsTotal,
                          ProductType type) {}

    /**
     * One item of a non-cancelled control. A control without items comes as a single line with a null
     * product: it still proves the control exists (an entry that came back with nothing). {@code controllerName}
     * is null when the control has no controller recorded.
     */
    public record ControlLine(ControlType type, String branchName, UUID routeId, String routeCode,
                              LocalDate controlDate, Product product, int totalQuantity, int fullQuantity,
                              String controllerName, boolean truckOrdered) {}

    private record TripKey(UUID routeId, LocalDate controlDate) {}

    private static final class Trip {
        private final ControlLine first;
        private final Map<UUID, ProductBalance> products = new LinkedHashMap<>();
        private ControlLine exitControl;
        private ControlLine entryControl;

        Trip(ControlLine first) {
            this.first = first;
        }

        LocalDate controlDate() { return first.controlDate(); }
        String exitControllerName()    { return exitControl == null ? null : exitControl.controllerName(); }
        String entryControllerName()   { return entryControl == null ? null : entryControl.controllerName(); }
        Boolean exitTruckOrdered()     { return exitControl == null ? null : exitControl.truckOrdered(); }
        Boolean entryTruckOrdered()    { return entryControl == null ? null : entryControl.truckOrdered(); }
        String routeCode()      { return first.routeCode(); }
        String branchName()     { return first.branchName(); }

        void add(ControlLine line) {
            var exit = line.type() == ControlType.EXIT;
            if (exit && exitControl == null) exitControl = line;
            if (!exit && entryControl == null) entryControl = line;
            if (line.product() == null) return;
            var balance = products.computeIfAbsent(line.product().id(), id -> new ProductBalance(this, line.product()));
            if (exit) balance.loaded += line.totalQuantity(); else balance.returnedFull += line.fullQuantity();
        }

        boolean complete() {
            return exitControl != null && entryControl != null;
        }

        Stream<ProductBalance> loadBalances() {
            return products.values().stream().filter(ProductBalance::hasQuantity);
        }
    }

    private static final class ProductBalance {
        private final Trip trip;
        private final Product product;
        private int loaded;
        private int returnedFull;

        ProductBalance(Trip trip, Product product) {
            this.trip = trip;
            this.product = product;
        }

        boolean hasQuantity() {
            return loaded != 0 || returnedFull != 0;
        }

        Row toRow(AlwaysReturnCodes alwaysReturn) {
            var returnsAlways = alwaysReturn.contains(product.code()) || product.fullEqualsTotal();
            return new Row(trip.controlDate(), trip.routeCode(), trip.branchName(), product.code(), product.name(),
                    loaded, returnedFull, product.displayOrder(), product.type(), returnsAlways,
                    trip.exitControllerName(), trip.entryControllerName(),
                    trip.exitTruckOrdered(), trip.entryTruckOrdered());
        }
    }

    private LoadBalanceCalculator() {
    }

    public static LoadBalanceResponse calculate(LocalDate from, LocalDate to, List<ControlLine> lines,
                                                AlwaysReturnCodes alwaysReturn) {
        var trips = new LinkedHashMap<TripKey, Trip>();
        for (var line : lines) {
            trips.computeIfAbsent(new TripKey(line.routeId(), line.controlDate()), key -> new Trip(line)).add(line);
        }
        var rows = trips.values().stream()
                .filter(Trip::complete)
                .flatMap(Trip::loadBalances)
                .sorted(ORDER)
                .map(balance -> balance.toRow(alwaysReturn))
                .toList();
        return new LoadBalanceResponse(from, to, rows);
    }
}
