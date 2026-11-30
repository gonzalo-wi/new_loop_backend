package com.loop.new_loop_api.integrations.odoo.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.loop.new_loop_api.audit.service.iService.AuditService;
import com.loop.new_loop_api.dispensers.entity.DispenserMovement;
import com.loop.new_loop_api.dispensers.entity.DispenserMovementStatus;
import com.loop.new_loop_api.dispensers.entity.DispenserMovementType;
import com.loop.new_loop_api.dispensers.repository.DispenserMovementRepository;
import com.loop.new_loop_api.integrations.common.entity.IntegrationLog;
import com.loop.new_loop_api.integrations.common.entity.IntegrationName;
import com.loop.new_loop_api.integrations.common.entity.IntegrationStatus;
import com.loop.new_loop_api.integrations.common.metrics.IntegrationCallMetrics;
import com.loop.new_loop_api.integrations.common.repository.IntegrationLogRepository;
import com.loop.new_loop_api.integrations.odoo.mapper.OdooDispatchMapper;
import com.loop.new_loop_api.performance.service.OperationEventRecorder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.web.client.RestClient;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.http.HttpMethod.POST;

/**
 * Unit tests for OdooDispatchServiceImpl. A {@link MockRestServiceServer} is bound to a builder and the
 * resulting client is passed to the service's constructor. This lets us exercise the real
 * {@code .exchange(...)} fluent chain and JSON parsing without a running Odoo.
 */
@ExtendWith(MockitoExtension.class)
class OdooDispatchServiceImplTest {

    private static final String BASE_URL = "https://odoo.test";
    private static final String API_KEY  = "secret-key";
    private static final String CREATE_URL    = BASE_URL + "/api/v1/salida/create";
    private static final String AVAILABLE_URL  = BASE_URL + "/api/v1/salida/disponibles";
    private static final String VALIDATE_URL   = BASE_URL + "/api/v1/salida/validar";
    private static final String CANCEL_URL     = BASE_URL + "/api/v1/salida/anular";

    @Mock private DispenserMovementRepository dispenserMovementRepository;
    @Mock private IntegrationLogRepository    integrationLogRepository;
    @Mock private AuditService                auditService;
    @Mock private IntegrationCallMetrics      integrationCallMetrics;
    @Mock private OperationEventRecorder      operationEventRecorder;
    @Mock private PlatformTransactionManager  transactionManager;

    private OdooDispatchServiceImpl service;
    private MockRestServiceServer   server;

    private UUID movementId;
    private DispenserMovement movement;

    @BeforeEach
    void setUp() {
        var builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        RestClient boundClient = builder.build();

        service = new OdooDispatchServiceImpl(
                dispenserMovementRepository, integrationLogRepository,
                new OdooDispatchMapper(), new ObjectMapper(), auditService, integrationCallMetrics, operationEventRecorder,
                boundClient, transactionManager);

        ReflectionTestUtils.setField(service, "baseUrl", BASE_URL);
        ReflectionTestUtils.setField(service, "apiKey", API_KEY);

        movementId = UUID.randomUUID();
        movement = DispenserMovement.builder()
                .id(movementId)
                .type(DispenserMovementType.LOAD)
                .status(DispenserMovementStatus.SENT_TO_AGUAS)
                .routeCode("R1")
                .technician("Tech 1")
                .movementDate(LocalDate.of(2026, 8, 20))
                .serials(List.of("SN-1", "SN-2"))
                .build();
    }

    // ---------- send() happy path ----------

    @Test
    void should_markSentAndRecordSuccess_when_odooReturnsSuccess() {
        when(dispenserMovementRepository.findById(movementId)).thenReturn(Optional.of(movement));
        when(integrationLogRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(dispenserMovementRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        server.expect(requestTo(CREATE_URL))
                .andExpect(method(POST))
                .andExpect(header("X-API-Key", API_KEY))
                .andRespond(withSuccess(
                        "{\"result\":{\"success\":true,\"picking_id\":42,\"picking_name\":\"WH/OUT/0001\"}}",
                        MediaType.APPLICATION_JSON));

        service.send(movementId);
        server.verify();

        assertThat(movement.getOdooStatus()).isEqualTo("SENT");
        assertThat(movement.getOdooPickingId()).isEqualTo(42);
        assertThat(movement.getOdooPickingName()).isEqualTo("WH/OUT/0001");
        assertThat(movement.getOdooReference()).isNotBlank();
        assertThat(movement.getOdooSkippedSerials()).isEmpty();

        var logCaptor = ArgumentCaptor.forClass(IntegrationLog.class);
        verify(integrationLogRepository).save(logCaptor.capture());
        assertThat(logCaptor.getValue().getStatus()).isEqualTo(IntegrationStatus.SENT);
        assertThat(logCaptor.getValue().getErrorMessage()).isNull();

        verify(integrationCallMetrics).recordSuccess(IntegrationName.ODOO);

        verify(operationEventRecorder, never()).integrationError(any(), any(DispenserMovement.class));
        verify(integrationCallMetrics, never()).recordError(any());
        verify(auditService).register(any(), any(), any(), any(), any());
    }

    @Test
    void should_persistDeterministicReference_when_send() {
        when(dispenserMovementRepository.findById(movementId)).thenReturn(Optional.of(movement));
        when(integrationLogRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(dispenserMovementRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        server.expect(requestTo(CREATE_URL))
                .andRespond(withSuccess("{\"result\":{\"success\":true}}", MediaType.APPLICATION_JSON));

        service.send(movementId);

        var expectedRef = new OdooDispatchMapper().buildExternalReference(movement);
        assertThat(movement.getOdooReference()).isEqualTo(expectedRef);
    }

    @Test
    void should_markSentWithoutError_when_odooReturnsAlreadyRegistered() {
        when(dispenserMovementRepository.findById(movementId)).thenReturn(Optional.of(movement));
        when(integrationLogRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(dispenserMovementRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        server.expect(requestTo(CREATE_URL))
                .andRespond(withSuccess(
                        "{\"result\":{\"success\":true,\"ya_registrado\":true,\"picking_id\":42,\"picking_name\":\"WH/OUT/0001\"}}",
                        MediaType.APPLICATION_JSON));

        service.send(movementId);
        server.verify();

        assertThat(movement.getOdooStatus()).isEqualTo("SENT");

        var logCaptor = ArgumentCaptor.forClass(IntegrationLog.class);
        verify(integrationLogRepository).save(logCaptor.capture());
        assertThat(logCaptor.getValue().getStatus()).isEqualTo(IntegrationStatus.SENT);
        assertThat(logCaptor.getValue().getErrorMessage()).isNull();
        verify(integrationCallMetrics).recordSuccess(IntegrationName.ODOO);
        verify(operationEventRecorder, never()).integrationError(any(), any(DispenserMovement.class));
        verify(integrationCallMetrics, never()).recordError(any());
    }

    // ---------- send() error paths ----------

    @Test
    void should_closeAsCancelledWithDetail_when_noneOfTheEquiposAreAvailable() {
        when(dispenserMovementRepository.findById(movementId)).thenReturn(Optional.of(movement));
        when(integrationLogRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(dispenserMovementRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        server.expect(requestTo(CREATE_URL))
                .andRespond(withSuccess(
                        "{\"result\":{\"success\":false,\"error\":\"Hay equipos no disponibles\","
                                + "\"detalle\":[{\"serie\":\"SN-1\",\"motivo\":\"no en expedicion\"},"
                                + "{\"serie\":\"SN-2\",\"motivo\":\"ya despachado\"}]}}",
                        MediaType.APPLICATION_JSON));

        service.send(movementId);
        server.verify();

        assertThat(movement.getOdooStatus()).isEqualTo("ERROR");

        var logCaptor = ArgumentCaptor.forClass(IntegrationLog.class);
        verify(integrationLogRepository).save(logCaptor.capture());
        var errorMessage = logCaptor.getValue().getErrorMessage();
        // Ningún equipo disponible: se cierra terminal (CANCELLED) para que el scheduler no reintente.
        assertThat(logCaptor.getValue().getStatus()).isEqualTo(IntegrationStatus.CANCELLED);
        assertThat(movement.getOdooSkippedSerials()).containsExactlyInAnyOrder("SN-1", "SN-2");
        assertThat(errorMessage)
                .contains("Hay equipos no disponibles")
                .contains("SN-1 (no en expedicion)")
                .contains("SN-2 (ya despachado)");

        verify(integrationCallMetrics).recordError(IntegrationName.ODOO);

        verify(operationEventRecorder).integrationError(eq(IntegrationName.ODOO), any(DispenserMovement.class));
        verify(integrationCallMetrics, never()).recordSuccess(any());
    }

    @Test
    void should_retryWithAvailableEquipos_when_odooRejectsOnlySome() {
        when(dispenserMovementRepository.findById(movementId)).thenReturn(Optional.of(movement));
        when(integrationLogRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(dispenserMovementRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        // Primera llamada: Odoo rechaza el lote porque SN-1 no está disponible.
        server.expect(requestTo(CREATE_URL))
                .andRespond(withSuccess(
                        "{\"result\":{\"success\":false,\"error\":\"Hay equipos no disponibles\","
                                + "\"detalle\":[{\"serie\":\"SN-1\",\"motivo\":\"no en expedicion\"}]}}",
                        MediaType.APPLICATION_JSON));
        // Segunda llamada: se reintenta solo con SN-2 y Odoo lo acepta.
        server.expect(requestTo(CREATE_URL))
                .andRespond(withSuccess(
                        "{\"result\":{\"success\":true,\"picking_id\":7,\"picking_name\":\"WH/OUT/0007\"}}",
                        MediaType.APPLICATION_JSON));

        service.send(movementId);
        server.verify();

        assertThat(movement.getOdooStatus()).isEqualTo("SENT");
        assertThat(movement.getOdooPickingId()).isEqualTo(7);
        // SN-1 se quedó afuera de Odoo aunque Aguas lo recibió: queda registrado para trazarlo.
        assertThat(movement.getOdooSkippedSerials()).containsExactly("SN-1");

        var logCaptor = ArgumentCaptor.forClass(IntegrationLog.class);
        verify(integrationLogRepository).save(logCaptor.capture());
        assertThat(logCaptor.getValue().getStatus()).isEqualTo(IntegrationStatus.SENT);
        // El request final guardado es el reintento: solo SN-2, sin SN-1.
        assertThat(logCaptor.getValue().getRequestPayload())
                .contains("SN-2")
                .doesNotContain("SN-1");

        verify(integrationCallMetrics).recordSuccess(IntegrationName.ODOO);

        verify(operationEventRecorder, never()).integrationError(any(), any(DispenserMovement.class));
        verify(integrationCallMetrics, never()).recordError(any());
    }

    @Test
    void should_sendUppercaseAndMatchDetalle_when_serialsWereScannedInLowercase() {
        movement.setSerials(List.of("sn-1", "sn-2"));
        when(dispenserMovementRepository.findById(movementId)).thenReturn(Optional.of(movement));
        when(integrationLogRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(dispenserMovementRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        server.expect(requestTo(CREATE_URL))
                .andExpect(jsonPath("$.params.equipos[0]").value("SN-1"))
                .andRespond(withSuccess(
                        "{\"result\":{\"success\":false,\"error\":\"Hay equipos no disponibles\","
                                + "\"detalle\":[{\"serie\":\"SN-1\",\"motivo\":\"no en expedicion\"}]}}",
                        MediaType.APPLICATION_JSON));
        server.expect(requestTo(CREATE_URL))
                .andExpect(jsonPath("$.params.equipos.length()").value(1))
                .andExpect(jsonPath("$.params.equipos[0]").value("SN-2"))
                .andRespond(withSuccess("{\"result\":{\"success\":true,\"picking_id\":8}}",
                        MediaType.APPLICATION_JSON));

        service.send(movementId);
        server.verify();

        assertThat(movement.getOdooStatus()).isEqualTo("SENT");
        assertThat(movement.getOdooSkippedSerials()).containsExactly("SN-1");
    }

    @Test
    void should_dropAnEarlierSkip_when_aLaterAttemptFails() {
        // A previous attempt found nothing available; the manual retry now fails for another reason.
        movement.getOdooSkippedSerials().addAll(List.of("SN-1", "SN-2"));
        when(dispenserMovementRepository.findById(movementId)).thenReturn(Optional.of(movement));
        when(integrationLogRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(dispenserMovementRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        server.expect(requestTo(CREATE_URL)).andRespond(withServerError());

        service.send(movementId);

        assertThat(movement.getOdooStatus()).isEqualTo("ERROR");
        assertThat(movement.getOdooSkippedSerials()).isEmpty();
    }

    // ---------- cancelDispatch() (/salida/anular) ----------

    private void markDispatched() {
        movement.setOdooStatus("SENT");
        movement.setOdooReference("LOOP-20260820-R1-ABCD1234");
    }

    private IntegrationLog savedLog() {
        var logCaptor = ArgumentCaptor.forClass(IntegrationLog.class);
        verify(integrationLogRepository).save(logCaptor.capture());
        return logCaptor.getValue();
    }

    @Test
    void should_returnCancelledAndLogSent_when_odooCancelsTheDispatch() {
        markDispatched();
        when(integrationLogRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        server.expect(requestTo(CANCEL_URL))
                .andExpect(method(POST))
                .andExpect(header("X-API-Key", API_KEY))
                .andExpect(jsonPath("$.jsonrpc").value("2.0"))
                .andExpect(jsonPath("$.method").value("call"))
                .andExpect(jsonPath("$.params.referencia_externa").value("LOOP-20260820-R1-ABCD1234"))
                // No second DB connection is taken while waiting on Odoo.
                .andExpect(request -> verifyNoInteractions(transactionManager))
                .andRespond(withSuccess(
                        "{\"jsonrpc\":\"2.0\",\"result\":{\"success\":true,\"ya_anulado\":false,\"picking_id\":1234,"
                                + "\"picking_name\":\"AC/INT/01500\",\"anulacion_picking_id\":1240,"
                                + "\"anulacion_picking_name\":\"AC/INT/01506\",\"seriales_anulados\":2,"
                                + "\"referencia_externa\":\"LOOP-20260820-R1-ABCD1234\"}}",
                        MediaType.APPLICATION_JSON));

        var outcome = service.cancelDispatch(movement);
        server.verify();

        assertThat(outcome.cancelled()).isTrue();
        assertThat(outcome.error()).isNull();
        var log = savedLog();
        assertThat(log.getIntegrationName()).isEqualTo(IntegrationName.ODOO);
        assertThat(log.getOperationType()).isEqualTo("DISPATCH_CANCEL");
        assertThat(log.getEntityName()).isEqualTo("DispenserMovement");
        assertThat(log.getEntityId()).isEqualTo(movementId);
        assertThat(log.getStatus()).isEqualTo(IntegrationStatus.SENT);
        assertThat(log.getRequestPayload()).contains("LOOP-20260820-R1-ABCD1234");
        assertThat(log.getResponsePayload()).contains("AC/INT/01506");
        assertThat(log.getErrorMessage()).isNull();
        assertThat(log.getSentAt()).isNotNull();
        verify(integrationCallMetrics).recordSuccess(IntegrationName.ODOO);
        verify(integrationCallMetrics, never()).recordError(any());
        // The movement itself is the caller's to save: the Odoo status keeps saying the dispatch existed.
        verify(dispenserMovementRepository, never()).save(any());
        verify(transactionManager).getTransaction(argThat(definition ->
                definition.getPropagationBehavior() == TransactionDefinition.PROPAGATION_REQUIRES_NEW));
    }

    @Test
    void should_returnCancelled_when_odooSaysItWasAlreadyCancelled() {
        markDispatched();
        when(integrationLogRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        server.expect(requestTo(CANCEL_URL))
                .andRespond(withSuccess(
                        "{\"result\":{\"success\":true,\"ya_anulado\":true,\"picking_name\":\"AC/INT/01500\"}}",
                        MediaType.APPLICATION_JSON));

        var outcome = service.cancelDispatch(movement);
        server.verify();

        assertThat(outcome.cancelled()).isTrue();
        assertThat(savedLog().getStatus()).isEqualTo(IntegrationStatus.SENT);
        verify(integrationCallMetrics).recordSuccess(IntegrationName.ODOO);
    }

    @Test
    void should_returnOdooErrorWithDetailAndLogIt_when_odooRejectsTheCancel() {
        markDispatched();
        when(integrationLogRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        server.expect(requestTo(CANCEL_URL))
                .andRespond(withSuccess(
                        "{\"result\":{\"success\":false,\"error\":\"No se puede anular la carga\","
                                + "\"detalle\":[{\"serie\":\"TP.P2739\",\"motivo\":\"La serie ya no está en el reparto\"},"
                                + "{\"serie\":\"TP.P2740\",\"motivo\":\"Serie desconocida\"}]}}",
                        MediaType.APPLICATION_JSON));

        var outcome = service.cancelDispatch(movement);
        server.verify();

        assertThat(outcome.cancelled()).isFalse();
        assertThat(outcome.error()).isEqualTo("Odoo no permitió anular la carga: TP.P2739 (La serie ya no está "
                + "en el reparto), TP.P2740 (Serie desconocida). No se canceló nada.");
        var log = savedLog();
        assertThat(log.getStatus()).isEqualTo(IntegrationStatus.ERROR);
        assertThat(log.getOperationType()).isEqualTo("DISPATCH_CANCEL");
        assertThat(log.getErrorMessage()).contains("No se puede anular la carga").contains("TP.P2739");
        assertThat(log.getResponsePayload()).contains("TP.P2739");
        verify(integrationCallMetrics).recordError(IntegrationName.ODOO);
        verify(operationEventRecorder).integrationError(IntegrationName.ODOO, movement);
        verify(dispenserMovementRepository, never()).save(any());
        // Committed on its own, so the failed attempt's log survives the caller's rollback.
        verify(transactionManager).getTransaction(argThat(definition ->
                definition.getPropagationBehavior() == TransactionDefinition.PROPAGATION_REQUIRES_NEW));
        verify(transactionManager).commit(any());
    }

    @Test
    void should_returnOdooErrorText_when_odooRejectsWithoutDetail() {
        markDispatched();
        when(integrationLogRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        server.expect(requestTo(CANCEL_URL))
                .andRespond(withSuccess(
                        "{\"result\":{\"success\":false,\"error\":\"Referencia externa desconocida\"}}",
                        MediaType.APPLICATION_JSON));

        var outcome = service.cancelDispatch(movement);
        server.verify();

        assertThat(outcome.cancelled()).isFalse();
        assertThat(outcome.error())
                .isEqualTo("Odoo no permitió anular la carga: Referencia externa desconocida. No se canceló nada.");
    }

    @Test
    void should_returnOdooMessage_when_odooRejectsWithOnlyAMessageKey() {
        markDispatched();
        when(integrationLogRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        server.expect(requestTo(CANCEL_URL))
                .andRespond(withSuccess(
                        "{\"result\":{\"success\":false,\"mensaje\":\"El picking ya fue validado\"}}",
                        MediaType.APPLICATION_JSON));

        var outcome = service.cancelDispatch(movement);
        server.verify();

        assertThat(outcome.error())
                .isEqualTo("Odoo no permitió anular la carga: El picking ya fue validado. No se canceló nada.");
    }

    @Test
    void should_returnHttpStatus_when_odooAnswersWithAServerError() {
        markDispatched();
        when(integrationLogRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        server.expect(requestTo(CANCEL_URL)).andRespond(withServerError());

        var outcome = service.cancelDispatch(movement);
        server.verify();

        assertThat(outcome.cancelled()).isFalse();
        assertThat(outcome.error())
                .isEqualTo("Odoo respondió con un error (HTTP 500). No se canceló nada; intentá de nuevo.");
        var log = savedLog();
        assertThat(log.getStatus()).isEqualTo(IntegrationStatus.ERROR);
        assertThat(log.getErrorMessage()).startsWith("HTTP 500");
        verify(integrationCallMetrics).recordError(IntegrationName.ODOO);
    }

    @Test
    void should_returnOdooDidNotRespond_when_theCallThrows() {
        markDispatched();
        when(integrationLogRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        server.expect(requestTo(CANCEL_URL)).andRespond(request -> {
            throw new java.net.http.HttpTimeoutException("request timed out");
        });

        var outcome = service.cancelDispatch(movement);
        server.verify();

        assertThat(outcome.cancelled()).isFalse();
        assertThat(outcome.error()).isEqualTo("Odoo no respondió. No se canceló nada; intentá de nuevo en unos minutos.");
        var log = savedLog();
        assertThat(log.getStatus()).isEqualTo(IntegrationStatus.ERROR);
        assertThat(log.getErrorMessage()).contains("request timed out");
    }

    @Test
    void should_returnCancelledWithoutCallingOdoo_when_theMovementWasNeverDispatched() {
        movement.setOdooStatus("ERROR");
        movement.setOdooReference("LOOP-20260820-R1-ABCD1234");

        var outcome = service.cancelDispatch(movement);

        assertThat(outcome.cancelled()).isTrue();
        server.verify(); // no request expected
        verifyNoInteractions(integrationLogRepository, integrationCallMetrics, auditService, transactionManager);
    }

    // ---------- retryCancel() / retry() of a DISPATCH_CANCEL log ----------

    private IntegrationLog failedCancelLog() {
        return IntegrationLog.builder()
                .id(UUID.randomUUID())
                .integrationName(IntegrationName.ODOO)
                .operationType("DISPATCH_CANCEL")
                .entityName("DispenserMovement")
                .entityId(movementId)
                .status(IntegrationStatus.ERROR)
                .errorMessage("HTTP 200 - No se puede anular la carga")
                .retryCount(0)
                .build();
    }

    @Test
    void should_closeTheLogWithoutCallingOdoo_when_retryingAFailedCancel() {
        // The cancel was blocked, so nothing waits to be undone in Odoo: the user cancels again if needed.
        var failed = failedCancelLog();
        when(integrationLogRepository.findById(failed.getId())).thenReturn(Optional.of(failed));
        when(integrationLogRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.retryCancel(failed.getId());

        server.verify(); // no request expected
        assertThat(failed.getStatus()).isEqualTo(IntegrationStatus.CANCELLED);
        assertThat(failed.getRetryCount()).isZero();
        assertThat(failed.getErrorMessage())
                .startsWith("HTTP 200 - No se puede anular la carga")
                .contains("Not retried");
        verifyNoInteractions(dispenserMovementRepository);
    }

    @Test
    void should_neverRedispatch_when_theGenericRetryGetsACancelLog() {
        var failed = failedCancelLog();
        when(integrationLogRepository.findById(failed.getId())).thenReturn(Optional.of(failed));
        when(integrationLogRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.retry(failed.getId());

        server.verify(); // no /salida/create expected
        assertThat(failed.getStatus()).isEqualTo(IntegrationStatus.CANCELLED);
        verifyNoInteractions(dispenserMovementRepository);
    }

    @Test
    void should_doNothing_when_retryingACancelThatWasAlreadySent() {
        var sent = failedCancelLog();
        sent.setStatus(IntegrationStatus.SENT);
        when(integrationLogRepository.findById(sent.getId())).thenReturn(Optional.of(sent));

        service.retryCancel(sent.getId());

        server.verify();
        verify(integrationLogRepository, never()).save(any());
        assertThat(sent.getStatus()).isEqualTo(IntegrationStatus.SENT);
    }

    // ---------- retry() of a DISPATCH_CREATE log ----------

    private IntegrationLog failedCreateLog() {
        return IntegrationLog.builder()
                .id(UUID.randomUUID())
                .integrationName(IntegrationName.ODOO)
                .operationType("DISPATCH_CREATE")
                .entityName("DispenserMovement")
                .entityId(movementId)
                .status(IntegrationStatus.ERROR)
                .errorMessage("HTTP 500 - ")
                .retryCount(1)
                .build();
    }

    @Test
    void should_closeTheLogWithoutCallingOdoo_when_retryingTheDispatchOfACancelledMovement() {
        // Its anular was skipped (never in Odoo): dispatching it now would leave an orphan picking.
        movement.setStatus(DispenserMovementStatus.CANCELLED);
        movement.setOdooStatus("ERROR");
        var failed = failedCreateLog();
        when(integrationLogRepository.findById(failed.getId())).thenReturn(Optional.of(failed));
        when(dispenserMovementRepository.findById(movementId)).thenReturn(Optional.of(movement));
        when(integrationLogRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.retry(failed.getId());

        server.verify(); // no /salida/create expected
        assertThat(failed.getStatus()).isEqualTo(IntegrationStatus.CANCELLED);
        assertThat(failed.getRetryCount()).isEqualTo(1);
        assertThat(failed.getErrorMessage()).startsWith("HTTP 500").contains("Not retried");
        assertThat(movement.getOdooStatus()).isEqualTo("ERROR");
        verify(dispenserMovementRepository, never()).save(any());
    }

    @Test
    void should_resendTheDispatch_when_retryingAnActiveMovement() {
        movement.setOdooStatus("ERROR");
        var failed = failedCreateLog();
        when(integrationLogRepository.findById(failed.getId())).thenReturn(Optional.of(failed));
        when(dispenserMovementRepository.findById(movementId)).thenReturn(Optional.of(movement));
        when(integrationLogRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(dispenserMovementRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        server.expect(requestTo(CREATE_URL))
                .andRespond(withSuccess("{\"result\":{\"success\":true}}", MediaType.APPLICATION_JSON));

        service.retry(failed.getId());
        server.verify();

        assertThat(failed.getStatus()).isEqualTo(IntegrationStatus.SENT);
        assertThat(failed.getRetryCount()).isEqualTo(2);
        assertThat(movement.getOdooStatus()).isEqualTo("SENT");
    }

    @Test
    void should_markError_when_odooReturnsHttp500() {
        when(dispenserMovementRepository.findById(movementId)).thenReturn(Optional.of(movement));
        when(integrationLogRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(dispenserMovementRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        server.expect(requestTo(CREATE_URL)).andRespond(withServerError());

        service.send(movementId);
        server.verify();

        assertThat(movement.getOdooStatus()).isEqualTo("ERROR");
        verify(integrationCallMetrics).recordError(IntegrationName.ODOO);
        verify(operationEventRecorder).integrationError(eq(IntegrationName.ODOO), any(DispenserMovement.class));
    }

    // ---------- send() guards ----------

    @Test
    void should_doNothing_when_movementDoesNotExist() {
        when(dispenserMovementRepository.findById(movementId)).thenReturn(Optional.empty());

        service.send(movementId);

        verifyNoInteractions(integrationCallMetrics);
        verify(integrationLogRepository, never()).save(any());
        verify(dispenserMovementRepository, never()).save(any());
    }

    @Test
    void should_skip_when_movementTypeIsUnload() {
        movement.setType(DispenserMovementType.UNLOAD);
        when(dispenserMovementRepository.findById(movementId)).thenReturn(Optional.of(movement));

        service.send(movementId);

        verifyNoInteractions(integrationCallMetrics);
        verify(integrationLogRepository, never()).save(any());
        verify(dispenserMovementRepository, never()).save(any());
        assertThat(movement.getOdooStatus()).isNull();
    }

    @Test
    void should_skip_when_movementNotYetSentToAguas() {
        movement.setStatus(DispenserMovementStatus.REGISTERED);
        when(dispenserMovementRepository.findById(movementId)).thenReturn(Optional.of(movement));

        service.send(movementId);

        verifyNoInteractions(integrationCallMetrics);
        verify(integrationLogRepository, never()).save(any());
        assertThat(movement.getOdooStatus()).isNull();
    }

    @Test
    void should_skip_when_movementAlreadySentToOdoo() {
        movement.setOdooStatus("SENT");
        when(dispenserMovementRepository.findById(movementId)).thenReturn(Optional.of(movement));

        service.send(movementId);

        verifyNoInteractions(integrationCallMetrics);
        verify(integrationLogRepository, never()).save(any());
    }

    // ---------- getAvailableEquipment() / validateEquipment() (read-only) ----------

    @Test
    void should_returnParsedResult_when_getAvailableEquipmentSucceeds() {
        server.expect(requestTo(AVAILABLE_URL))
                .andExpect(method(POST))
                .andRespond(withSuccess(
                        "{\"result\":{\"equipos\":[\"SN-9\"],\"total\":1}}", MediaType.APPLICATION_JSON));

        var result = service.getAvailableEquipment(null, null);
        server.verify();

        assertThat(result).isNotNull();
        assertThat(result.toString()).contains("SN-9");
    }

    @Test
    void should_returnPlainMapNotJsonNode_when_getAvailableEquipment() {
        // Guard against returning a raw JsonNode: the controller would serialize its getters
        // (array/object/nodeType...) instead of the content, breaking the client.
        server.expect(requestTo(AVAILABLE_URL))
                .andRespond(withSuccess(
                        "{\"result\":{\"equipos\":[{\"serie\":\"SN-9\"}],\"total\":1,\"devueltos\":1}}",
                        MediaType.APPLICATION_JSON));

        var result = service.getAvailableEquipment(null, null);
        server.verify();

        assertThat(result).isInstanceOf(java.util.Map.class);
        @SuppressWarnings("unchecked")
        var map = (java.util.Map<String, Object>) result;
        assertThat(map.keySet()).contains("equipos", "total", "devueltos").doesNotContain("nodeType");
    }

    @Test
    void should_returnNull_when_getAvailableEquipmentFailsWithNetworkError() {
        server.expect(requestTo(AVAILABLE_URL)).andRespond(withServerError());

        var result = service.getAvailableEquipment(null, null);
        server.verify();

        assertThat(result).isNull();
    }

    @Test
    void should_returnParsedResult_when_validateEquipmentSucceeds() {
        server.expect(requestTo(VALIDATE_URL))
                .andExpect(method(POST))
                .andRespond(withSuccess(
                        "{\"result\":{\"valido\":true}}", MediaType.APPLICATION_JSON));

        var result = service.validateEquipment(List.of("SN-1"));
        server.verify();

        assertThat(result).isNotNull();
        assertThat(result.toString()).contains("valido");
    }

    @Test
    void should_returnNull_when_validateEquipmentReturnsEmptyBody() {
        server.expect(requestTo(VALIDATE_URL))
                .andRespond(withSuccess("", MediaType.APPLICATION_JSON));

        var result = service.validateEquipment(List.of("SN-1"));
        server.verify();

        assertThat(result).isNull();
    }

    // ---------- findUnavailableEquipos() ----------

    @Test
    void should_returnOnlyUnavailableSeries_when_findUnavailableEquipos() {
        server.expect(requestTo(VALIDATE_URL))
                .andExpect(method(POST))
                .andRespond(withSuccess(
                        "{\"result\":{\"equipos\":["
                                + "{\"serie\":\"SN-1\",\"disponible\":true},"
                                + "{\"serie\":\"SN-2\",\"disponible\":false,\"motivo\":\"no existe en Odoo\"}]}}",
                        MediaType.APPLICATION_JSON));

        var unavailable = service.findUnavailableEquipos(List.of("SN-1", "SN-2"));
        server.verify();

        assertThat(unavailable).containsExactly("SN-2");
    }

    @Test
    void should_returnEmpty_when_allEquiposAvailable() {
        server.expect(requestTo(VALIDATE_URL))
                .andRespond(withSuccess(
                        "{\"result\":{\"equipos\":[{\"serie\":\"SN-1\",\"disponible\":true}]}}",
                        MediaType.APPLICATION_JSON));

        var unavailable = service.findUnavailableEquipos(List.of("SN-1"));
        server.verify();

        assertThat(unavailable).isEmpty();
    }

    @Test
    void should_returnEmptyWithoutCallingOdoo_when_equiposListIsEmpty() {
        var unavailable = service.findUnavailableEquipos(List.of());

        assertThat(unavailable).isEmpty();
    }

    @Test
    void should_returnEmpty_when_validationFailsSoLoadIsNotBlocked() {
        server.expect(requestTo(VALIDATE_URL)).andRespond(withServerError());

        var unavailable = service.findUnavailableEquipos(List.of("SN-1"));
        server.verify();

        assertThat(unavailable).isEmpty();
    }
}
