package com.loop.new_loop_api.integrations.cafe.domain;

import com.loop.new_loop_api.stockcontrols.entity.ControlType;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

/**
 * When a failed Café send is tried again. It depends only on the latest answer: an EXIT answered 409 (Café
 * is not ready for that date yet) is retried until its control date ends and those answers don't count;
 * anything else is retried a limited number of times. All times are Argentina local time.
 */
public class CafeRetryPolicy {

    private static final int CONFLICT = 409;

    private final int      maxRetries;
    private final Duration retryInterval;
    private final Duration conflictRetryInterval;

    public CafeRetryPolicy(int maxRetries, Duration retryInterval, Duration conflictRetryInterval) {
        this.maxRetries            = maxRetries;
        this.retryInterval         = retryInterval;
        this.conflictRetryInterval = conflictRetryInterval;
    }

    /** @param httpStatus null when there was no answer */
    public record Attempt(LocalDateTime at, Integer httpStatus) {
    }

    /** @param attempts ordered by time; the first one is the original send */
    public RetryDecision decide(ControlType type, LocalDate controlDate, List<Attempt> attempts, LocalDateTime now) {
        var last = attempts.getLast();
        if (isExitConflict(type, last)) {
            var next = last.at().plus(conflictRetryInterval);
            var windowEnd = controlDate.atTime(LocalTime.MAX);
            // "now" too: a late pass must not send an exit whose date is already past.
            if (next.isAfter(windowEnd) || now.isAfter(windowEnd)) {
                return RetryDecision.windowEnded();
            }
            return dueOrWait(next, now);
        }
        if (countedRetries(type, attempts) >= maxRetries) {
            return RetryDecision.exhausted();
        }
        return dueOrWait(last.at().plus(retryInterval), now);
    }

    /** Retries that consume the limit: every one after the original send, except the conflicts of an exit. */
    public int countedRetries(ControlType type, List<Attempt> attempts) {
        return (int) attempts.stream()
                .skip(1)
                .filter(attempt -> !isExitConflict(type, attempt))
                .count();
    }

    private static RetryDecision dueOrWait(LocalDateTime next, LocalDateTime now) {
        return next.isAfter(now) ? RetryDecision.waitUntil(next) : RetryDecision.due();
    }

    private static boolean isExitConflict(ControlType type, Attempt attempt) {
        return type == ControlType.EXIT && attempt.httpStatus() != null && attempt.httpStatus() == CONFLICT;
    }
}
