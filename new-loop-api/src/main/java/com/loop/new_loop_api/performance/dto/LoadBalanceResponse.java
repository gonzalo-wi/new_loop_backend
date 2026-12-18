package com.loop.new_loop_api.performance.dto;

import com.loop.new_loop_api.products.entity.ProductType;

import java.time.LocalDate;
import java.util.List;

/** Loaded versus returned full, per trip (route and control date) and product (spec 010). */
public record LoadBalanceResponse(LocalDate from, LocalDate to, List<Row> rows) {

    /**
     * {@code loaded}: units in the EXIT control; {@code returnedFull}: full units in the ENTRY control.
     * From the 2026-12-18 change: {@code productOrder} is the product's display order in the app;
     * {@code alwaysReturns} flags the products that leave and come back (configured list); the controller names
     * and truck-ordered flags belong to the trip's EXIT and ENTRY controls (null when that side is missing)
     * and repeat on every product row of the trip.
     */
    public record Row(LocalDate date, String routeCode, String branchName, String productCode, String productName,
                      int loaded, int returnedFull,
                      int productOrder, ProductType productType, boolean alwaysReturns,
                      String exitControllerName, String entryControllerName,
                      Boolean exitTruckOrdered, Boolean entryTruckOrdered) {}
}
