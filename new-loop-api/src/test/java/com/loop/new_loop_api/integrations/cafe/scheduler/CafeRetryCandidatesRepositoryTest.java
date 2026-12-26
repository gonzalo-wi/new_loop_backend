package com.loop.new_loop_api.integrations.cafe.scheduler;

import com.loop.new_loop_api.branches.entity.Branch;
import com.loop.new_loop_api.branches.repository.BranchRepository;
import com.loop.new_loop_api.common.entity.Business;
import com.loop.new_loop_api.integrations.common.entity.IntegrationLog;
import com.loop.new_loop_api.integrations.common.entity.IntegrationName;
import com.loop.new_loop_api.integrations.common.entity.IntegrationStatus;
import com.loop.new_loop_api.integrations.common.repository.IntegrationLogRepository;
import com.loop.new_loop_api.routes.entity.Route;
import com.loop.new_loop_api.routes.repository.RouteRepository;
import com.loop.new_loop_api.stockcontrols.entity.ControlStatus;
import com.loop.new_loop_api.stockcontrols.entity.ControlType;
import com.loop.new_loop_api.stockcontrols.entity.StockControl;
import com.loop.new_loop_api.stockcontrols.repository.StockControlRepository;
import com.loop.new_loop_api.support.PostgresIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The candidates of the Café retry pass against a real PostgreSQL (spec 012). */
class CafeRetryCandidatesRepositoryTest extends PostgresIntegrationTest {

    // Far in the future so no other test or seed data shares these dates.
    private static final LocalDate DAY = LocalDate.of(2099, 5, 14);

    @Autowired private IntegrationLogRepository integrationLogRepository;
    @Autowired private StockControlRepository   stockControlRepository;
    @Autowired private BranchRepository         branchRepository;
    @Autowired private RouteRepository          routeRepository;

    private StockControl control(ControlType type, ControlStatus status, LocalDate date) {
        var suffix = UUID.randomUUID().toString().substring(0, 8);
        var branch = branchRepository.save(
                Branch.builder().name("Branch " + suffix).code("B-" + suffix).active(true).build());
        var route = routeRepository.save(
                Route.builder().code(suffix).branch(branch).business(Business.COFFEE).active(true).build());
        return stockControlRepository.saveAndFlush(StockControl.builder()
                .type(type).branch(branch).route(route).controlDate(date).status(status).build());
    }

    private IntegrationLog log(StockControl control, IntegrationStatus status) {
        return integrationLogRepository.saveAndFlush(IntegrationLog.builder()
                .integrationName(IntegrationName.CAFE).operationType("OUT").entityName("StockControl")
                .entityId(control.getId()).status(status).build());
    }

    @Test
    void shouldAnswerTheLatestFailedLogOfControlsStillInErrorWithinTheBounds() {
        var exit = control(ControlType.EXIT, ControlStatus.AGUAS_ERROR, DAY);
        var superseded = log(exit, IntegrationStatus.ERROR);
        var latest = log(exit, IntegrationStatus.ERROR);
        var oldExit = log(control(ControlType.EXIT, ControlStatus.AGUAS_ERROR, DAY.minusDays(1)),
                IntegrationStatus.ERROR);
        var sent = log(control(ControlType.EXIT, ControlStatus.SENT_TO_AGUAS, DAY), IntegrationStatus.ERROR);
        var entry = log(control(ControlType.ENTRY, ControlStatus.AGUAS_ERROR, DAY), IntegrationStatus.ERROR);

        var recent = integrationLogRepository.findCafeRetryCandidates(DAY, LocalDateTime.now().minusHours(1));
        var later = integrationLogRepository.findCafeRetryCandidates(DAY, LocalDateTime.now().plusHours(1));

        assertThat(recent).extracting(IntegrationLog::getId)
                .contains(latest.getId(), entry.getId())
                .doesNotContain(superseded.getId(), oldExit.getId(), sent.getId());
        assertThat(later).extracting(IntegrationLog::getId)
                .contains(latest.getId())
                .doesNotContain(entry.getId());
    }
}
