package com.loop.new_loop_api.integrations.cafe.domain;

import java.time.LocalDateTime;

/** @param nextAt when the next attempt is due; only set for {@link Status#WAIT} */
public record RetryDecision(Status status, LocalDateTime nextAt) {

    public enum Status {
        DUE,
        WAIT,
        /** The retry limit was reached. */
        EXHAUSTED,
        /** A conflicted exit whose next attempt would fall after its control date. */
        WINDOW_ENDED
    }

    public static RetryDecision due() {
        return new RetryDecision(Status.DUE, null);
    }

    public static RetryDecision waitUntil(LocalDateTime nextAt) {
        return new RetryDecision(Status.WAIT, nextAt);
    }

    public static RetryDecision exhausted() {
        return new RetryDecision(Status.EXHAUSTED, null);
    }

    public static RetryDecision windowEnded() {
        return new RetryDecision(Status.WINDOW_ENDED, null);
    }
}
