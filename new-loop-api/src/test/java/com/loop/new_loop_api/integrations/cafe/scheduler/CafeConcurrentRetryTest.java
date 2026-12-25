package com.loop.new_loop_api.integrations.cafe.scheduler;

import com.loop.new_loop_api.branches.entity.Branch;
import com.loop.new_loop_api.branches.repository.BranchRepository;
import com.loop.new_loop_api.common.entity.Business;
import com.loop.new_loop_api.integrations.cafe.client.CafeClient;
import com.loop.new_loop_api.integrations.cafe.service.iService.CafeIntegrationService;
import com.loop.new_loop_api.integrations.common.entity.IntegrationAttempt;
import com.loop.new_loop_api.integrations.common.entity.IntegrationLog;
import com.loop.new_loop_api.integrations.common.entity.IntegrationName;
import com.loop.new_loop_api.integrations.common.entity.IntegrationStatus;
import com.loop.new_loop_api.integrations.common.repository.IntegrationAttemptRepository;
import com.loop.new_loop_api.integrations.common.repository.IntegrationLogRepository;
import com.loop.new_loop_api.products.entity.Product;
import com.loop.new_loop_api.products.entity.ProductType;
import com.loop.new_loop_api.products.repository.ProductRepository;
import com.loop.new_loop_api.routes.entity.Route;
import com.loop.new_loop_api.routes.repository.RouteRepository;
import com.loop.new_loop_api.stockcontrols.entity.ControlStatus;
import com.loop.new_loop_api.stockcontrols.entity.ControlType;
import com.loop.new_loop_api.stockcontrols.entity.StockControl;
import com.loop.new_loop_api.stockcontrols.entity.StockControlItem;
import com.loop.new_loop_api.stockcontrols.repository.StockControlRepository;
import com.loop.new_loop_api.support.PostgresIntegrationTest;
import feign.Request;
import feign.Response;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Two parallel retries of one failed coffee exit must reach Café once: Café has no idempotency (spec 012). */
class CafeConcurrentRetryTest extends PostgresIntegrationTest {

    @MockitoBean private CafeClient cafeClient;

    @Autowired private CafeIntegrationService       cafeIntegrationService;
    @Autowired private IntegrationLogRepository     integrationLogRepository;
    @Autowired private IntegrationAttemptRepository attemptRepository;
    @Autowired private StockControlRepository       stockControlRepository;
    @Autowired private BranchRepository             branchRepository;
    @Autowired private RouteRepository              routeRepository;
    @Autowired private ProductRepository            productRepository;

    /** A coffee exit that failed with a 500 ten minutes ago, so its retry is due. */
    private IntegrationLog failedExit() {
        var suffix = UUID.randomUUID().toString().substring(0, 8);
        var branch = branchRepository.save(
                Branch.builder().name("Branch " + suffix).code("B-" + suffix).active(true).build());
        var routeCode = String.valueOf(ThreadLocalRandom.current().nextInt(1_000_000, 2_000_000_000));
        var route = routeRepository.save(
                Route.builder().code(routeCode).branch(branch).business(Business.COFFEE).active(true).build());
        var product = productRepository.save(Product.builder().code("P-" + suffix).name("Product " + suffix)
                .displayOrder(1).type(ProductType.RETORNABLE).unit("u").business(Business.COFFEE).build());
        var control = StockControl.builder().type(ControlType.EXIT).branch(branch).route(route)
                .controlDate(LocalDate.now().plusDays(1)).status(ControlStatus.AGUAS_ERROR).build();
        control.getItems().add(StockControlItem.builder().stockControl(control).product(product)
                .totalQuantity(1).fullQuantity(0).exchangeQuantity(0).build());
        stockControlRepository.saveAndFlush(control);
        var log = integrationLogRepository.saveAndFlush(IntegrationLog.builder()
                .integrationName(IntegrationName.CAFE).operationType("OUT").entityName("StockControl")
                .entityId(control.getId()).status(IntegrationStatus.ERROR).build());
        attemptRepository.saveAndFlush(IntegrationAttempt.builder().integrationLogId(log.getId())
                .attemptedAt(LocalDateTime.now().minusMinutes(10)).httpStatus(500).build());
        return log;
    }

    /** Runs the second call while the first one is waiting for Café's answer, holding the lock. */
    private void retryInParallel(int status, String body, UUID logId, Consumer<UUID> second) throws Exception {
        var called = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        when(cafeClient.sendExit(any())).thenAnswer(invocation -> {
            called.countDown();
            release.await(30, TimeUnit.SECONDS);
            return Response.builder()
                    .status(status)
                    .request(Request.create(Request.HttpMethod.POST, "/api/cafe/products/out",
                            Map.of(), null, StandardCharsets.UTF_8, null))
                    .body(body, StandardCharsets.UTF_8)
                    .build();
        });

        var firstCall = CompletableFuture.runAsync(() -> cafeIntegrationService.retryIfDue(logId));
        assertThat(called.await(30, TimeUnit.SECONDS)).isTrue();
        var secondCall = CompletableFuture.runAsync(() -> second.accept(logId));
        Thread.sleep(500);
        release.countDown();
        CompletableFuture.allOf(firstCall, secondCall).get(30, TimeUnit.SECONDS);
    }

    private void assertSingleSend(IntegrationLog log, ControlStatus expected) {
        verify(cafeClient, times(1)).sendExit(any());
        assertThat(attemptRepository.findByIntegrationLogIdInOrderByAttemptedAtAsc(List.of(log.getId()))).hasSize(2);
        assertThat(stockControlRepository.findById(log.getEntityId()).orElseThrow().getStatus()).isEqualTo(expected);
    }

    @Test
    void shouldSendOnceWhenTheSchedulerAndAManualRetryRunTogether() throws Exception {
        var log = failedExit();

        retryInParallel(200, "{\"success\":true}", log.getId(), cafeIntegrationService::retry);

        assertSingleSend(log, ControlStatus.SENT_TO_AGUAS);
    }

    @Test
    void shouldNotCallAgainWhenTheFirstRetryLeftTheNextOneNotDue() throws Exception {
        var log = failedExit();

        retryInParallel(409, "{\"success\":false,\"message\":\"x\"}", log.getId(),
                cafeIntegrationService::retryIfDue);

        assertSingleSend(log, ControlStatus.AGUAS_ERROR);
    }
}
