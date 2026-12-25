package com.loop.new_loop_api.integrations.cafe.domain;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class CafeRouteNumberTest {

    @ParameterizedTest
    @CsvSource({"500, 500", "' 503 ', 503"})
    void shouldAnswerTheRouteCodeAsANumber(String code, int expected) {
        assertThat(CafeRouteNumber.of(code)).contains(expected);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"Rto 500", "500A", "50 0", "cafe", "99999999999"})
    void shouldAnswerEmptyWhenTheCodeIsNotAnInteger(String code) {
        assertThat(CafeRouteNumber.of(code)).isEmpty();
    }
}
