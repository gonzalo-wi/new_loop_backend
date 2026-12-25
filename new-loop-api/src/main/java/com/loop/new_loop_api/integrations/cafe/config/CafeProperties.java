package com.loop.new_loop_api.integrations.cafe.config;

import com.loop.new_loop_api.integrations.cafe.domain.CafeEnvironment;
import com.loop.new_loop_api.integrations.cafe.domain.CafeRetryPolicy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/** Binds {@code integrations.cafe.*} to the pure domain types, so an invalid value stops the startup. */
@Configuration
public class CafeProperties {

    @Bean
    public CafeEnvironment cafeEnvironment(@Value("${integrations.cafe.environment:PRUEBA}") String environment) {
        return CafeEnvironment.parse(environment);
    }

    /** Normal retries use the same limits as the water ones. */
    @Bean
    public CafeRetryPolicy cafeRetryPolicy(
            @Value("${integrations.aguas.max-retries:5}") int maxRetries,
            @Value("${integrations.aguas.retry-interval-ms:300000}") long retryIntervalMs,
            @Value("${integrations.cafe.conflict-retry-interval:PT15M}") String conflictRetryInterval) {
        return new CafeRetryPolicy(maxRetries, Duration.ofMillis(retryIntervalMs),
                Duration.parse(conflictRetryInterval));
    }
}
