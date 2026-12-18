package com.loop.new_loop_api.performance.config;

import com.loop.new_loop_api.performance.domain.AlwaysReturnCodes;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class LoadBalanceConfigTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(LoadBalanceConfig.class);

    @Test
    void shouldUseTheDefaultCodesWhenThePropertyIsNotSet() {
        runner.run(context -> {
            var codes = context.getBean(AlwaysReturnCodes.class);
            assertThat(codes.contains("3")).isTrue();
            assertThat(codes.contains("pm")).isTrue();
            assertThat(codes.contains("B20")).isFalse();
        });
    }

    @Test
    void shouldUseTheConfiguredCodes() {
        runner.withPropertyValues("loop.analytics.load-balance.always-return-codes= X1 , y2 ").run(context -> {
            var codes = context.getBean(AlwaysReturnCodes.class);
            assertThat(codes.contains("x1")).isTrue();
            assertThat(codes.contains("Y2")).isTrue();
            assertThat(codes.contains("3")).isFalse();
        });
    }
}
