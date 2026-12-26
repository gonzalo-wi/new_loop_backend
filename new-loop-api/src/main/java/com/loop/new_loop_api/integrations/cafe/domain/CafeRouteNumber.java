package com.loop.new_loop_api.integrations.cafe.domain;

import java.util.Optional;

/** The route number Café expects: the whole route code as an integer. */
public final class CafeRouteNumber {

    private CafeRouteNumber() {
    }

    public static Optional<Integer> of(String routeCode) {
        if (routeCode == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(Integer.valueOf(routeCode.trim()));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }
}
