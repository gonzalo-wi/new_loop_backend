package com.loop.new_loop_api.integrations.odoo.client;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

/**
 * HTTP client for Odoo's salida endpoints (create, validar, disponibles, anular). Validar and anular run inside
 * a user request that holds DB connections, so a hung Odoo must time out instead of blocking it.
 */
@Configuration
public class OdooDispatchClientConfig {

    public static final String REST_CLIENT_BEAN = "odooDispatchRestClient";

    @Bean(name = REST_CLIENT_BEAN)
    public RestClient odooDispatchRestClient(
            @Value("${integrations.odoo.dispatch.connect-timeout-ms}") long connectTimeoutMs,
            @Value("${integrations.odoo.dispatch.read-timeout-ms}") long readTimeoutMs) {
        return restClient(Duration.ofMillis(connectTimeoutMs), Duration.ofMillis(readTimeoutMs));
    }

    /** Also used by tests with small timeouts. */
    public static RestClient restClient(Duration connectTimeout, Duration readTimeout) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(connectTimeout)
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(readTimeout);
        return RestClient.builder().requestFactory(factory).build();
    }
}
