package com.loop.new_loop_api.stockcontrols.domain;

import com.loop.new_loop_api.branches.entity.Branch;
import com.loop.new_loop_api.routes.entity.Route;
import com.loop.new_loop_api.stockcontrols.entity.StockControl;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class PendingArrivalOrderTest {

    private static StockControl exit(String branchName, String routeCode) {
        return StockControl.builder()
                .branch(Branch.builder().name(branchName).build())
                .route(Route.builder().code(routeCode).build())
                .build();
    }

    private static List<String> sorted(StockControl... exits) {
        return Stream.of(exits)
                .sorted(PendingArrivalOrder.COMPARATOR)
                .map(e -> e.getBranch().getName() + "/" + e.getRoute().getCode())
                .toList();
    }

    @Test
    void shouldOrderRoutesByNumberNotByText() {
        assertThat(sorted(exit("Ciudadela", "Rto 10"), exit("Ciudadela", "Rto 2"), exit("Ciudadela", "Rto 1")))
                .containsExactly("Ciudadela/Rto 1", "Ciudadela/Rto 2", "Ciudadela/Rto 10");
    }

    @Test
    void shouldOrderByBranchNameIgnoringCaseBeforeRoute() {
        assertThat(sorted(exit("La Plata", "Rto 1"), exit("ciudadela", "Rto 200"), exit("Burzaco", "Rto 300")))
                .containsExactly("Burzaco/Rto 300", "ciudadela/Rto 200", "La Plata/Rto 1");
    }

    @Test
    void shouldPutCodesWithoutNumberLastAlphabetically() {
        assertThat(sorted(exit("Ciudadela", "Planta"), exit("Ciudadela", "Extra"), exit("Ciudadela", "99")))
                .containsExactly("Ciudadela/99", "Ciudadela/Extra", "Ciudadela/Planta");
    }

    @Test
    void shouldOrderSameNumberInDifferentFormatsByText() {
        assertThat(sorted(exit("Ciudadela", "Rto 2"), exit("Ciudadela", "2")))
                .containsExactly("Ciudadela/2", "Ciudadela/Rto 2");
    }
}
