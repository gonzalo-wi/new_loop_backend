package com.loop.new_loop_api.stockcontrols.domain;

import com.loop.new_loop_api.common.entity.Business;
import com.loop.new_loop_api.stockcontrols.entity.ControlType;

import java.time.DayOfWeek;
import java.time.LocalDate;

/** Default control date when the operator leaves it empty. */
public final class ControlDates {

    private ControlDates() {
    }

    /**
     * Water trucks are loaded the day before they leave, so an exit belongs to the next delivery day (no deliveries
     * on Sunday). Coffee trucks are loaded and leave the same day.
     */
    public static LocalDate defaultDate(ControlType type, Business business, LocalDate today) {
        if (type == ControlType.ENTRY || business == Business.COFFEE) {
            return today;
        }
        var tomorrow = today.plusDays(1);
        return tomorrow.getDayOfWeek() == DayOfWeek.SUNDAY ? tomorrow.plusDays(1) : tomorrow;
    }
}
