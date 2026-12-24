package com.loop.new_loop_api.stockcontrols.repository;

import com.loop.new_loop_api.branches.entity.Branch;
import com.loop.new_loop_api.branches.repository.BranchRepository;
import com.loop.new_loop_api.routes.entity.Route;
import com.loop.new_loop_api.routes.repository.RouteRepository;
import com.loop.new_loop_api.stockcontrols.entity.ControlStatus;
import com.loop.new_loop_api.stockcontrols.entity.ControlType;
import com.loop.new_loop_api.stockcontrols.entity.StockControl;
import com.loop.new_loop_api.support.PostgresIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.UUID;

import static com.loop.new_loop_api.stockcontrols.repository.StockControlSpecification.orderedByRoute;
import static com.loop.new_loop_api.stockcontrols.repository.StockControlSpecification.withFilters;
import static org.assertj.core.api.Assertions.assertThat;

/** The route order of the control list and its paging against a real PostgreSQL (spec 011). */
class StockControlRouteOrderRepositoryTest extends PostgresIntegrationTest {

    // Far in the future so no other test or seed data shares these dates.
    private static final LocalDate DAY = LocalDate.of(2099, 4, 14);

    @Autowired private StockControlRepository stockControlRepository;
    @Autowired private BranchRepository       branchRepository;
    @Autowired private RouteRepository        routeRepository;

    private StockControl exit(Branch branch, String routeCode) {
        var route = routeRepository.save(Route.builder().code(routeCode).branch(branch).active(true).build());
        return stockControlRepository.saveAndFlush(StockControl.builder().type(ControlType.EXIT).branch(branch)
                .route(route).controlDate(DAY).status(ControlStatus.SENT_TO_AGUAS).build());
    }

    @Test
    void shouldPageControlsByRouteNumber() {
        var suffix = UUID.randomUUID().toString().substring(0, 8);
        var branch = branchRepository.save(
                Branch.builder().name("Branch " + suffix).code("B-" + suffix).active(true).build());
        var ten = exit(branch, suffix + "-10");
        var two = exit(branch, suffix + "-2");
        var one = exit(branch, suffix + "-1");
        var spec = withFilters(null, null, null, null, branch.getId(), null, null, null, null)
                .and(orderedByRoute());

        var first  = stockControlRepository.findAll(spec, PageRequest.of(0, 2));
        var second = stockControlRepository.findAll(spec, PageRequest.of(1, 2));

        var ids = new ArrayList<>(first.getContent().stream().map(StockControl::getId).toList());
        second.getContent().forEach(control -> ids.add(control.getId()));
        assertThat(ids).containsExactly(one.getId(), two.getId(), ten.getId());
        assertThat(first.getTotalElements()).isEqualTo(3);
    }
}
