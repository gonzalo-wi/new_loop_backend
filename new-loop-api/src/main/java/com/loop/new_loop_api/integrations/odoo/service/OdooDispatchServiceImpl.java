package com.loop.new_loop_api.integrations.odoo.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.loop.new_loop_api.audit.service.iService.AuditService;
import com.loop.new_loop_api.dispensers.entity.DispenserMovement;
import com.loop.new_loop_api.dispensers.entity.DispenserMovementStatus;
import com.loop.new_loop_api.dispensers.entity.DispenserMovementType;
import com.loop.new_loop_api.dispensers.repository.DispenserMovementRepository;
import com.loop.new_loop_api.integrations.common.entity.IntegrationLog;
import com.loop.new_loop_api.integrations.common.entity.IntegrationName;
import com.loop.new_loop_api.integrations.common.entity.IntegrationStatus;
import com.loop.new_loop_api.integrations.common.exception.IntegrationLogNotFoundException;
import com.loop.new_loop_api.integrations.common.metrics.IntegrationCallMetrics;
import com.loop.new_loop_api.integrations.common.repository.IntegrationLogRepository;
import com.loop.new_loop_api.integrations.odoo.client.OdooDispatchClientConfig;
import com.loop.new_loop_api.integrations.odoo.mapper.OdooDispatchMapper;
import com.loop.new_loop_api.integrations.odoo.service.iService.OdooCancelOutcome;
import com.loop.new_loop_api.integrations.odoo.service.iService.OdooDispatchService;
import com.loop.new_loop_api.performance.service.OperationEventRecorder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

@Service
public class OdooDispatchServiceImpl implements OdooDispatchService {

    private static final Logger log = LoggerFactory.getLogger(OdooDispatchServiceImpl.class);

    private static final String OPERATION   = "DISPATCH_CREATE";
    public static final String  OPERATION_CANCEL = "DISPATCH_CANCEL";
    private static final String ENTITY_NAME = "DispenserMovement";
    private static final String STATUS_SENT  = DispenserMovement.ODOO_STATUS_SENT;
    private static final String STATUS_ERROR = "ERROR";
    private static final String REASON_NONE_AVAILABLE = "NINGUN_EQUIPO_DISPONIBLE";

    private static final String PATH_CREATE      = "/api/v1/salida/create";
    private static final String PATH_VALIDATE     = "/api/v1/salida/validar";
    private static final String PATH_AVAILABLE    = "/api/v1/salida/disponibles";
    private static final String PATH_CANCEL       = "/api/v1/salida/anular";
    /** Keys Odoo uses for the reason of a failed call, in the order they are read. */
    private static final List<String> ERROR_KEYS = List.of("error", "message", "mensaje");
    private static final String DISPATCH_NOT_RETRIED = "Not retried: the movement is no longer active";
    private static final String CANCEL_NOT_RETRIED =
            "Not retried: the cancel was blocked; cancel the movement again to re-send it";
    // The cancel-failure texts are Spanish on purpose: the app shows the error message verbatim to the operator.
    // Technical detail (exception, raw body, movement id) goes to the integration log and the WARN log instead.
    private static final String CANCEL_REJECTED_PREFIX = "Odoo no permitió anular la carga: ";
    private static final String CANCEL_REJECTED_SUFFIX = ". No se canceló nada.";
    private static final String CANCEL_NO_RESPONSE     =
            "Odoo no respondió. No se canceló nada; intentá de nuevo en unos minutos.";
    private static final String CANCEL_HTTP_ERROR      =
            "Odoo respondió con un error (HTTP %d). No se canceló nada; intentá de nuevo.";

    private final DispenserMovementRepository dispenserMovementRepository;
    private final IntegrationLogRepository    integrationLogRepository;
    private final OdooDispatchMapper          odooDispatchMapper;
    private final ObjectMapper                objectMapper;
    private final AuditService                auditService;
    private final IntegrationCallMetrics      integrationCallMetrics;
    private final OperationEventRecorder      operationEventRecorder;

    private final RestClient restClient;
    private final TransactionTemplate newTransaction;

    @Value("${integrations.odoo.dispatch.base-url}")
    private String baseUrl;

    @Value("${integrations.odoo.dispatch.api-key}")
    private String apiKey;

    public OdooDispatchServiceImpl(DispenserMovementRepository dispenserMovementRepository,
                                   IntegrationLogRepository integrationLogRepository,
                                   OdooDispatchMapper odooDispatchMapper,
                                   ObjectMapper objectMapper,
                                   AuditService auditService,
                                   IntegrationCallMetrics integrationCallMetrics,
                                   OperationEventRecorder operationEventRecorder,
                                   @Qualifier(OdooDispatchClientConfig.REST_CLIENT_BEAN) RestClient restClient,
                                   PlatformTransactionManager transactionManager) {
        this.dispenserMovementRepository = dispenserMovementRepository;
        this.integrationLogRepository    = integrationLogRepository;
        this.odooDispatchMapper          = odooDispatchMapper;
        this.objectMapper                = objectMapper;
        this.auditService                = auditService;
        this.integrationCallMetrics      = integrationCallMetrics;
        this.operationEventRecorder      = operationEventRecorder;
        this.restClient                  = restClient;
        this.newTransaction              = new TransactionTemplate(transactionManager);
        this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Override
    @Transactional
    public void send(UUID movementId) {
        var movement = dispenserMovementRepository.findById(movementId).orElse(null);
        if (movement == null) {
            log.warn("Odoo dispatch send skipped: dispenser movement {} no longer exists", movementId);
            return;
        }
        if (movement.getType() != DispenserMovementType.LOAD) {
            return; // Odoo dispatch only handles LOAD (salida to reparto)
        }
        if (movement.getStatus() != DispenserMovementStatus.SENT_TO_AGUAS) {
            log.warn("Odoo dispatch send skipped: movement {} is not yet confirmed in Aguas", movementId);
            return;
        }
        if (STATUS_SENT.equals(movement.getOdooStatus())) {
            log.warn("Odoo dispatch send skipped: movement {} was already sent to Odoo", movementId);
            return;
        }
        attempt(movement, newLog(movement));
    }

    @Override
    @Transactional
    public void retry(UUID logId) {
        var integrationLog = integrationLogRepository.findById(logId)
                .orElseThrow(() -> new IntegrationLogNotFoundException(logId));

        if (OPERATION_CANCEL.equals(integrationLog.getOperationType())) {
            // Re-running the create for a failed cancel would dispatch the load to Odoo again.
            retryCancel(logId);
            return;
        }
        if (integrationLog.getStatus() == IntegrationStatus.SENT) {
            return;
        }
        var movement = dispenserMovementRepository.findById(integrationLog.getEntityId()).orElse(null);
        if (movement == null || STATUS_SENT.equals(movement.getOdooStatus())) {
            return;
        }
        if (movement.getStatus() != DispenserMovementStatus.SENT_TO_AGUAS) {
            // A cancelled load skipped its anular (it never reached Odoo): dispatching it now leaves an orphan picking.
            closeWithoutRetry(integrationLog, DISPATCH_NOT_RETRIED);
            return;
        }
        integrationLog.setRetryCount(integrationLog.getRetryCount() + 1);
        attempt(movement, integrationLog);
    }

    /**
     * Never throws for an Odoo failure: the caller blocks the cancel and rolls back. The Odoo call runs with no
     * transaction of its own (no second DB connection held while waiting on Odoo); only the log, audit and
     * metric writes go in a short new transaction, so a failed attempt's log survives the caller's rollback
     * (same as the Aguas delete log). The movement is not saved here; the caller cancels it.
     */
    @Override
    public OdooCancelOutcome cancelDispatch(DispenserMovement movement) {
        if (!movement.isDispatchedToOdoo()) return OdooCancelOutcome.success();
        return attemptCancel(movement, newLog(movement, OPERATION_CANCEL));
    }

    /**
     * A failed cancel was blocked, so the movement is still active and nothing waits to be undone in Odoo.
     * Re-sending it on our own would release dispensers that are still on the truck: the log is only closed,
     * and the operator cancels the movement again when Odoo allows it.
     */
    @Override
    @Transactional
    public void retryCancel(UUID logId) {
        var integrationLog = integrationLogRepository.findById(logId)
                .orElseThrow(() -> new IntegrationLogNotFoundException(logId));
        if (integrationLog.getStatus() != IntegrationStatus.ERROR) return;

        closeWithoutRetry(integrationLog, CANCEL_NOT_RETRIED);
    }

    /** Terminal, so the scheduler stops picking it up; retryCount stays, as nothing was sent. */
    private void closeWithoutRetry(IntegrationLog integrationLog, String reason) {
        integrationLog.setStatus(IntegrationStatus.CANCELLED);
        integrationLog.setErrorMessage(appendReason(integrationLog.getErrorMessage(), reason));
        integrationLogRepository.save(integrationLog);
        log.info("Odoo {} log {} closed without retry for movement {}: {}", integrationLog.getOperationType(),
                integrationLog.getId(), integrationLog.getEntityId(), reason);
    }

    private static String appendReason(String errorMessage, String reason) {
        return errorMessage == null || errorMessage.isBlank() ? reason : errorMessage + " | " + reason;
    }

    @Override
    public Object getAvailableEquipment(Integer limite, Integer offset) {
        var request = odooDispatchMapper.toAvailableRequest(limite, offset);
        return toPlain(readCatalogNode(PATH_AVAILABLE, request));
    }

    @Override
    public Object validateEquipment(List<String> equipos) {
        var request = odooDispatchMapper.toValidateRequest(equipos);
        return toPlain(readCatalogNode(PATH_VALIDATE, request));
    }

    @Override
    public Set<String> findUnavailableEquipos(List<String> equipos) {
        if (equipos == null || equipos.isEmpty()) return Set.of();
        var request = odooDispatchMapper.toValidateRequest(equipos);
        return parseUnavailable(readCatalogNode(PATH_VALIDATE, request));
    }

    /**
     * Reads Odoo's /validar response and returns the series flagged as not available. Odoo may return the
     * list either as a bare array or wrapped in {@code {"equipos": [...]}}; both are handled. A serial with
     * no explicit {@code disponible} flag is treated as available so we never exclude on ambiguous data.
     */
    private Set<String> parseUnavailable(JsonNode result) {
        if (result == null) return Set.of();
        var array = result.isArray() ? result : result.get("equipos");
        if (array == null || !array.isArray()) return Set.of();
        var unavailable = new HashSet<String>();
        for (var item : array) {
            if (!item.path("disponible").asBoolean(true)) {
                var serie = item.path("serie").asText(null);
                if (serie != null) unavailable.add(OdooDispatchMapper.normalizeSerial(serie));
            }
        }
        return unavailable;
    }

    private IntegrationLog newLog(DispenserMovement movement) {
        return newLog(movement, OPERATION);
    }

    private IntegrationLog newLog(DispenserMovement movement, String operation) {
        return IntegrationLog.builder()
                .integrationName(IntegrationName.ODOO)
                .operationType(operation)
                .entityName(ENTITY_NAME)
                .entityId(movement.getId())
                .status(IntegrationStatus.PENDING)
                .retryCount(0)
                .build();
    }

    private void attempt(DispenserMovement movement, IntegrationLog integrationLog) {
        var referenciaExterna = odooDispatchMapper.buildExternalReference(movement);
        movement.setOdooReference(referenciaExterna);
        // Only the outcome of this attempt counts: a retry that errors out must not keep an older skip.
        recordSkipped(movement, List.of());

        // Normalized up front so the series Odoo echoes back in "detalle" match what we sent.
        var equipos = OdooDispatchMapper.normalizeSerials(movement.serialsToSend());
        var outcome = dispatch(movement, equipos, referenciaExterna);
        integrationLog.setRequestPayload(outcome.requestPayload());

        if (outcome.success()) {
            markSent(integrationLog, movement, outcome.body(), outcome.result());
            return;
        }

        // "Todo o nada": Odoo rechaza el lote entero si algún equipo no está en expedición y devuelve
        // las series ofensivas en "detalle". Reintentamos una vez con solo las disponibles para que un
        // equipo mal ubicado no bloquee al resto. Aguas ya recibió la lista completa; solo se filtra Odoo.
        var unavailable = extractUnavailableSeries(outcome.result());
        if (!unavailable.isEmpty()) {
            var available = equipos.stream().filter(equipo -> !unavailable.contains(equipo)).toList();
            if (available.isEmpty()) {
                recordSkipped(movement, equipos);
                closeNoneAvailable(integrationLog, movement, outcome);
                return;
            }
            if (available.size() < equipos.size()) {
                var retry = dispatch(movement, new ArrayList<>(available), referenciaExterna);
                integrationLog.setRequestPayload(retry.requestPayload());
                if (retry.success()) {
                    recordSkipped(movement, equipos.stream().filter(unavailable::contains).toList());
                    log.info("Odoo dispatch retried for movement {} excluding unavailable equipos {}",
                            movement.getId(), unavailable);
                    markSent(integrationLog, movement, retry.body(), retry.result());
                } else {
                    markError(integrationLog, movement, describe(retry));
                }
                return;
            }
        }
        markError(integrationLog, movement, describe(outcome));
    }

    private OdooCancelOutcome attemptCancel(DispenserMovement movement, IntegrationLog integrationLog) {
        var request        = odooDispatchMapper.toCancelRequest(movement.getOdooReference());
        var requestPayload = serialize(request);
        integrationLog.setRequestPayload(requestPayload);
        log.info("Odoo {} request for movement {}: {}", OPERATION_CANCEL, movement.getId(), requestPayload);

        var outcome = post(PATH_CANCEL, request, requestPayload);
        integrationLog.setResponsePayload(outcome.body());
        if (outcome.success()) {
            newTransaction.executeWithoutResult(status -> markCancelSent(integrationLog, movement, outcome.result()));
            return OdooCancelOutcome.success();
        }
        var operatorError = describeForOperator(outcome);
        newTransaction.executeWithoutResult(status -> markCancelError(integrationLog, movement, describe(outcome)));
        return OdooCancelOutcome.failure(operatorError);
    }

    /** Short operator text: the series and reasons Odoo gave, or that it could not be reached. */
    private String describeForOperator(DispatchOutcome outcome) {
        if (outcome.exception() != null) return CANCEL_NO_RESPONSE;
        var result = outcome.result();
        if (result != null) {
            var detalle = result.get("detalle");
            if (detalle != null && detalle.isArray() && !detalle.isEmpty()) {
                return CANCEL_REJECTED_PREFIX + formatDetail(detalle) + CANCEL_REJECTED_SUFFIX;
            }
            for (var key : ERROR_KEYS) {
                if (result.hasNonNull(key)) return CANCEL_REJECTED_PREFIX + result.get(key).asText() + CANCEL_REJECTED_SUFFIX;
            }
        }
        return String.format(CANCEL_HTTP_ERROR, outcome.status());
    }

    /** {@code ya_anulado} means an earlier call already undid it: still a success, the call is idempotent. */
    private void markCancelSent(IntegrationLog integrationLog, DispenserMovement movement, JsonNode result) {
        integrationLog.setStatus(IntegrationStatus.SENT);
        integrationLog.setErrorMessage(null);
        integrationLog.setSentAt(LocalDateTime.now());
        integrationLogRepository.save(integrationLog);

        var yaAnulado     = result.path("ya_anulado").asBoolean(false);
        var cancelPicking = result.path("anulacion_picking_name").asText("");
        auditService.register("CANCEL_DISPENSER_IN_ODOO", ENTITY_NAME, movement.getId(), null,
                Map.of("reference", movement.getOdooReference(), "cancelPicking", cancelPicking,
                        "yaAnulado", yaAnulado));
        log.info("Odoo dispatch cancelled for movement {} (reference {}, picking {}, yaAnulado {})",
                movement.getId(), movement.getOdooReference(), cancelPicking, yaAnulado);
        integrationCallMetrics.recordSuccess(IntegrationName.ODOO);
    }

    private void markCancelError(IntegrationLog integrationLog, DispenserMovement movement, String errorMessage) {
        integrationLog.setStatus(IntegrationStatus.ERROR);
        integrationLog.setErrorMessage(errorMessage);
        integrationLogRepository.save(integrationLog);

        auditService.register("ODOO_ERROR", ENTITY_NAME, movement.getId(), null,
                Map.of("error", errorMessage, "operation", OPERATION_CANCEL));
        log.warn("Odoo {} failed for movement {} (reference {}, route {}); the cancel is blocked: {}",
                OPERATION_CANCEL, movement.getId(), movement.getOdooReference(), movement.getRouteCode(),
                errorMessage);
        operationEventRecorder.integrationError(IntegrationName.ODOO, movement);
        integrationCallMetrics.recordError(IntegrationName.ODOO);
    }

    private static void recordSkipped(DispenserMovement movement, List<String> skipped) {
        movement.getOdooSkippedSerials().clear();
        movement.getOdooSkippedSerials().addAll(skipped);
    }

    private DispatchOutcome dispatch(DispenserMovement movement, List<String> equipos, String referenciaExterna) {
        var request        = odooDispatchMapper.toCreateRequest(movement, equipos, referenciaExterna);
        var requestPayload = serialize(request);
        log.info("Odoo {} request for movement {}: {}", OPERATION, movement.getId(), requestPayload);
        return post(PATH_CREATE, request, requestPayload);
    }

    /** JSON-RPC call whose {@code result.success} tells the outcome; a failed call is an unsuccessful outcome. */
    private DispatchOutcome post(String path, Object request, String requestPayload) {
        try {
            var http = restClient.post()
                    .uri(baseUrl + path)
                    .header("X-API-Key", apiKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .exchange((req, res) -> new OdooHttpResult(
                            res.getStatusCode().value(),
                            new String(res.getBody().readAllBytes(), StandardCharsets.UTF_8)));

            var result  = extractResult(http.status(), http.body());
            var success = result != null && result.path("success").asBoolean(false);
            return new DispatchOutcome(http.status(), http.body(), result, success, null, requestPayload);
        } catch (Exception e) {
            return new DispatchOutcome(0, null, null, false,
                    e.getClass().getSimpleName() + ": " + e.getMessage(), requestPayload);
        }
    }

    /** Series that Odoo flags as unavailable in the "detalle" array of a rejected batch. */
    private Set<String> extractUnavailableSeries(JsonNode result) {
        if (result == null) return Set.of();
        var detalle = result.get("detalle");
        if (detalle == null || !detalle.isArray()) return Set.of();
        return StreamSupport.stream(detalle.spliterator(), false)
                .map(item -> item.path("serie").asText(null))
                .filter(Objects::nonNull)
                .map(OdooDispatchMapper::normalizeSerial)
                .collect(Collectors.toSet());
    }

    private String describe(DispatchOutcome outcome) {
        return outcome.exception() != null
                ? outcome.exception()
                : extractError(outcome.status(), outcome.body(), outcome.result());
    }

    private record OdooHttpResult(int status, String body) {}

    private record DispatchOutcome(int status, String body, JsonNode result, boolean success,
                                   String exception, String requestPayload) {}

    private void markSent(IntegrationLog integrationLog, DispenserMovement movement, String body, JsonNode result) {
        integrationLog.setStatus(IntegrationStatus.SENT);
        integrationLog.setResponsePayload(body);
        integrationLog.setErrorMessage(null);
        integrationLog.setSentAt(LocalDateTime.now());

        movement.setOdooStatus(STATUS_SENT);
        if (result.hasNonNull("picking_id"))   movement.setOdooPickingId(result.get("picking_id").asInt());
        if (result.hasNonNull("picking_name")) movement.setOdooPickingName(result.get("picking_name").asText());

        var yaRegistrado = result.path("ya_registrado").asBoolean(false);

        persist(integrationLog, movement);
        auditService.register("SEND_DISPENSER_TO_ODOO", ENTITY_NAME, movement.getId(), null,
                Map.of("picking", movement.getOdooPickingName() != null ? movement.getOdooPickingName() : "",
                        "yaRegistrado", yaRegistrado));
        log.info("Odoo dispatch created for movement {} (picking {}, yaRegistrado {})",
                movement.getId(), movement.getOdooPickingName(), yaRegistrado);
        integrationCallMetrics.recordSuccess(IntegrationName.ODOO);
    }

    private void markError(IntegrationLog integrationLog, DispenserMovement movement, String errorMessage) {
        integrationLog.setStatus(IntegrationStatus.ERROR);
        integrationLog.setErrorMessage(errorMessage);

        movement.setOdooStatus(STATUS_ERROR);
        persist(integrationLog, movement);
        auditService.register("ODOO_ERROR", ENTITY_NAME, movement.getId(), null, Map.of("error", errorMessage));
        log.error("Odoo {} failed for movement {}: {}", OPERATION, movement.getId(), errorMessage);
        operationEventRecorder.integrationError(IntegrationName.ODOO, movement);
        integrationCallMetrics.recordError(IntegrationName.ODOO);
    }

    /**
     * None of the equipos is available in Odoo, so retrying can't succeed: the log is closed as
     * CANCELLED (terminal) to keep the retry scheduler from looping on it, and the movement is left
     * in Odoo error with the offending series for the operator to resolve.
     */
    private void closeNoneAvailable(IntegrationLog integrationLog, DispenserMovement movement, DispatchOutcome outcome) {
        var errorMessage = describe(outcome);
        integrationLog.setStatus(IntegrationStatus.CANCELLED);
        integrationLog.setErrorMessage(errorMessage);

        movement.setOdooStatus(STATUS_ERROR);
        persist(integrationLog, movement);
        auditService.register("ODOO_ERROR", ENTITY_NAME, movement.getId(), null,
                Map.of("error", errorMessage, "reason", REASON_NONE_AVAILABLE));
        log.error("Odoo {} closed for movement {}: no hay equipos disponibles en expedición. {}",
                OPERATION, movement.getId(), errorMessage);
        operationEventRecorder.integrationError(IntegrationName.ODOO, movement);
        integrationCallMetrics.recordError(IntegrationName.ODOO);
    }

    private void persist(IntegrationLog integrationLog, DispenserMovement movement) {
        integrationLogRepository.save(integrationLog);
        dispenserMovementRepository.save(movement);
    }

    /** Odoo JSON-RPC returns HTTP 200 with the outcome inside "result". */
    private JsonNode extractResult(int status, String body) {
        if (status < 200 || status >= 300 || body == null || body.isBlank()) return null;
        try {
            var result = objectMapper.readTree(body).get("result");
            return (result != null && !result.isNull()) ? result : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** Formats the "todo o nada" detail array ({serie, motivo}) when Odoo rejects the whole batch. */
    private String extractError(int status, String body, JsonNode result) {
        try {
            if (result != null) {
                var detalle = result.get("detalle");
                if (detalle != null && detalle.isArray()) {
                    var summary = formatDetail(detalle);
                    var base    = result.hasNonNull("error") ? result.get("error").asText() : "Hay equipos no disponibles";
                    return "HTTP " + status + " - " + base + ": " + summary;
                }
                for (var key : ERROR_KEYS) {
                    if (result.hasNonNull(key)) return "HTTP " + status + " - " + result.get(key).asText();
                }
            }
            if (body != null && !body.isBlank()) {
                var error = objectMapper.readTree(body).get("error");
                if (error != null && !error.isNull()) {
                    return "HTTP " + status + " - " + error.toString();
                }
            }
        } catch (Exception ignored) {
            // fall through to raw body
        }
        return "HTTP " + status + " - " + body;
    }

    private String formatDetail(JsonNode detalle) {
        return StreamSupport.stream(detalle.spliterator(), false)
                .map(item -> item.path("serie").asText() + " (" + item.path("motivo").asText() + ")")
                .reduce((a, b) -> a + ", " + b)
                .orElse("");
    }

    private JsonNode readCatalogNode(String path, Object request) {
        try {
            var http = restClient.post()
                    .uri(baseUrl + path)
                    .header("X-API-Key", apiKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .exchange((req, res) -> new OdooHttpResult(
                            res.getStatusCode().value(),
                            new String(res.getBody().readAllBytes(), StandardCharsets.UTF_8)));
            return extractResult(http.status(), http.body());
        } catch (Exception e) {
            log.error("Failed reading Odoo catalog {}: {}", path, e.getMessage());
            return null;
        }
    }

    /**
     * Converts a Jackson tree node to a plain Map/List before it leaves the service. Returning a raw
     * JsonNode from the controller makes Spring's Jackson serialize the node's own getters
     * ("array", "object", "nodeType"...) instead of its content, breaking the client.
     */
    private Object toPlain(JsonNode node) {
        return node == null ? null : objectMapper.convertValue(node, Object.class);
    }

    private String serialize(Object value) {
        if (value == null) return null;
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return value.toString();
        }
    }
}
