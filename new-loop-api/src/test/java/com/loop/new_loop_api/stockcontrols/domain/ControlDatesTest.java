package com.loop.new_loop_api.stockcontrols.domain;

import com.loop.new_loop_api.common.entity.Business;
import com.loop.new_loop_api.stockcontrols.entity.ControlType;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class ControlDatesTest {

    // 2026-12-23 is a Wednesday, 2026-12-26 a Saturday.
    @ParameterizedTest
    @CsvSource({
            "EXIT,  COFFEE, 2026-12-23, 2026-12-23",
            "EXIT,  COFFEE, 2026-12-26, 2026-12-26",
            "ENTRY, COFFEE, 2026-12-26, 2026-12-26",
            "EXIT,  WATER,  2026-12-23, 2026-12-24",
            "EXIT,  WATER,  2026-12-26, 2026-12-28",
            "ENTRY, WATER,  2026-12-26, 2026-12-26"
    })
    void shouldDefaultTheControlDateByTypeAndBusiness(ControlType type, Business business,
                                                      LocalDate today, LocalDate expected) {
        assertThat(ControlDates.defaultDate(type, business, today)).isEqualTo(expected);
    }
}
