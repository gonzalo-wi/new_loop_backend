package com.loop.new_loop_api.integrations.aguas.service.iService;

import com.loop.new_loop_api.integrations.common.service.iService.StockControlSender;

import java.util.UUID;

public interface AguasIntegrationService extends StockControlSender {

    /** Re-sends a previously failed attempt identified by its integration log id. */
    void retry(UUID logId);
}
