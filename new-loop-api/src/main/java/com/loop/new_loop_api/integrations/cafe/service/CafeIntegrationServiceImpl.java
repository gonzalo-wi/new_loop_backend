package com.loop.new_loop_api.integrations.cafe.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.loop.new_loop_api.audit.service.iService.AuditService;
import com.loop.new_loop_api.common.entity.Business;
import com.loop.new_loop_api.integrations.cafe.client.CafeClient;
import com.loop.new_loop_api.integrations.cafe.domain.CafeAnswer;
import com.loop.new_loop_api.integrations.cafe.domain.CafeEnvironment;
import com.loop.new_loop_api.integrations.cafe.domain.CafeRetryPolicy;
import com.loop.new_loop_api.integrations.cafe.domain.CafeRouteNumber;
import com.loop.new_loop_api.integrations.cafe.domain.RetryDecision;
import com.loop.new_loop_api.integrations.cafe.mapper.CafeAttemptMapper;
import com.loop.new_loop_api.integrations.cafe.mapper.CafeRequestMapper;
import com.loop.new_loop_api.integrations.cafe.service.iService.CafeIntegrationService;
import com.loop.new_loop_api.integrations.common.entity.IntegrationAttempt;
import com.loop.new_loop_api.integrations.common.entity.IntegrationLog;
import com.loop.new_loop_api.integrations.common.entity.IntegrationName;
import com.loop.new_loop_api.integrations.common.entity.IntegrationStatus;
import com.loop.new_loop_api.integrations.common.exception.IntegrationLogNotFoundException;
import com.loop.new_loop_api.integrations.common.metrics.IntegrationCallMetrics;
import com.loop.new_loop_api.integrations.common.repository.IntegrationAttemptRepository;
import com.loop.new_loop_api.integrations.common.repository.IntegrationLogRepository;
import com.loop.new_loop_api.performance.service.OperationEventRecorder;
import com.loop.new_loop_api.stockcontrols.entity.ControlStatus;
import com.loop.new_loop_api.stockcontrols.entity.ControlType;
import com.loop.new_loop_api.stockcontrols.entity.StockControl;
import com.loop.new_loop_api.stockcontrols.repository.StockControlRepository;
import com.loop.new_loop_api.users.entity.User;
import com.loop.new_loop_api.users.repository.UserRepository;
import feign.Response;
import feign.Util;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Sends coffee controls to Café. Café has no idempotency, so every send locks the control's row until the
 * transaction ends (across the HTTP call) and checks again under the lock that it still has to be sent:
 * two parallel sends of one exit would otherwise create two remitos.
 */
@Service
@RequiredArgsConstructor
public class CafeIntegrationServiceImpl implements CafeIntegrationService {

    private static final Logger log = LoggerFactory.getLogger(CafeIntegrationServiceImpl.class);

    private static final String OPERATION_IN  = "IN";
    private static final String OPERATION_OUT = "OUT";
    private static final String ENTITY_NAME   = "StockControl";
    private static final String SENT_ACTION   = "SEND_TO_CAFE";
    private static final String ERROR_ACTION  = "CAFE_ERROR";

    private final StockControlRepository       stockControlRepository;
    private final UserRepository               userRepository;
    private final IntegrationLogRepository     integrationLogRepository;
    private final IntegrationAttemptRepository attemptRepository;
    private final CafeClient                   cafeClient;
    private final CafeRequestMapper            requestMapper;
    private final CafeRetryPolicy              retryPolicy;
    private final CafeEnvironment              environment;
    private final ObjectMapper                 objectMapper;
    private final AuditService                 auditService;
    private final IntegrationCallMetrics       integrationCallMetrics;
    private final OperationEventRecorder       operationEventRecorder;
    private final Clock                        clock;

    /** The answer of a send, with the exception when there was none. */
    private record Outcome(CafeAnswer answer, Exception cause) {
    }

    @Override
    public Business business() {
        return Business.COFFEE;
    }

    @Override
    @Transactional
    public void send(UUID controlId) {
        var control = stockControlRepository.findByIdForUpdate(controlId).orElse(null);
        if (control == null) {
            log.warn("Café send skipped: stock control {} no longer exists", controlId);
            return;
        }
        if (control.getStatus() == ControlStatus.SENT_TO_AGUAS) {
            log.warn("Café send skipped: stock control {} was already sent", controlId);
            return;
        }
        attempt(control, createLog(control), List.of());
    }

    @Override
    @Transactional
    public void resend(UUID controlId) {
        var control = stockControlRepository.findByIdForUpdate(controlId).orElse(null);
        if (control == null) {
            log.warn("Café resend skipped: stock control {} no longer exists", controlId);
            return;
        }
        attempt(control, createLog(control), List.of());
    }

    @Override
    @Transactional
    public void retry(UUID logId) {
        lockForRetry(logId).ifPresent(retry -> attemptAgain(retry.control(), retry.log(), attemptsOf(logId)));
    }

    @Override
    @Transactional
    public void retryIfDue(UUID logId) {
        lockForRetry(logId).ifPresent(retry -> {
            var attempts = attemptsOf(logId);
            if (!attempts.isEmpty() && decide(retry.control(), attempts).status() == RetryDecision.Status.DUE) {
                attemptAgain(retry.control(), retry.log(), attempts);
            }
        });
    }

    @Override
    @Transactional(readOnly = true)
    public void announceWindowEnd(UUID logId) {
        var controlId = entityIdOf(logId);
        var attempts = attemptsOf(logId);
        stockControlRepository.findById(controlId)
                .filter(control -> !attempts.isEmpty())
                .ifPresent(control -> logNoMoreRetries(control, attempts.getLast().getMessage()));
    }

    private record Retry(StockControl control, IntegrationLog log) {
    }

    /**
     * Locks the control and only then reads the log, so both are what the previous holder of the lock left.
     * Empty when there is nothing to re-send: the control is no longer in send error (sent or cancelled), or a
     * newer send (the one of a correction) replaced this log.
     */
    private Optional<Retry> lockForRetry(UUID logId) {
        var controlId = entityIdOf(logId);
        var control = stockControlRepository.findByIdForUpdate(controlId).orElse(null);
        if (control == null) {
            log.warn("Café retry skipped: stock control {} no longer exists", controlId);
            return Optional.empty();
        }
        var integrationLog = integrationLogRepository.findById(logId)
                .orElseThrow(() -> new IntegrationLogNotFoundException(logId));
        var newest = integrationLogRepository
                .findFirstByIntegrationNameAndEntityIdOrderByCreatedAtDesc(IntegrationName.CAFE, controlId)
                .map(IntegrationLog::getId)
                .orElse(null);
        if (integrationLog.getStatus() == IntegrationStatus.SENT
                || control.getStatus() != ControlStatus.AGUAS_ERROR
                || !logId.equals(newest)) {
            log.info("Café retry of log {} skipped: nothing to re-send for control {}", logId, controlId);
            return Optional.empty();
        }
        return Optional.of(new Retry(control, integrationLog));
    }

    private UUID entityIdOf(UUID logId) {
        return integrationLogRepository.findEntityIdById(logId)
                .orElseThrow(() -> new IntegrationLogNotFoundException(logId));
    }

    private List<IntegrationAttempt> attemptsOf(UUID logId) {
        return attemptRepository.findByIntegrationLogIdInOrderByAttemptedAtAsc(List.of(logId));
    }

    private RetryDecision decide(StockControl control, List<IntegrationAttempt> attempts) {
        return retryPolicy.decide(control.getType(), control.getControlDate(),
                CafeAttemptMapper.toPolicyAttempts(attempts), LocalDateTime.now(clock));
    }

    /** Saved before the first attempt, which references it. */
    private IntegrationLog createLog(StockControl control) {
        return integrationLogRepository.saveAndFlush(IntegrationLog.builder()
                .integrationName(IntegrationName.CAFE)
                .operationType(control.getType() == ControlType.ENTRY ? OPERATION_IN : OPERATION_OUT)
                .entityName(ENTITY_NAME)
                .entityId(control.getId())
                .status(IntegrationStatus.PENDING)
                .retryCount(0)
                .build());
    }

    private void attemptAgain(StockControl control, IntegrationLog integrationLog, List<IntegrationAttempt> previous) {
        // The panel's manual retry checks that the count moved.
        integrationLog.setRetryCount(integrationLog.getRetryCount() + 1);
        attempt(control, integrationLog, previous);
    }

    private void attempt(StockControl control, IntegrationLog integrationLog, List<IntegrationAttempt> previous) {
        var now = LocalDateTime.now(clock);
        var outcome = CafeRouteNumber.of(control.getRoute().getCode())
                .map(number -> call(control, integrationLog, number))
                .orElseGet(() -> new Outcome(CafeAnswer.notSent(
                        "El reparto " + control.getRoute().getCode() + " no tiene número"), null));
        var answer = outcome.answer();

        if (answer.success()) {
            markSent(control, integrationLog, answer, now);
        } else {
            markError(control, integrationLog, outcome);
        }
        integrationLogRepository.save(integrationLog);
        stockControlRepository.save(control);
        var attempt = IntegrationAttempt.builder()
                .integrationLogId(integrationLog.getId())
                .attemptedAt(now)
                .httpStatus(answer.httpStatus())
                .message(answer.message())
                .build();
        attemptRepository.save(attempt);
        announceEndOfRetries(control, previous, attempt);
    }

    private Outcome call(StockControl control, IntegrationLog integrationLog, int routeNumber) {
        Object request;
        Supplier<Response> call;
        if (control.getType() == ControlType.ENTRY) {
            var entry = requestMapper.entry(control, routeNumber, supervisorOf(control), environment);
            request = entry;
            call    = () -> cafeClient.sendEntry(entry);
        } else {
            var exit = requestMapper.exit(control, routeNumber, environment);
            request = exit;
            call    = () -> cafeClient.sendExit(exit);
        }
        var payload = serialize(request);
        integrationLog.setRequestPayload(payload);
        log.info("Café {} request for control {}: {}", integrationLog.getOperationType(), control.getId(), payload);

        try (Response response = call.get()) {
            return new Outcome(CafeAnswer.from(response.status(), readBody(response)), null);
        } catch (Exception e) {
            return new Outcome(CafeAnswer.noAnswer(e), e);
        }
    }

    private void markSent(StockControl control, IntegrationLog integrationLog, CafeAnswer answer, LocalDateTime now) {
        integrationLog.setStatus(IntegrationStatus.SENT);
        integrationLog.setResponsePayload(answer.message());
        integrationLog.setErrorMessage(null);
        integrationLog.setSentAt(now);

        control.setStatus(ControlStatus.SENT_TO_AGUAS);
        if (answer.formulario() != null) control.setAguasFormulario(answer.formulario());
        if (answer.nroRemito() != null)  control.setAguasNroRemito(answer.nroRemito());

        auditService.register(SENT_ACTION, ENTITY_NAME, control.getId(), null,
                Map.of("operation", integrationLog.getOperationType(), "status", IntegrationStatus.SENT));
        log.info("Café {} sent successfully for control {}. Response: {}",
                integrationLog.getOperationType(), control.getId(), answer.message());
        integrationCallMetrics.recordSuccess(IntegrationName.CAFE);
    }

    private void markError(StockControl control, IntegrationLog integrationLog, Outcome outcome) {
        var answer = outcome.answer();
        var error = answer.httpStatus() == null
                ? answer.message()
                : "HTTP " + answer.httpStatus() + " - " + answer.message();
        integrationLog.setStatus(IntegrationStatus.ERROR);
        integrationLog.setErrorMessage(error);
        control.setStatus(ControlStatus.AGUAS_ERROR);

        auditService.register(ERROR_ACTION, ENTITY_NAME, control.getId(), null,
                Map.of("operation", integrationLog.getOperationType(), "error", error));
        log.error("Café {} failed for control {}: {}",
                integrationLog.getOperationType(), control.getId(), error, outcome.cause());
        operationEventRecorder.integrationError(IntegrationName.CAFE, control);
        integrationCallMetrics.recordError(IntegrationName.CAFE);
    }

    /** The operator's signal that a conflicted exit has to be solved by hand: it will not be tried again. */
    private void announceEndOfRetries(StockControl control, List<IntegrationAttempt> previous,
                                      IntegrationAttempt last) {
        if (!Integer.valueOf(409).equals(last.getHttpStatus())) {
            return;
        }
        var attempts = new ArrayList<>(previous);
        attempts.add(last);
        if (decide(control, attempts).status() == RetryDecision.Status.WINDOW_ENDED) {
            logNoMoreRetries(control, last.getMessage());
        }
    }

    private void logNoMoreRetries(StockControl control, String lastAnswer) {
        log.warn("Café: no more automatic retries scheduled for control {} (route {}, date {}): the next 409 "
                        + "retry would fall after the control date. Last answer: {}",
                control.getId(), control.getRoute().getCode(), control.getControlDate(), lastAnswer);
    }

    private String supervisorOf(StockControl control) {
        if (control.getControllerId() == null) return null;
        return userRepository.findById(control.getControllerId())
                .map(User::getUsername)
                .orElse(null);
    }

    private String readBody(Response response) {
        if (response.body() == null) return null;
        try {
            return Util.toString(response.body().asReader(StandardCharsets.UTF_8));
        } catch (IOException e) {
            log.warn("Could not read Café's answer", e);
            return null;
        }
    }

    private String serialize(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            log.warn("Could not serialize the Café request", e);
            return value.toString();
        }
    }
}
