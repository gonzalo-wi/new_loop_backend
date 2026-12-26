package com.loop.new_loop_api.stockcontrols.domain;

import com.loop.new_loop_api.stockcontrols.entity.ControlType;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class UsefulLineTest {

    @ParameterizedTest
    @CsvSource({
            "ENTRY, 0, 0, 0, false",
            "ENTRY, 1, 0, 0, true",
            "ENTRY, 0, 1, 0, true",
            "ENTRY, 0, 0, 1, true",
            "EXIT,  0, 0, 0, false",
            "EXIT,  1, 0, 0, true",
            "EXIT,  0, 1, 1, false"
    })
    void shouldTellWhetherALineHasSomethingToReport(ControlType type, int total, int full, int exchange,
                                                    boolean expected) {
        assertThat(UsefulLine.isUseful(type, total, full, exchange)).isEqualTo(expected);
    }
}
