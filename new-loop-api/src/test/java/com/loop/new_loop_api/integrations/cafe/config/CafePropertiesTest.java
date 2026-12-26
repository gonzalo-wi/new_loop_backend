package com.loop.new_loop_api.integrations.cafe.config;

import com.loop.new_loop_api.integrations.cafe.domain.CafeEnvironment;
import com.loop.new_loop_api.integrations.cafe.domain.CafeRetryPolicy;
import com.loop.new_loop_api.integrations.cafe.domain.RetryDecision;
import com.loop.new_loop_api.stockcontrols.entity.ControlType;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CafePropertiesTest {

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner().withUserConfiguration(CafeProperties.class);

    @Test
    void shouldUsePruebaWhenTheEnvironmentIsNotSet() {
        runner.run(context -> assertThat(context.getBean(CafeEnvironment.class)).isEqualTo(CafeEnvironment.PRUEBA));
    }

    @Test
    void shouldUseTheConfiguredEnvironment() {
        runner.withPropertyValues("integrations.cafe.environment=prod")
                .run(context -> assertThat(context.getBean(CafeEnvironment.class)).isEqualTo(CafeEnvironment.PROD));
    }

    @Test
    void shouldNotStartWithAnInvalidEnvironment() {
        runner.withPropertyValues("integrations.cafe.environment=PRODUCCION")
                .run(context -> assertThat(context).getFailure()
                        .rootCause()
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("'PRODUCCION'"));
    }

    @Test
    void shouldBuildTheRetryPolicyFromTheConfiguredLimits() {
        var start = LocalDateTime.of(2026, 3, 10, 10, 0);
        runner.withPropertyValues("integrations.aguas.retry-interval-ms=60000",
                        "integrations.cafe.conflict-retry-interval=PT2M")
                .run(context -> {
                    var policy = context.getBean(CafeRetryPolicy.class);
                    var error = List.of(new CafeRetryPolicy.Attempt(start, 500));
                    var conflict = List.of(new CafeRetryPolicy.Attempt(start, 409));

                    assertThat(policy.decide(ControlType.EXIT, start.toLocalDate(), error, start))
                            .isEqualTo(RetryDecision.waitUntil(start.plusMinutes(1)));
                    assertThat(policy.decide(ControlType.EXIT, start.toLocalDate(), conflict, start))
                            .isEqualTo(RetryDecision.waitUntil(start.plusMinutes(2)));
                });
    }
}
