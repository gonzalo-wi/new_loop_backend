package com.loop.new_loop_api.integrations.common.service;

import com.loop.new_loop_api.integrations.cafe.domain.CafeRetryPolicy;
import com.loop.new_loop_api.integrations.cafe.domain.RetryDecision;
import com.loop.new_loop_api.integrations.cafe.mapper.CafeAttemptMapper;
import com.loop.new_loop_api.integrations.common.dto.IntegrationIssueKind;
import com.loop.new_loop_api.integrations.common.dto.IntegrationIssuesResponse;
import com.loop.new_loop_api.integrations.common.dto.IntegrationIssuesResponse.Issue;
import com.loop.new_loop_api.integrations.common.dto.IntegrationIssuesResponse.Summary;
import com.loop.new_loop_api.integrations.common.entity.IntegrationAttempt;
import com.loop.new_loop_api.integrations.common.entity.IntegrationName;
import com.loop.new_loop_api.integrations.common.entity.IntegrationStatus;
import com.loop.new_loop_api.integrations.common.repository.IntegrationAttemptRepository;
import com.loop.new_loop_api.integrations.common.repository.IntegrationIssueRepository;
import com.loop.new_loop_api.integrations.common.repository.IntegrationIssueRow;
import com.loop.new_loop_api.integrations.common.service.iService.IntegrationIssueService;
import com.loop.new_loop_api.stockcontrols.entity.ControlType;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class IntegrationIssueServiceImpl implements IntegrationIssueService {

    // Most urgent kind first, then the oldest problem first.
    private static final Comparator<Issue> BY_URGENCY = Comparator.comparing(Issue::kind).thenComparing(Issue::since);

    // A failed Aguas delete rolls the cancellation back and the retry handlers can't redo it (they re-send the
    // movement instead), so it always needs someone to cancel the movement again.
    private static final String AGUAS_DELETE_OPERATION = "EQUIPMENT_DELETE";

    private final IntegrationIssueRepository   issueRepository;
    private final IntegrationAttemptRepository attemptRepository;
    private final CafeRetryPolicy              cafeRetryPolicy;
    private final Clock                        clock;

    @Value("${integrations.aguas.max-retries}")
    private int maxRetries;

    @Value("${app.integrations.stuck-after-minutes}")
    private int stuckAfterMinutes;

    @Value("${app.integrations.never-sent-lookback-days}")
    private int neverSentLookbackDays;

    @Override
    @Transactional(readOnly = true)
    public IntegrationIssuesResponse getIssues() {
        var now         = LocalDateTime.now(clock);
        var stuckBefore = now.minusMinutes(stuckAfterMinutes);

        var logIssues = issueRepository.findLogIssues(stuckBefore);
        var neverSent = issueRepository.findNeverSent(stuckBefore, now.minusDays(neverSentLookbackDays));
        var truncated = logIssues.size() >= IntegrationIssueRepository.MAX_ISSUES
                || neverSent.size() >= IntegrationIssueRepository.MAX_ISSUES;

        var rows = new ArrayList<>(logIssues);
        rows.addAll(neverSent);
        var cafeAttempts = cafeAttemptsOf(rows);
        var issues = rows.stream()
                .map(row -> toIssue(row, row.logId() == null ? null : cafeAttempts.get(row.logId()), now))
                .sorted(BY_URGENCY)
                .toList();
        return new IntegrationIssuesResponse(summarize(issues), issues, truncated);
    }

    /** The attempts of every Café log in the result, loaded in one query. */
    private Map<UUID, List<CafeRetryPolicy.Attempt>> cafeAttemptsOf(List<IntegrationIssueRow> rows) {
        var logIds = rows.stream()
                .filter(row -> row.logId() != null && IntegrationName.CAFE.name().equals(row.integration()))
                .map(IntegrationIssueRow::logId)
                .toList();
        if (logIds.isEmpty()) return Map.of();
        return attemptRepository.findByIntegrationLogIdInOrderByAttemptedAtAsc(logIds).stream()
                .collect(Collectors.groupingBy(IntegrationAttempt::getIntegrationLogId,
                        Collectors.collectingAndThen(Collectors.toList(), CafeAttemptMapper::toPolicyAttempts)));
    }

    /** @param cafeAttempts null for anything that is not a Café log with recorded attempts */
    private Issue toIssue(IntegrationIssueRow row, List<CafeRetryPolicy.Attempt> cafeAttempts, LocalDateTime now) {
        var kind       = classify(row);
        var retryCount = row.retryCount();
        // Café decides by its own policy: the stored count includes the conflicts, which don't consume retries.
        if (cafeAttempts != null) {
            var type = ControlType.valueOf(row.entityKind());
            retryCount = cafeRetryPolicy.countedRetries(type, cafeAttempts);
            if (IntegrationStatus.ERROR.name().equals(row.logStatus())) {
                kind = classifyCafe(cafeRetryPolicy.decide(type, row.entityDate(), cafeAttempts, now));
            }
        }
        return new Issue(kind, row.integration(), row.operation(), row.entityName(), row.entityId(),
                row.routeCode(), row.entityKind(), row.entityDate(), row.logId(), retryCount, maxRetries,
                row.lastError(), row.since());
    }

    private static IntegrationIssueKind classifyCafe(RetryDecision decision) {
        return switch (decision.status()) {
            case EXHAUSTED, WINDOW_ENDED -> IntegrationIssueKind.RETRIES_EXHAUSTED;
            case DUE, WAIT               -> IntegrationIssueKind.RETRYING;
        };
    }

    private IntegrationIssueKind classify(IntegrationIssueRow row) {
        if (row.logId() == null) {
            return IntegrationIssueKind.NEVER_SENT;
        }
        if (!IntegrationStatus.ERROR.name().equals(row.logStatus())) {
            return IntegrationIssueKind.STUCK;
        }
        if (AGUAS_DELETE_OPERATION.equals(row.operation()) || row.retryCount() >= maxRetries) {
            return IntegrationIssueKind.RETRIES_EXHAUSTED;
        }
        return IntegrationIssueKind.RETRYING;
    }

    private static Summary summarize(List<Issue> issues) {
        Map<IntegrationIssueKind, Integer> counts = new EnumMap<>(IntegrationIssueKind.class);
        issues.forEach(issue -> counts.merge(issue.kind(), 1, Integer::sum));
        return new Summary(
                counts.getOrDefault(IntegrationIssueKind.RETRIES_EXHAUSTED, 0),
                counts.getOrDefault(IntegrationIssueKind.STUCK, 0),
                counts.getOrDefault(IntegrationIssueKind.NEVER_SENT, 0),
                counts.getOrDefault(IntegrationIssueKind.RETRYING, 0));
    }
}
