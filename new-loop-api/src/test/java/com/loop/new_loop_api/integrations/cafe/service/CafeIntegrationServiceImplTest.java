package com.loop.new_loop_api.integrations.cafe.service;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.loop.new_loop_api.audit.service.iService.AuditService;
import com.loop.new_loop_api.common.entity.Business;
import com.loop.new_loop_api.integrations.cafe.client.CafeClient;
import com.loop.new_loop_api.integrations.cafe.domain.CafeEnvironment;
import com.loop.new_loop_api.integrations.cafe.domain.CafeRetryPolicy;
import com.loop.new_loop_api.integrations.cafe.dto.CafeEntryRequest;
import com.loop.new_loop_api.integrations.cafe.dto.CafeExitRequest;
import com.loop.new_loop_api.integrations.cafe.mapper.CafeRequestMapper;
import com.loop.new_loop_api.integrations.common.entity.IntegrationAttempt;
import com.loop.new_loop_api.integrations.common.entity.IntegrationLog;
import com.loop.new_loop_api.integrations.common.entity.IntegrationName;
import com.loop.new_loop_api.integrations.common.entity.IntegrationStatus;
import com.loop.new_loop_api.integrations.common.metrics.IntegrationCallMetrics;
import com.loop.new_loop_api.integrations.common.repository.IntegrationAttemptRepository;
import com.loop.new_loop_api.integrations.common.repository.IntegrationLogRepository;
import com.loop.new_loop_api.performance.service.OperationEventRecorder;
import com.loop.new_loop_api.products.entity.Product;
import com.loop.new_loop_api.routes.entity.Route;
import com.loop.new_loop_api.stockcontrols.entity.ControlStatus;
import com.loop.new_loop_api.stockcontrols.entity.ControlType;
import com.loop.new_loop_api.stockcontrols.entity.StockControl;
import com.loop.new_loop_api.stockcontrols.entity.StockControlItem;
import com.loop.new_loop_api.stockcontrols.repository.StockControlRepository;
import com.loop.new_loop_api.users.entity.User;
import com.loop.new_loop_api.users.repository.UserRepository;
import feign.Request;
import feign.Response;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CafeIntegrationServiceImplTest {

    private static final ZoneId ZONE = ZoneId.of("America/Argentina/Buenos_Aires");
    private static final LocalDate DAY = LocalDate.of(2026, 3, 10);
    private static final String REMITO_BODY =
            "{\"success\":true,\"data\":{\"formulario\":\"R060\",\"nroremito\":45744}}";
    private static final String NO_MORE_RETRIES = "no more automatic retries scheduled";

    @Mock private StockControlRepository       stockControlRepository;
    @Mock private UserRepository               userRepository;
    @Mock private IntegrationLogRepository     integrationLogRepository;
    @Mock private IntegrationAttemptRepository attemptRepository;
    @Mock private CafeClient                   cafeClient;
    @Mock private AuditService                 auditService;
    @Mock private IntegrationCallMetrics       integrationCallMetrics;
    @Mock private OperationEventRecorder       operationEventRecorder;

    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
    private final UUID controlId = UUID.randomUUID();
    private final UUID logId     = UUID.randomUUID();

    @BeforeEach
    void captureLogs() {
        logs.start();
        serviceLogger().addAppender(logs);
    }

    @AfterEach
    void releaseLogs() {
        serviceLogger().detachAppender(logs);
    }

    private static Logger serviceLogger() {
        return (Logger) LoggerFactory.getLogger(CafeIntegrationServiceImpl.class);
    }

    private CafeIntegrationServiceImpl service(LocalDateTime now) {
        var clock = Clock.fixed(now.atZone(ZONE).toInstant(), ZONE);
        var policy = new CafeRetryPolicy(5, Duration.ofMinutes(5), Duration.ofMinutes(15));
        return new CafeIntegrationServiceImpl(stockControlRepository, userRepository, integrationLogRepository,
                attemptRepository, cafeClient, new CafeRequestMapper(), policy, CafeEnvironment.PRUEBA,
                new ObjectMapper(), auditService, integrationCallMetrics, operationEventRecorder, clock);
    }

    private CafeIntegrationServiceImpl service() {
        return service(DAY.atTime(10, 0));
    }

    private StockControl control(ControlType type, ControlStatus status, String routeCode) {
        var item = StockControlItem.builder().product(Product.builder().code("K").build())
                .totalQuantity(2).fullQuantity(1).exchangeQuantity(0).build();
        return StockControl.builder()
                .id(controlId)
                .type(type)
                .status(status)
                .route(Route.builder().code(routeCode).business(Business.COFFEE).build())
                .controlDate(DAY)
                .items(new ArrayList<>(List.of(item)))
                .build();
    }

    private StockControl stubControl(ControlType type, ControlStatus status) {
        var control = control(type, status, "500");
        when(stockControlRepository.findByIdForUpdate(controlId)).thenReturn(Optional.of(control));
        return control;
    }

    private void stubNewLog() {
        when(integrationLogRepository.saveAndFlush(any())).thenAnswer(invocation -> {
            IntegrationLog saved = invocation.getArgument(0);
            saved.setId(logId);
            return saved;
        });
    }

    private IntegrationLog stubExistingLog(IntegrationStatus status) {
        var log = IntegrationLog.builder().id(logId).integrationName(IntegrationName.CAFE).operationType("OUT")
                .entityName("StockControl").entityId(controlId).status(status).retryCount(0).build();
        lenient().when(integrationLogRepository.findEntityIdById(logId)).thenReturn(Optional.of(controlId));
        lenient().when(integrationLogRepository.findById(logId)).thenReturn(Optional.of(log));
        stubNewestLog(log);
        return log;
    }

    private void stubNewestLog(IntegrationLog log) {
        lenient().when(integrationLogRepository.findFirstByIntegrationNameAndEntityIdOrderByCreatedAtDesc(
                IntegrationName.CAFE, controlId)).thenReturn(Optional.of(log));
    }

    private void stubAttempts(IntegrationAttempt... attempts) {
        when(attemptRepository.findByIntegrationLogIdInOrderByAttemptedAtAsc(List.of(logId)))
                .thenReturn(List.of(attempts));
    }

    private IntegrationAttempt attemptAt(LocalDateTime time, Integer status) {
        return IntegrationAttempt.builder().integrationLogId(logId).attemptedAt(time).httpStatus(status).build();
    }

    private static Response response(int status, String body) {
        return Response.builder()
                .status(status)
                .request(Request.create(Request.HttpMethod.POST, "/api/cafe/products/out",
                        Map.of(), null, StandardCharsets.UTF_8, null))
                .body(body, StandardCharsets.UTF_8)
                .build();
    }

    private IntegrationLog savedLog() {
        var captor = ArgumentCaptor.forClass(IntegrationLog.class);
        verify(integrationLogRepository).save(captor.capture());
        return captor.getValue();
    }

    private IntegrationAttempt savedAttempt() {
        var captor = ArgumentCaptor.forClass(IntegrationAttempt.class);
        verify(attemptRepository).save(captor.capture());
        return captor.getValue();
    }

    private long noMoreRetriesLines() {
        return logs.list.stream().filter(e -> e.getFormattedMessage().contains(NO_MORE_RETRIES)).count();
    }

    @Test
    void shouldDeliverCoffee() {
        assertThat(service().business()).isEqualTo(Business.COFFEE);
    }

    @Test
    void shouldStoreStatusAndRemitoNumbersOfASentExit() {
        var control = stubControl(ControlType.EXIT, ControlStatus.CONTROLLED);
        stubNewLog();
        when(cafeClient.sendExit(any())).thenReturn(response(200, REMITO_BODY));

        service().send(controlId);

        assertThat(control.getStatus()).isEqualTo(ControlStatus.SENT_TO_AGUAS);
        assertThat(control.getAguasFormulario()).isEqualTo("R060");
        assertThat(control.getAguasNroRemito()).isEqualTo(45744L);
        var log = savedLog();
        assertThat(log.getIntegrationName()).isEqualTo(IntegrationName.CAFE);
        assertThat(log.getOperationType()).isEqualTo("OUT");
        assertThat(log.getStatus()).isEqualTo(IntegrationStatus.SENT);
        assertThat(log.getResponsePayload()).isEqualTo(REMITO_BODY);
        assertThat(log.getSentAt()).isEqualTo(DAY.atTime(10, 0));
        assertThat(log.getRequestPayload()).contains("\"idReparto\":500", "\"ambiente\":\"PRUEBA\"");
        var attempt = savedAttempt();
        assertThat(attempt.getIntegrationLogId()).isEqualTo(logId);
        assertThat(attempt.getAttemptedAt()).isEqualTo(DAY.atTime(10, 0));
        assertThat(attempt.getHttpStatus()).isEqualTo(200);
        verify(integrationCallMetrics).recordSuccess(IntegrationName.CAFE);
        verify(auditService).register(org.mockito.ArgumentMatchers.eq("SEND_TO_CAFE"), any(), any(), any(), any());
    }

    @Test
    void shouldMarkASentEntryWithTheControllerAsSupervisor() {
        var control = stubControl(ControlType.ENTRY, ControlStatus.ACCEPTED_BY_DRIVER);
        var controllerId = UUID.randomUUID();
        control.setControllerId(controllerId);
        var controller = new User();
        controller.setUsername("jperez");
        when(userRepository.findById(controllerId)).thenReturn(Optional.of(controller));
        stubNewLog();
        when(cafeClient.sendEntry(any())).thenReturn(response(200, "{\"success\":true,\"data\":{}}"));

        service().send(controlId);

        var request = ArgumentCaptor.forClass(CafeEntryRequest.class);
        verify(cafeClient).sendEntry(request.capture());
        assertThat(request.getValue().supervisor()).isEqualTo("jperez");
        assertThat(control.getStatus()).isEqualTo(ControlStatus.SENT_TO_AGUAS);
        assertThat(control.getAguasNroRemito()).isNull();
        assertThat(savedLog().getOperationType()).isEqualTo("IN");
    }

    @Test
    void shouldSaveTheLogBeforeTheAttemptThatReferencesIt() {
        stubControl(ControlType.EXIT, ControlStatus.CONTROLLED);
        stubNewLog();
        when(cafeClient.sendExit(any())).thenReturn(response(200, REMITO_BODY));

        service().send(controlId);

        InOrder order = inOrder(integrationLogRepository, cafeClient, attemptRepository);
        order.verify(integrationLogRepository).saveAndFlush(any());
        order.verify(cafeClient).sendExit(any(CafeExitRequest.class));
        order.verify(attemptRepository).save(any());
    }

    @Test
    void shouldRecordCafesMessageAndStatusOfAFailedSend() {
        var control = stubControl(ControlType.EXIT, ControlStatus.CONTROLLED);
        stubNewLog();
        when(cafeClient.sendExit(any()))
                .thenReturn(response(422, "{\"success\":false,\"message\":\"Datos inválidos.\"}"));

        service().send(controlId);

        assertThat(control.getStatus()).isEqualTo(ControlStatus.AGUAS_ERROR);
        assertThat(savedLog().getErrorMessage()).isEqualTo("HTTP 422 - Datos inválidos.");
        var attempt = savedAttempt();
        assertThat(attempt.getHttpStatus()).isEqualTo(422);
        assertThat(attempt.getMessage()).isEqualTo("Datos inválidos.");
        verify(operationEventRecorder).integrationError(IntegrationName.CAFE, control);
        verify(integrationCallMetrics).recordError(IntegrationName.CAFE);
        assertThat(noMoreRetriesLines()).isZero();
    }

    @Test
    void shouldRecordASendWithNoAnswer() {
        var control = stubControl(ControlType.EXIT, ControlStatus.CONTROLLED);
        stubNewLog();
        when(cafeClient.sendExit(any())).thenThrow(new IllegalStateException("Connection refused"));

        service().send(controlId);

        assertThat(control.getStatus()).isEqualTo(ControlStatus.AGUAS_ERROR);
        assertThat(savedLog().getErrorMessage()).isEqualTo("IllegalStateException: Connection refused");
        assertThat(savedAttempt().getHttpStatus()).isNull();
    }

    @Test
    void shouldNotCallCafeWhenTheRouteHasNoNumber() {
        var control = control(ControlType.EXIT, ControlStatus.CONTROLLED, "Rto 500");
        when(stockControlRepository.findByIdForUpdate(controlId)).thenReturn(Optional.of(control));
        stubNewLog();

        service().send(controlId);

        verifyNoInteractions(cafeClient);
        assertThat(control.getStatus()).isEqualTo(ControlStatus.AGUAS_ERROR);
        assertThat(savedLog().getErrorMessage()).isEqualTo("El reparto Rto 500 no tiene número");
        assertThat(savedAttempt().getHttpStatus()).isNull();
    }

    @Test
    void shouldSendACorrectedControlAgainEvenIfItWasSent() {
        stubControl(ControlType.ENTRY, ControlStatus.SENT_TO_AGUAS);
        stubNewLog();
        when(cafeClient.sendEntry(any())).thenReturn(response(200, "{\"success\":true}"));

        service().resend(controlId);

        verify(cafeClient).sendEntry(any());
    }

    @Test
    void shouldNotSendAControlThatWasAlreadySent() {
        stubControl(ControlType.EXIT, ControlStatus.SENT_TO_AGUAS);

        service().send(controlId);

        verifyNoInteractions(cafeClient, attemptRepository);
        verify(integrationLogRepository, never()).saveAndFlush(any());
    }

    @ParameterizedTest
    @EnumSource(value = IntegrationStatus.class, names = {"SENT", "ERROR"})
    void shouldNotRetryWhatWasAlreadySent(IntegrationStatus logStatus) {
        stubExistingLog(logStatus);
        stubControl(ControlType.EXIT, ControlStatus.SENT_TO_AGUAS);

        service().retry(logId);
        service().retryIfDue(logId);

        verifyNoInteractions(cafeClient);
    }

    @Test
    void shouldRetryByHandWithoutAskingThePolicyAndCountTheRetry() {
        var control = stubControl(ControlType.EXIT, ControlStatus.AGUAS_ERROR);
        var log = stubExistingLog(IntegrationStatus.ERROR);
        stubAttempts(attemptAt(DAY.atTime(9, 59), 500));
        when(cafeClient.sendExit(any())).thenReturn(response(200, REMITO_BODY));

        service().retry(logId);

        assertThat(log.getRetryCount()).isEqualTo(1);
        assertThat(log.getStatus()).isEqualTo(IntegrationStatus.SENT);
        assertThat(control.getStatus()).isEqualTo(ControlStatus.SENT_TO_AGUAS);
    }

    @ParameterizedTest
    @EnumSource(value = ControlStatus.class, mode = EnumSource.Mode.EXCLUDE, names = "AGUAS_ERROR")
    void shouldOnlyRetryByHandAControlInSendError(ControlStatus status) {
        var log = stubExistingLog(IntegrationStatus.ERROR);
        stubControl(ControlType.EXIT, status);

        service().retry(logId);

        verifyNoInteractions(cafeClient);
        assertThat(log.getRetryCount()).isZero();
    }

    @Test
    void shouldNotRetryALogThatANewerOneReplaced() {
        var log = stubExistingLog(IntegrationStatus.ERROR);
        stubControl(ControlType.EXIT, ControlStatus.AGUAS_ERROR);
        stubNewestLog(IntegrationLog.builder().id(UUID.randomUUID()).build());

        service().retry(logId);
        service().retryIfDue(logId);

        verifyNoInteractions(cafeClient);
        assertThat(log.getRetryCount()).isZero();
    }

    @Test
    void shouldReadTheLogOnlyOnceTheControlIsLocked() {
        stubExistingLog(IntegrationStatus.ERROR);
        stubControl(ControlType.EXIT, ControlStatus.AGUAS_ERROR);
        when(cafeClient.sendExit(any())).thenReturn(response(200, REMITO_BODY));

        service().retry(logId);

        InOrder order = inOrder(stockControlRepository, integrationLogRepository);
        order.verify(stockControlRepository).findByIdForUpdate(controlId);
        order.verify(integrationLogRepository).findById(logId);
    }

    @Test
    void shouldAnnounceThatAnExitWindowClosedWithoutMoreRetries() {
        var control = control(ControlType.EXIT, ControlStatus.AGUAS_ERROR, "500");
        when(stockControlRepository.findById(controlId)).thenReturn(Optional.of(control));
        stubExistingLog(IntegrationStatus.ERROR);
        stubAttempts(IntegrationAttempt.builder().integrationLogId(logId).attemptedAt(DAY.atTime(23, 44))
                .httpStatus(409).message("No se encontraron repartos").build());

        service(DAY.plusDays(1).atTime(0, 0)).announceWindowEnd(logId);

        assertThat(noMoreRetriesLines()).isEqualTo(1);
    }

    @Test
    void shouldRetryOnScheduleWhenTheAttemptIsDue() {
        stubControl(ControlType.EXIT, ControlStatus.AGUAS_ERROR);
        var log = stubExistingLog(IntegrationStatus.ERROR);
        stubAttempts(attemptAt(DAY.atTime(9, 55), 500));
        when(cafeClient.sendExit(any())).thenReturn(response(200, REMITO_BODY));

        service().retryIfDue(logId);

        verify(cafeClient).sendExit(any());
        assertThat(log.getRetryCount()).isEqualTo(1);
    }

    @Test
    void shouldNotRetryOnScheduleWhenThePolicyIsNoLongerDue() {
        stubControl(ControlType.EXIT, ControlStatus.AGUAS_ERROR);
        var log = stubExistingLog(IntegrationStatus.ERROR);
        stubAttempts(attemptAt(DAY.atTime(9, 58), 500));

        service().retryIfDue(logId);

        verifyNoInteractions(cafeClient);
        assertThat(log.getRetryCount()).isZero();
    }

    @Test
    void shouldAnnounceTheEndOfRetriesAfterTheLastConflictOfTheWindow() {
        stubControl(ControlType.EXIT, ControlStatus.AGUAS_ERROR);
        stubExistingLog(IntegrationStatus.ERROR);
        stubAttempts(attemptAt(DAY.atTime(23, 35), 409));
        when(cafeClient.sendExit(any()))
                .thenReturn(response(409, "{\"success\":false,\"message\":\"No se encontraron repartos\"}"));

        service(DAY.atTime(23, 50)).retryIfDue(logId);

        assertThat(noMoreRetriesLines()).isEqualTo(1);
    }

    @Test
    void shouldNotAnnounceTheEndOfRetriesWhileAnotherConflictRetryFits() {
        stubControl(ControlType.EXIT, ControlStatus.CONTROLLED);
        stubNewLog();
        when(cafeClient.sendExit(any())).thenReturn(response(409, "{\"success\":false,\"message\":\"x\"}"));

        service(DAY.atTime(23, 40)).send(controlId);

        assertThat(noMoreRetriesLines()).isZero();
    }
}
