package com.loop.new_loop_api.integrations.odoo.client;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Real JDK HttpClient against a real local server: a hung Odoo must not hold the caller forever. */
class OdooDispatchClientConfigTest {

    private static final Duration SHORT = Duration.ofMillis(300);
    private static final long     HANG_MS = 3_000;

    private HttpServer server;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    private String start() {
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @Test
    void shouldGiveUp_when_odooDoesNotAnswerWithinTheReadTimeout() {
        server.createContext("/api/v1/salida/anular", exchange -> {
            try {
                Thread.sleep(HANG_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        var client = OdooDispatchClientConfig.restClient(SHORT, SHORT);
        var url = start() + "/api/v1/salida/anular";

        var startedAt = System.nanoTime();
        assertThatThrownBy(() -> client.post().uri(url).body("{}").retrieve().toBodilessEntity())
                .isInstanceOf(ResourceAccessException.class);
        assertThat(Duration.ofNanos(System.nanoTime() - startedAt)).isLessThan(Duration.ofMillis(HANG_MS));
    }

    @Test
    void shouldReturnTheBody_when_odooAnswersInTime() {
        server.createContext("/api/v1/salida/anular", exchange -> {
            var body = "{\"result\":{\"success\":true}}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        var client = OdooDispatchClientConfig.restClient(SHORT, Duration.ofSeconds(2));
        var url = start() + "/api/v1/salida/anular";

        var body = client.post().uri(url).body("{}").retrieve().body(String.class);

        assertThat(body).contains("success");
    }
}
