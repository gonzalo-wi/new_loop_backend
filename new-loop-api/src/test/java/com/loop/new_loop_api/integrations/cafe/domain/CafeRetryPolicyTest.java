package com.loop.new_loop_api.integrations.cafe.domain;

import com.loop.new_loop_api.integrations.cafe.domain.CafeRetryPolicy.Attempt;
import com.loop.new_loop_api.stockcontrols.entity.ControlType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CafeRetryPolicyTest {

    private static final LocalDate DAY = LocalDate.of(2026, 3, 10);

    private final CafeRetryPolicy policy = new CafeRetryPolicy(5, Duration.ofMinutes(5), Duration.ofMinutes(15));

    private static LocalDateTime at(int hour, int minute) {
        return DAY.atTime(hour, minute);
    }

    private static Attempt attempt(LocalDateTime time, Integer status) {
        return new Attempt(time, status);
    }

    private RetryDecision exit(LocalDateTime now, Attempt... attempts) {
        return policy.decide(ControlType.EXIT, DAY, List.of(attempts), now);
    }

    private static List<Attempt> everyMinute(int count, Integer status) {
        var attempts = new ArrayList<Attempt>();
        for (int i = 0; i < count; i++) {
            attempts.add(attempt(at(10, i), status));
        }
        return attempts;
    }

    @Test
    void shouldRetryOtherErrorsFiveMinutesAfterTheLastAttempt() {
        var first = attempt(at(10, 0), 500);

        assertThat(exit(at(10, 4), first)).isEqualTo(RetryDecision.waitUntil(at(10, 5)));
        assertThat(exit(at(10, 5), first)).isEqualTo(RetryDecision.due());
        assertThat(exit(at(11, 0), first)).isEqualTo(RetryDecision.due());
    }

    @Test
    void shouldTreatNoAnswerAsAnyOtherError() {
        assertThat(exit(at(10, 5), attempt(at(10, 0), null))).isEqualTo(RetryDecision.due());
    }

    @Test
    void shouldStopAfterFiveRetries() {
        var fourRetries = everyMinute(5, 500);
        var fiveRetries = everyMinute(6, 500);

        assertThat(policy.decide(ControlType.EXIT, DAY, fourRetries, at(11, 0))).isEqualTo(RetryDecision.due());
        assertThat(policy.decide(ControlType.EXIT, DAY, fiveRetries, at(11, 0))).isEqualTo(RetryDecision.exhausted());
    }

    @Test
    void shouldRetryAConflictedExitEveryFifteenMinutesWithoutCounting() {
        var attempts = everyMinute(20, 409);

        assertThat(policy.decide(ControlType.EXIT, DAY, attempts, at(10, 33)))
                .isEqualTo(RetryDecision.waitUntil(at(10, 34)));
        assertThat(policy.decide(ControlType.EXIT, DAY, attempts, at(10, 34))).isEqualTo(RetryDecision.due());
    }

    @Test
    void shouldStillRetryAt2355WhenTheConflictWasAt2340() {
        var conflict = attempt(at(23, 40), 409);

        assertThat(exit(at(23, 41), conflict)).isEqualTo(RetryDecision.waitUntil(at(23, 55)));
        assertThat(exit(at(23, 55), conflict)).isEqualTo(RetryDecision.due());
    }

    @Test
    void shouldEndTheWindowWhenTheNextRetryWouldFallAfterTheControlDate() {
        assertThat(exit(at(23, 51), attempt(at(23, 50), 409))).isEqualTo(RetryDecision.windowEnded());
    }

    @Test
    void shouldNotSendAPastDatedExitWhenTheTickRunsAfterMidnight() {
        var conflict = attempt(at(23, 44).plusSeconds(30), 409);

        assertThat(exit(at(23, 45), conflict))
                .isEqualTo(RetryDecision.waitUntil(at(23, 59).plusSeconds(30)));
        assertThat(exit(DAY.plusDays(1).atTime(0, 0, 20), conflict)).isEqualTo(RetryDecision.windowEnded());
    }

    @Test
    void shouldEndTheWindowOfAPastControlDate() {
        var conflict = attempt(at(10, 0), 409);

        assertThat(exit(DAY.plusDays(2).atTime(8, 0), conflict)).isEqualTo(RetryDecision.windowEnded());
    }

    @Test
    void shouldKeepRetryingAConflictedExitDatedForALaterDay() {
        var conflict = attempt(at(23, 50), 409);

        assertThat(policy.decide(ControlType.EXIT, DAY.plusDays(1), List.of(conflict), DAY.plusDays(1).atTime(0, 5)))
                .isEqualTo(RetryDecision.due());
    }

    @Test
    void shouldSwitchPolicyWithTheLatestAnswer() {
        var conflict = attempt(at(10, 0), 409);
        var error    = attempt(at(10, 15), 500);
        var again    = attempt(at(10, 20), 409);

        assertThat(exit(at(10, 16), conflict, error)).isEqualTo(RetryDecision.waitUntil(at(10, 20)));
        assertThat(exit(at(10, 21), conflict, error, again)).isEqualTo(RetryDecision.waitUntil(at(10, 35)));
    }

    @Test
    void shouldCountOnlyNonConflictRetriesAfterAConflictTurnsIntoAnError() {
        var attempts = everyMinute(10, 409);
        attempts.add(attempt(at(10, 30), 500));

        assertThat(policy.decide(ControlType.EXIT, DAY, attempts, at(10, 35))).isEqualTo(RetryDecision.due());
    }

    @ParameterizedTest
    @EnumSource(value = ControlType.class, names = "ENTRY")
    void shouldTreatAConflictOnAnEntryAsAnyOtherError(ControlType type) {
        assertThat(policy.decide(type, DAY, List.of(attempt(at(10, 0), 409)), at(10, 5)))
                .isEqualTo(RetryDecision.due());
        assertThat(policy.decide(type, DAY, everyMinute(6, 409), at(11, 0))).isEqualTo(RetryDecision.exhausted());
    }
}
