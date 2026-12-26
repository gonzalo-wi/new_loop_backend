package com.loop.new_loop_api.integrations.common.repository;

import com.loop.new_loop_api.integrations.common.entity.IntegrationAttempt;
import com.loop.new_loop_api.integrations.common.entity.IntegrationLog;
import com.loop.new_loop_api.integrations.common.entity.IntegrationName;
import com.loop.new_loop_api.integrations.common.entity.IntegrationStatus;
import com.loop.new_loop_api.support.PostgresIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** V45: the attempts of a log, in order, and removed with it (spec 012). */
class IntegrationAttemptRepositoryTest extends PostgresIntegrationTest {

    @Autowired private IntegrationAttemptRepository attemptRepository;
    @Autowired private IntegrationLogRepository     integrationLogRepository;

    private IntegrationAttempt attempt(IntegrationLog log, LocalDateTime time, Integer status) {
        return attemptRepository.saveAndFlush(IntegrationAttempt.builder()
                .integrationLogId(log.getId()).attemptedAt(time).httpStatus(status).message("m").build());
    }

    @Test
    void shouldListTheAttemptsInOrderAndDeleteThemWithTheirLog() {
        var log = integrationLogRepository.saveAndFlush(IntegrationLog.builder()
                .integrationName(IntegrationName.CAFE).operationType("OUT").entityName("StockControl")
                .status(IntegrationStatus.ERROR).build());
        var start = LocalDateTime.of(2099, 1, 1, 10, 0);
        var second = attempt(log, start.plusMinutes(5), null);
        var first = attempt(log, start, 409);

        assertThat(attemptRepository.findByIntegrationLogIdInOrderByAttemptedAtAsc(List.of(log.getId())))
                .extracting(IntegrationAttempt::getId)
                .containsExactly(first.getId(), second.getId());

        integrationLogRepository.delete(log);
        integrationLogRepository.flush();

        assertThat(attemptRepository.findByIntegrationLogIdInOrderByAttemptedAtAsc(List.of(log.getId()))).isEmpty();
    }
}
