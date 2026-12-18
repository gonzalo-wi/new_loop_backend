package com.loop.new_loop_api.performance.config;

import com.loop.new_loop_api.performance.domain.AlwaysReturnCodes;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Binds the always-returning product codes of the load balance export (spec 010) to the pure domain type. */
@Configuration
public class LoadBalanceConfig {

    @Bean
    public AlwaysReturnCodes alwaysReturnCodes(
            @Value("${loop.analytics.load-balance.always-return-codes:" + AlwaysReturnCodes.DEFAULT + "}") String codes) {
        return AlwaysReturnCodes.parse(codes);
    }
}
