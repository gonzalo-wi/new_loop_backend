package com.loop.new_loop_api.integrations.cafe.scheduler;

import com.loop.new_loop_api.integrations.cafe.domain.CafeRetryPolicy;
import com.loop.new_loop_api.integrations.cafe.service.iService.CafeIntegrationService;
import com.loop.new_loop_api.integrations.common.entity.IntegrationAttempt;
import com.loop.new_loop_api.integrations.common.entity.IntegrationLog;
import com.loop.new_loop_api.integrations.common.repository.IntegrationAttemptRepository;
import com.loop.new_loop_api.integrations.common.repository.IntegrationLogRepository;
import com.loop.new_loop_api.stockcontrols.entity.ControlType;
import com.loop.new_loop_api.stockcontrols.entity.StockControl;
import com.loop.new_loop_api.stockcontrols.repository.StockControlRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CafeRetrySchedulerTest {

    private static final ZoneId ZONE = ZoneId.of("America/Argentina/Buenos_Aires");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 3, 10, 10, 0);

    @Mock private IntegrationLogRepository     integrationLogRepository;
    @Mock private IntegrationAttemptRepository attemptRepository;
    @Mock private StockControlRepository       stockControlRepository;
    @Mock private CafeIntegrationService       cafeIntegrationService;

    private CafeRetryScheduler scheduler;

    @BeforeEach
    void setUp() {
        scheduler = schedulerAt(NOW);
    }

    private CafeRetryScheduler schedulerAt(LocalDateTime now) {
        return new CafeRetryScheduler(integrationLogRepository, attemptRepository, stockControlRepository,
                new CafeRetryPolicy(5, Duration.ofMinutes(5), Duration.ofMinutes(15)), cafeIntegrationService,
                Clock.fixed(now.atZone(ZONE).toInstant(), ZONE));
    }

    private record Candidate(IntegrationLog log, StockControl control, IntegrationAttempt attempt) {
    }

    private static Candidate candidate(LocalDateTime attemptedAt) {
        var control = StockControl.builder().id(UUID.randomUUID()).type(ControlType.EXIT)
                .controlDate(NOW.toLocalDate()).build();
        var log = IntegrationLog.builder().id(UUID.randomUUID()).entityId(control.getId()).build();
        var attempt = IntegrationAttempt.builder().integrationLogId(log.getId())
                .attemptedAt(attemptedAt).httpStatus(500).build();
        return new Candidate(log, control, attempt);
    }

    private void stubCandidates(Candidate... candidates) {
        var all = List.of(candidates);
        when(integrationLogRepository.findCafeRetryCandidates(NOW.toLocalDate().minusDays(1), NOW.minusDays(2)))
                .thenReturn(all.stream().map(Candidate::log).toList());
        when(attemptRepository.findByIntegrationLogIdInOrderByAttemptedAtAsc(
                all.stream().map(c -> c.log().getId()).toList()))
                .thenReturn(all.stream().map(Candidate::attempt).toList());
        when(stockControlRepository.findAllById(any())).thenReturn(all.stream().map(Candidate::control).toList());
    }

    @Test
    void shouldRetryOnlyTheLogsThatAreDue() {
        var due = candidate(NOW.minusMinutes(5));
        var waiting = candidate(NOW.minusMinutes(1));
        stubCandidates(due, waiting);

        scheduler.retryFailed();

        verify(cafeIntegrationService).retryIfDue(due.log().getId());
        verify(cafeIntegrationService, never()).retryIfDue(waiting.log().getId());
    }

    @Test
    void shouldKeepGoingWhenOneRetryFails() {
        var failing = candidate(NOW.minusMinutes(9));
        var next = candidate(NOW.minusMinutes(8));
        stubCandidates(failing, next);
        doThrow(new IllegalStateException("boom")).when(cafeIntegrationService).retryIfDue(failing.log().getId());

        scheduler.retryFailed();

        verify(cafeIntegrationService).retryIfDue(next.log().getId());
    }

    @Test
    void shouldAnnounceOnceAWindowThatClosedBetweenTwoPasses() {
        // 409 at 23:44:30: the next slot (23:59:30) still fitted, but the next pass ran after midnight.
        var missed = candidate(NOW.toLocalDate().atTime(23, 44, 30));
        missed.attempt().setHttpStatus(409);
        // 409 at 23:50: the send itself already announced it.
        var announcedBySend = candidate(NOW.toLocalDate().atTime(23, 50));
        announcedBySend.attempt().setHttpStatus(409);
        var afterMidnight = NOW.toLocalDate().plusDays(1).atTime(0, 0, 20);
        var all = List.of(missed, announcedBySend);
        when(integrationLogRepository.findCafeRetryCandidates(any(), any()))
                .thenReturn(all.stream().map(Candidate::log).toList());
        when(attemptRepository.findByIntegrationLogIdInOrderByAttemptedAtAsc(any()))
                .thenReturn(all.stream().map(Candidate::attempt).toList());
        when(stockControlRepository.findAllById(any())).thenReturn(all.stream().map(Candidate::control).toList());
        var lateScheduler = schedulerAt(afterMidnight);

        lateScheduler.retryFailed();
        lateScheduler.retryFailed();

        verify(cafeIntegrationService).announceWindowEnd(missed.log().getId());
        verify(cafeIntegrationService, never()).announceWindowEnd(announcedBySend.log().getId());
        verify(cafeIntegrationService, never()).retryIfDue(any());
    }

    @Test
    void shouldDoNothingWhenThereAreNoCandidates() {
        when(integrationLogRepository.findCafeRetryCandidates(any(), any())).thenReturn(List.of());

        scheduler.retryFailed();

        verifyNoInteractions(attemptRepository, stockControlRepository, cafeIntegrationService);
    }
}
