package com.loop.new_loop_api.common.entity;

/** The company a route or product belongs to (spec 012). Rows without one are Water. */
public enum Business {
    WATER,
    COFFEE;

    public static Business defaultIfNull(Business business) {
        return business != null ? business : WATER;
    }
}
