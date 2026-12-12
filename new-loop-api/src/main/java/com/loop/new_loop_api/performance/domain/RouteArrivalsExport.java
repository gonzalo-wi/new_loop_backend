package com.loop.new_loop_api.performance.domain;

import com.loop.new_loop_api.performance.dto.RouteArrivalsResponse;
import com.loop.new_loop_api.performance.dto.RouteArrivalsResponse.Arrival;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;

/**
 * Orders the arrivals of a range the way the plant reads them: day, then route, then time (spec 010).
 * Pure: no I/O and no clock.
 */
public final class RouteArrivalsExport {

    // Fixed by the contract with the panel; formatted here so it does not depend on JSON defaults.
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private static final Comparator<ArrivalRow> ORDER = Comparator
            .comparing(ArrivalRow::controlDate)
            .thenComparing(ArrivalRow::routeCode, RouteCodeOrder.COMPARATOR)
            .thenComparing(ArrivalRow::arrivedAt)
            .thenComparing(ArrivalRow::branchName, Comparator.nullsLast(Comparator.naturalOrder()));

    /** A non-cancelled ENTRY control; {@code arrivedAt} is when it was created, in Argentina time. */
    public record ArrivalRow(String branchName, String routeCode, LocalDate controlDate, LocalDateTime arrivedAt) {}

    private RouteArrivalsExport() {
    }

    public static RouteArrivalsResponse build(LocalDate from, LocalDate to, List<ArrivalRow> rows) {
        var arrivals = rows.stream()
                .sorted(ORDER)
                .map(row -> new Arrival(row.controlDate(), row.routeCode(), row.branchName(),
                        row.arrivedAt().format(TIME_FORMAT)))
                .toList();
        return new RouteArrivalsResponse(from, to, arrivals);
    }
}
