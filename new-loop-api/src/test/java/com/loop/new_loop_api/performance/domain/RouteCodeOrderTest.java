package com.loop.new_loop_api.performance.domain;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RouteCodeOrderTest {

    @Test
    void shouldOrderByTheNumberInTheCodeNotByItsText() {
        assertThat(sorted("Rto 10", "Rto 2", "Rto 1", "Rto 179")).containsExactly("Rto 1", "Rto 2", "Rto 10", "Rto 179");
    }

    @Test
    void shouldPutCodesWithoutANumberAfterTheNumberedOnesAlphabetically() {
        assertThat(sorted("especial", "Rto 30", "Auxiliar", "5")).containsExactly("5", "Rto 30", "Auxiliar", "especial");
    }

    @Test
    void shouldBreakSameNumberTiesByCode() {
        assertThat(sorted("Rto 5 viejo", "RTO 5", "Rto 5")).containsExactly("RTO 5", "Rto 5", "Rto 5 viejo");
    }

    @Test
    void shouldPutAMissingCodeLast() {
        assertThat(sorted(null, "Especial", "Rto 1")).containsExactly("Rto 1", "Especial", null);
    }

    private static List<String> sorted(String... codes) {
        var list = new ArrayList<>(Arrays.asList(codes));
        list.sort(RouteCodeOrder.COMPARATOR);
        return list;
    }
}
