package com.loop.new_loop_api.integrations.cafe.scheduler;

import com.loop.new_loop_api.integrations.cafe.domain.CafeRetryPolicy;
import com.loop.new_loop_api.integrations.cafe.domain.RetryDecision;
import com.loop.new_loop_api.integrations.cafe.mapper.CafeAttemptMapper;
import com.loop.new_loop_api.integrations.cafe.service.iService.CafeIntegrationService;
import com.loop.new_loop_api.integrations.common.entity.IntegrationAttempt;
import com.loop.new_loop_api.integrations.common.entity.IntegrationLog;
import com.loop.new_loop_api.integrations.common.repository.IntegrationAttemptRepository;
import com.loop.new_loop_api.integrations.common.repository.IntegrationLogRepository;
import com.loop.new_loop_api.stockcontrols.entity.StockControl;
import com.loop.new_loop_api.stockcontrols.repository.StockControlRepository;
import lombok.RequiredArgsConstructor;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Retries failed Café sends when the retry policy says they are due. */
@Component
@RequiredArgsConstructor
public class CafeRetryScheduler {

    private static final Logger log = LoggerFactory.getLogger(CafeRetryScheduler.class);

    // Older sends can never be due: see IntegrationLogRepository.findCafeRetryCandidates.
    private static final int EXIT_DAYS_BACK  = 1;
    private static final int ENTRY_DAYS_BACK = 2;

    private final IntegrationLogRepository     integrationLogRepository;
    private final IntegrationAttemptRepository attemptRepository;
    private final StockControlRepository       stockControlRepository;
    private final CafeRetryPolicy              retryPolicy;
    private final CafeIntegrationService       cafeIntegrationService;
    private final Clock                        clock;

    // Window ends already logged by this process; a restart may log one of them once more.
    private final Set<UUID> announced = new HashSet<>();

    @Scheduled(initialDelayString = "${integrations.aguas.retry-initial-delay-ms}",
               fixedDelayString   = "${integrations.cafe.retry-tick-ms}")
    @SchedulerLock(name = "cafeRetryScheduler.retryFailed", lockAtMostFor = "PT30M", lockAtLeastFor = "PT30S")
    public void retryFailed() {
        var now = LocalDateTime.now(clock);
        var candidates = integrationLogRepository.findCafeRetryCandidates(
                now.toLocalDate().minusDays(EXIT_DAYS_BACK), now.minusDays(ENTRY_DAYS_BACK));
        if (candidates.isEmpty()) return;

        announced.retainAll(candidates.stream().map(IntegrationLog::getId).toList());

        var attempts = attemptRepository
                .findByIntegrationLogIdInOrderByAttemptedAtAsc(candidates.stream().map(IntegrationLog::getId).toList())
                .stream()
                .collect(Collectors.groupingBy(IntegrationAttempt::getIntegrationLogId));
        var controls = stockControlRepository
                .findAllById(candidates.stream().map(IntegrationLog::getEntityId).toList())
                .stream()
                .collect(Collectors.toMap(StockControl::getId, Function.identity()));

        for (var candidate : candidates) {
            var control = controls.get(candidate.getEntityId());
            var history = attempts.get(candidate.getId());
            if (control == null || history == null) continue;

            var policyAttempts = CafeAttemptMapper.toPolicyAttempts(history);
            // This check without the lock only avoids opening a transaction per candidate; retryIfDue decides.
            var status = statusAt(control, policyAttempts, now);
            if (status == RetryDecision.Status.DUE) {
                retry(candidate);
            } else if (status == RetryDecision.Status.WINDOW_ENDED
                    // Still open right after the last attempt: that send did not announce the end.
                    && statusAt(control, policyAttempts, policyAttempts.getLast().at())
                            != RetryDecision.Status.WINDOW_ENDED) {
                announce(candidate);
            }
        }
    }

    private RetryDecision.Status statusAt(StockControl control, List<CafeRetryPolicy.Attempt> attempts,
                                          LocalDateTime time) {
        return retryPolicy.decide(control.getType(), control.getControlDate(), attempts, time).status();
    }

    private void announce(IntegrationLog candidate) {
        if (announced.contains(candidate.getId())) return;
        try {
            cafeIntegrationService.announceWindowEnd(candidate.getId());
            announced.add(candidate.getId());
        } catch (Exception e) {
            log.error("Unexpected error announcing the end of retries of Café log {}", candidate.getId(), e);
        }
    }

    private void retry(IntegrationLog candidate) {
        try {
            cafeIntegrationService.retryIfDue(candidate.getId());
        } catch (Exception e) {
            log.error("Unexpected error retrying Café log {}", candidate.getId(), e);
        }
    }
}
