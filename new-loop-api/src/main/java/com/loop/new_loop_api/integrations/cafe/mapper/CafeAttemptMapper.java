package com.loop.new_loop_api.integrations.cafe.mapper;

import com.loop.new_loop_api.integrations.cafe.domain.CafeRetryPolicy;
import com.loop.new_loop_api.integrations.common.entity.IntegrationAttempt;

import java.util.List;

/** Stored attempts as the pure retry policy reads them. */
public final class CafeAttemptMapper {

    private CafeAttemptMapper() {
    }

    public static List<CafeRetryPolicy.Attempt> toPolicyAttempts(List<IntegrationAttempt> attempts) {
        return attempts.stream()
                .map(attempt -> new CafeRetryPolicy.Attempt(attempt.getAttemptedAt(), attempt.getHttpStatus()))
                .toList();
    }
}
