package com.loop.new_loop_api.loadforecast.domain;

import java.time.LocalDate;
import java.util.List;

/** What a route took on one reference day, read from that day's exit control. */
public record ReferenceLoad(LocalDate date, List<LoadedProduct> products) {

    /**
     * False for an exit sent with every product in zero ("Sale sin carga": the truck leaves the plant empty
     * and comes back loaded). That day says nothing about what the route usually takes.
     */
    public boolean carriedProducts() {
        return products.stream().anyMatch(product -> product.quantity() > 0);
    }
}
