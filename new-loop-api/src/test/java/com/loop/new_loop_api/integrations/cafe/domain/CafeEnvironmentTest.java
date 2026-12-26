package com.loop.new_loop_api.integrations.cafe.domain;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CafeEnvironmentTest {

    @ParameterizedTest
    @CsvSource({"PRUEBA, PRUEBA", "TEST, TEST", "PROD, PROD", "prod, PROD", "' PROD ', PROD", "Prueba, PRUEBA"})
    void shouldParseIgnoringCaseAndSurroundingSpaces(String value, CafeEnvironment expected) {
        assertThat(CafeEnvironment.parse(value)).isEqualTo(expected);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"PRODUCCION", "   "})
    void shouldRejectAnyOtherValueNamingIt(String value) {
        assertThatThrownBy(() -> CafeEnvironment.parse(value))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Invalid integrations.cafe.environment: '" + value + "' (expected PRUEBA, TEST or PROD)");
    }
}
