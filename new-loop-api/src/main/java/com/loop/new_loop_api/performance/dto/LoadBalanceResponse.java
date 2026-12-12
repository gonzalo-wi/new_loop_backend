package com.loop.new_loop_api.performance.dto;

import java.time.LocalDate;
import java.util.List;

/** Loaded versus returned full, per trip (route and control date) and product (spec 010). */
public record LoadBalanceResponse(LocalDate from, LocalDate to, List<Row> rows) {

    /** {@code loaded}: units in the EXIT control; {@code returnedFull}: full units in the ENTRY control. */
    public record Row(LocalDate date, String routeCode, String branchName, String productCode, String productName,
                      int loaded, int returnedFull) {}
}
