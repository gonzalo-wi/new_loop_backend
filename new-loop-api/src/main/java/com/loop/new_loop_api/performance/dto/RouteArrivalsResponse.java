package com.loop.new_loop_api.performance.dto;

import java.time.LocalDate;
import java.util.List;

/** Every arrival of a range, one row each, ordered by day, route and time (spec 010). */
public record RouteArrivalsResponse(LocalDate from, LocalDate to, List<Arrival> arrivals) {

    /** {@code date} is the control date; {@code arrivedAt} is the time of day as "HH:mm:ss" (Argentina time). */
    public record Arrival(LocalDate date, String routeCode, String branchName, String arrivedAt) {}
}
