package com.loop.new_loop_api.performance.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AlwaysReturnCodesTest {

    @Test
    void shouldMatchEveryCodeOfTheDefaultList() {
        var codes = AlwaysReturnCodes.parse(AlwaysReturnCodes.DEFAULT);

        for (var code : new String[]{"3", "C", "N1", "N", "ZC", "ZR", "PM"}) {
            assertThat(codes.contains(code)).as(code).isTrue();
        }
        assertThat(codes.contains("B20")).isFalse();
        assertThat(codes.contains("N2")).isFalse();
    }

    @Test
    void shouldIgnoreCaseAndSurroundingSpaces() {
        var codes = AlwaysReturnCodes.parse(" zc , n1,pm ");

        assertThat(codes.contains("ZC")).isTrue();
        assertThat(codes.contains(" Zc ")).isTrue();
        assertThat(codes.contains("N1")).isTrue();
        assertThat(codes.contains("pm")).isTrue();
    }

    @Test
    void shouldIgnoreBlankEntries() {
        var codes = AlwaysReturnCodes.parse(",, ,C,");

        assertThat(codes.contains("")).isFalse();
        assertThat(codes.contains(" ")).isFalse();
        assertThat(codes.contains("C")).isTrue();
    }

    @Test
    void shouldMatchNothingWhenEmptyOrNull() {
        assertThat(AlwaysReturnCodes.parse("").contains("C")).isFalse();
        assertThat(AlwaysReturnCodes.parse(null).contains("C")).isFalse();
        assertThat(AlwaysReturnCodes.parse("C").contains(null)).isFalse();
    }
}
