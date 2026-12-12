package com.loop.new_loop_api.performance.domain;

import com.loop.new_loop_api.performance.domain.RouteArrivalsExport.ArrivalRow;
import com.loop.new_loop_api.performance.dto.RouteArrivalsResponse.Arrival;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RouteArrivalsExportTest {

    private static final LocalDate DEC_1 = LocalDate.of(2026, 12, 1);
    private static final LocalDate DEC_2 = DEC_1.plusDays(1);

    @Test
    void shouldOrderByDayThenRouteNumberThenArrivalTime() {
        var result = RouteArrivalsExport.build(DEC_1, DEC_2, List.of(
                row("Rto 1", DEC_2, DEC_2.atTime(18, 0)),
                row("Rto 10", DEC_1, DEC_1.atTime(15, 0)),
                row("Especial", DEC_1, DEC_1.atTime(9, 0)),
                row("Rto 2", DEC_1, DEC_1.atTime(19, 30)),
                row("Rto 2", DEC_1, DEC_1.atTime(14, 0))));

        assertThat(result.from()).isEqualTo(DEC_1);
        assertThat(result.to()).isEqualTo(DEC_2);
        assertThat(result.arrivals()).extracting(Arrival::date, Arrival::routeCode, Arrival::arrivedAt).containsExactly(
                org.assertj.core.groups.Tuple.tuple(DEC_1, "Rto 2", "14:00:00"),
                org.assertj.core.groups.Tuple.tuple(DEC_1, "Rto 2", "19:30:00"),
                org.assertj.core.groups.Tuple.tuple(DEC_1, "Rto 10", "15:00:00"),
                org.assertj.core.groups.Tuple.tuple(DEC_1, "Especial", "09:00:00"),
                org.assertj.core.groups.Tuple.tuple(DEC_2, "Rto 1", "18:00:00"));
    }

    @Test
    void shouldFormatTheArrivalTimeToTheSecondWithItsBranch() {
        var result = RouteArrivalsExport.build(DEC_1, DEC_1, List.of(
                new ArrivalRow("Ciudadela", "Rto 7", DEC_1, LocalDateTime.of(2026, 12, 1, 19, 5, 9, 987_654_000))));

        assertThat(result.arrivals()).singleElement().satisfies(a -> {
            assertThat(a.arrivedAt()).isEqualTo("19:05:09");
            assertThat(a.branchName()).isEqualTo("Ciudadela");
        });
    }

    @Test
    void shouldListAnEntryCreatedOnALaterDayUnderItsControlDateAfterTheSameDayOnes() {
        var result = RouteArrivalsExport.build(DEC_1, DEC_1, List.of(
                row("Rto 3", DEC_1, DEC_2.atTime(7, 0)),
                row("Rto 3", DEC_1, DEC_1.atTime(20, 0))));

        assertThat(result.arrivals()).extracting(Arrival::date, Arrival::arrivedAt).containsExactly(
                org.assertj.core.groups.Tuple.tuple(DEC_1, "20:00:00"),
                org.assertj.core.groups.Tuple.tuple(DEC_1, "07:00:00"));
    }

    @Test
    void shouldReturnAnEmptyListWhenNothingArrived() {
        assertThat(RouteArrivalsExport.build(DEC_1, DEC_2, List.of()).arrivals()).isEmpty();
    }

    private static ArrivalRow row(String code, LocalDate date, LocalDateTime createdAt) {
        return new ArrivalRow("Ciudadela", code, date, createdAt);
    }
}
