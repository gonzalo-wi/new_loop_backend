package com.loop.new_loop_api.integrations.common.service;

import com.loop.new_loop_api.integrations.aguas.service.iService.AguasEquipmentService;
import com.loop.new_loop_api.integrations.aguas.service.iService.AguasIntegrationService;
import com.loop.new_loop_api.integrations.cafe.service.iService.CafeIntegrationService;
import com.loop.new_loop_api.integrations.common.entity.IntegrationName;
import com.loop.new_loop_api.integrations.common.exception.IntegrationLogNotFoundException;
import com.loop.new_loop_api.integrations.common.repository.IntegrationLogRepository;
import com.loop.new_loop_api.integrations.odoo.service.OdooDispatchServiceImpl;
import com.loop.new_loop_api.integrations.odoo.service.OdooNoNormalizadoServiceImpl;
import com.loop.new_loop_api.integrations.odoo.service.iService.OdooDispatchService;
import com.loop.new_loop_api.integrations.odoo.service.iService.OdooNoNormalizadoService;
import com.loop.new_loop_api.integrations.odoo.service.iService.OdooRepairService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.UUID;

/** Routes an integration-log retry to the handler that owns it (by integration + entity/operation). */
@Service
@RequiredArgsConstructor
public class IntegrationRetryDispatcher {

    private static final Logger log = LoggerFactory.getLogger(IntegrationRetryDispatcher.class);

    private static final String OPERATION_REPAIR_CREATE = "REPAIR_CREATE";

    private final IntegrationLogRepository integrationLogRepository;
    private final AguasIntegrationService  aguasIntegrationService;   // Aguas / StockControl
    private final AguasEquipmentService    aguasEquipmentService;     // Aguas / DispenserMovement
    private final OdooRepairService        odooRepairService;         // Odoo  / DispenserMovement (UNLOAD -> repair intake)
    private final OdooDispatchService      odooDispatchService;       // Odoo  / DispenserMovement (LOAD -> dispatch/salida)
    private final OdooNoNormalizadoService odooNoNormalizadoService;  // Odoo  / DispenserMovement (UNLOAD unregistered -> no normalizados)
    private final CafeIntegrationService   cafeIntegrationService;    // Café  / StockControl

    public void retry(UUID logId) {
        var integrationLog = integrationLogRepository.findById(logId)
                .orElseThrow(() -> new IntegrationLogNotFoundException(logId));

        if (integrationLog.getIntegrationName() == IntegrationName.ODOO) {
            // Several independent Odoo flows share DispenserMovement: route by operationType.
            var operation = integrationLog.getOperationType();
            if (OPERATION_REPAIR_CREATE.equals(operation)) {
                odooRepairService.retry(logId);
            } else if (OdooDispatchServiceImpl.OPERATION_CANCEL.equals(operation)) {
                odooDispatchService.retryCancel(logId);
            } else if (OdooNoNormalizadoServiceImpl.OPERATION.equals(operation)) {
                odooNoNormalizadoService.retry(logId);
            } else {
                odooDispatchService.retry(logId);
            }
            return;
        }

        if (integrationLog.getIntegrationName() == IntegrationName.CAFE) {
            cafeIntegrationService.retry(logId);
            return;
        }

        // Aguas: route by the entity the log belongs to
        switch (integrationLog.getEntityName()) {
            case "StockControl"      -> aguasIntegrationService.retry(logId);
            case "DispenserMovement" -> aguasEquipmentService.retry(logId);
            default -> log.warn("No retry handler for {}/{} (log {})",
                    integrationLog.getIntegrationName(), integrationLog.getEntityName(), logId);
        }
    }
}
