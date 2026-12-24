package com.loop.new_loop_api.stockcontrols.domain;

import com.loop.new_loop_api.performance.domain.RouteCodeOrder;
import com.loop.new_loop_api.stockcontrols.entity.StockControl;

import java.util.Comparator;

/** Order of the routes still on the street: by branch, then the way the plant counts routes. */
public final class PendingArrivalOrder {

    public static final Comparator<StockControl> COMPARATOR = Comparator
            .comparing((StockControl exit) -> exit.getBranch().getName(),
                    Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))
            .thenComparing(exit -> exit.getRoute().getCode(), RouteCodeOrder.COMPARATOR);

    private PendingArrivalOrder() {
    }
}
