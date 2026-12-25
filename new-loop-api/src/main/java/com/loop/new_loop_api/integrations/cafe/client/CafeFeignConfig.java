package com.loop.new_loop_api.integrations.cafe.client;

import feign.Logger;
import org.springframework.context.annotation.Bean;

/** Full HTTP request/response logging, as for Aguas. Café requests carry no credentials. */
public class CafeFeignConfig {

    @Bean
    Logger.Level feignLoggerLevel() {
        return Logger.Level.FULL;
    }
}
