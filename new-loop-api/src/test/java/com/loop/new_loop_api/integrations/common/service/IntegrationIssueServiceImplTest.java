package com.loop.new_loop_api.integrations.common.service;

import com.loop.new_loop_api.integrations.cafe.domain.CafeRetryPolicy;
import com.loop.new_loop_api.integrations.common.dto.IntegrationIssueKind;
import com.loop.new_loop_api.integrations.common.dto.IntegrationIssuesResponse.Issue;
import com.loop.new_loop_api.integrations.common.entity.IntegrationAttempt;
import com.loop.new_loop_api.integrations.common.repository.IntegrationAttemptRepository;
import com.loop.new_loop_api.integrations.common.repository.IntegrationIssueRepository;
import com.loop.new_loop_api.integrations.common.repository.IntegrationIssueRow;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class IntegrationIssueServiceImplTest {

    private static final int MAX_RETRIES = 5;

    private static final ZoneId ZONE = ZoneId.of("America/Argentina/Buenos_Aires");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 3, 10, 10, 0);

    @Mock private IntegrationIssueRepository   repository;
    @Mock private IntegrationAttemptRepository attemptRepository;

    private IntegrationIssueServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new IntegrationIssueServiceImpl(repository, attemptRepository,
                new CafeRetryPolicy(MAX_RETRIES, Duration.ofMinutes(5), Duration.ofMinutes(15)),
                Clock.fixed(NOW.atZone(ZONE).toInstant(), ZONE));
        ReflectionTestUtils.setField(service, "maxRetries", MAX_RETRIES);
        ReflectionTestUtils.setField(service, "stuckAfterMinutes", 30);
        ReflectionTestUtils.setField(service, "neverSentLookbackDays", 30);
    }

    @Test
    void shouldClassifyEachRowByWhatTheOperatorHasToDo() {
        when(repository.findLogIssues(any())).thenReturn(List.of(
                logRow("ERROR", 2, 10),
                logRow("ERROR", MAX_RETRIES, 20),
                logRow("PENDING", 0, 40)));
        when(repository.findNeverSent(any(), any())).thenReturn(List.of(neverSentRow(50)));

        var issues = service.getIssues().issues();

        assertThat(issues).extracting(Issue::kind).containsExactly(
                IntegrationIssueKind.RETRIES_EXHAUSTED,
                IntegrationIssueKind.STUCK,
                IntegrationIssueKind.NEVER_SENT,
                IntegrationIssueKind.RETRYING);
    }

    @Test
    void shouldCountEachKindInTheSummary() {
        when(repository.findLogIssues(any())).thenReturn(List.of(
                logRow("ERROR", 1, 10),
                logRow("ERROR", 3, 10),
                logRow("ERROR", MAX_RETRIES, 10),
                logRow("RETRYING", 1, 60)));
        when(repository.findNeverSent(any(), any())).thenReturn(List.of());

        var summary = service.getIssues().summary();

        assertThat(summary.retrying()).isEqualTo(2);
        assertThat(summary.retriesExhausted()).isEqualTo(1);
        assertThat(summary.stuck()).isEqualTo(1);
        assertThat(summary.neverSent()).isZero();
    }

    @Test
    void shouldListOldestFirstWithinTheSameKind() {
        var older = logRow("ERROR", MAX_RETRIES, 120);
        var newer = logRow("ERROR", MAX_RETRIES, 10);
        when(repository.findLogIssues(any())).thenReturn(List.of(newer, older));
        when(repository.findNeverSent(any(), any())).thenReturn(List.of());

        var issues = service.getIssues().issues();

        assertThat(issues).extracting(Issue::logId).containsExactly(older.logId(), newer.logId());
    }

    @Test
    void shouldUseTheConfiguredThresholds() {
        when(repository.findLogIssues(any())).thenReturn(List.of());
        when(repository.findNeverSent(any(), any())).thenReturn(List.of());

        service.getIssues();

        var stuck    = ArgumentCaptor.forClass(LocalDateTime.class);
        var lookback = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(repository).findNeverSent(stuck.capture(), lookback.capture());
        assertThat(stuck.getValue()).isEqualTo(NOW.minusMinutes(30));
        assertThat(lookback.getValue()).isEqualTo(NOW.minusDays(30));
    }

    @Test
    void shouldKeepAConflictedCoffeeExitRetryingWhileItsDateHasNotEnded() {
        var row = cafeRow("EXIT", NOW.toLocalDate());
        // Far more attempts than the limit: conflicts don't count.
        stubCafe(row, 409, 409, 409, 409, 409, 409, 409);

        var issues = service.getIssues().issues();

        assertThat(issues).extracting(Issue::kind).containsExactly(IntegrationIssueKind.RETRYING);
        assertThat(issues).extracting(Issue::retryCount).containsExactly(0);
    }

    @Test
    void shouldReportAConflictedCoffeeExitAsExhaustedOnceItsDateEnded() {
        var row = cafeRow("EXIT", NOW.toLocalDate().minusDays(1));
        stubCafe(row, 409, 409);

        var issues = service.getIssues().issues();

        assertThat(issues).extracting(Issue::kind).containsExactly(IntegrationIssueKind.RETRIES_EXHAUSTED);
    }

    @Test
    void shouldCountOnlyTheRetriesThatConsumeTheLimit() {
        var row = cafeRow("EXIT", NOW.toLocalDate());
        // Original send, then two 500s and two 409s; the latest answer is a 500.
        stubCafe(row, 500, 500, 409, 409, 500);

        var issues = service.getIssues().issues();

        assertThat(issues).extracting(Issue::kind).containsExactly(IntegrationIssueKind.RETRYING);
        assertThat(issues).extracting(Issue::retryCount).containsExactly(2);
    }

    @Test
    void shouldReportACoffeeEntryThatUsedUpItsRetries() {
        var row = cafeRow("ENTRY", NOW.toLocalDate());
        stubCafe(row, 409, 409, 409, 409, 409, 409);

        var issues = service.getIssues().issues();

        assertThat(issues).extracting(Issue::kind).containsExactly(IntegrationIssueKind.RETRIES_EXHAUSTED);
        assertThat(issues).extracting(Issue::retryCount).containsExactly(MAX_RETRIES);
    }

    @Test
    void shouldNotLoadAttemptsWhenThereAreNoCoffeeFailures() {
        when(repository.findLogIssues(any())).thenReturn(List.of(logRow("ERROR", 1, 10)));
        when(repository.findNeverSent(any(), any())).thenReturn(List.of());

        service.getIssues();

        verifyNoInteractions(attemptRepository);
    }

    private static IntegrationIssueRow cafeRow(String type, LocalDate date) {
        // The stored count includes conflicts; the panel must not show it.
        return new IntegrationIssueRow(UUID.randomUUID(), "CAFE", "OUT", "StockControl", UUID.randomUUID(),
                "ERROR", 9, "HTTP 409", NOW.minusHours(1), "500", type, date);
    }

    private void stubCafe(IntegrationIssueRow row, int... statuses) {
        when(repository.findLogIssues(any())).thenReturn(List.of(row));
        when(repository.findNeverSent(any(), any())).thenReturn(List.of());
        var attempts = new java.util.ArrayList<IntegrationAttempt>();
        for (int i = 0; i < statuses.length; i++) {
            attempts.add(IntegrationAttempt.builder().integrationLogId(row.logId())
                    .attemptedAt(row.entityDate().atTime(8, 0).plusMinutes(i)).httpStatus(statuses[i]).build());
        }
        when(attemptRepository.findByIntegrationLogIdInOrderByAttemptedAtAsc(List.of(row.logId())))
                .thenReturn(attempts);
    }

    private static IntegrationIssueRow logRow(String status, int retryCount, int minutesAgo) {
        return logRow("EQUIPMENT_OUT", status, retryCount, minutesAgo);
    }

    private static IntegrationIssueRow logRow(String operation, String status, int retryCount, int minutesAgo) {
        return new IntegrationIssueRow(UUID.randomUUID(), "AGUAS", operation, "DispenserMovement", UUID.randomUUID(),
                status, retryCount, "HTTP 500", LocalDateTime.now().minusMinutes(minutesAgo), "Rto 1", "LOAD", LocalDate.now());
    }

    @Test
    void shouldReportAFailedAguasCancellationAsNeedingManualAction() {
        // The retry handlers can't redo a cancellation, so it would otherwise sit at "retrying 0/5" forever.
        when(repository.findLogIssues(any())).thenReturn(List.of(logRow("EQUIPMENT_DELETE", "ERROR", 0, 10)));
        when(repository.findNeverSent(any(), any())).thenReturn(List.of());

        var issues = service.getIssues().issues();

        assertThat(issues).extracting(Issue::kind).containsExactly(IntegrationIssueKind.RETRIES_EXHAUSTED);
    }

    @Test
    void shouldFlagTheListAsTruncatedWhenAQueryHitsItsLimit() {
        var full = java.util.stream.IntStream.range(0, IntegrationIssueRepository.MAX_ISSUES)
                .mapToObj(i -> logRow("ERROR", 1, 10)).toList();
        when(repository.findLogIssues(any())).thenReturn(full);
        when(repository.findNeverSent(any(), any())).thenReturn(List.of());

        assertThat(service.getIssues().truncated()).isTrue();
    }

    @Test
    void shouldNotFlagTheListAsTruncatedBelowTheLimit() {
        when(repository.findLogIssues(any())).thenReturn(List.of(logRow("ERROR", 1, 10)));
        when(repository.findNeverSent(any(), any())).thenReturn(List.of());

        assertThat(service.getIssues().truncated()).isFalse();
    }

    private static IntegrationIssueRow neverSentRow(int minutesAgo) {
        return new IntegrationIssueRow(null, "AGUAS", null, "StockControl", UUID.randomUUID(),
                null, 0, null, LocalDateTime.now().minusMinutes(minutesAgo), "Rto 2", "EXIT", LocalDate.now());
    }
}
