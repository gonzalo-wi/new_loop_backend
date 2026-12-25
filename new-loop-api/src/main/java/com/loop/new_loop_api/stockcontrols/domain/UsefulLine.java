package com.loop.new_loop_api.stockcontrols.domain;

import com.loop.new_loop_api.stockcontrols.entity.ControlType;

/** Whether a product line has anything to report: ENTRY counts total, full and exchange; EXIT only total. */
public final class UsefulLine {

    private UsefulLine() {
    }

    public static boolean isUseful(ControlType type, Integer total, Integer full, Integer exchange) {
        if (type == ControlType.EXIT) {
            return isPositive(total);
        }
        return isPositive(total) || isPositive(full) || isPositive(exchange);
    }

    private static boolean isPositive(Integer quantity) {
        return quantity != null && quantity > 0;
    }
}
