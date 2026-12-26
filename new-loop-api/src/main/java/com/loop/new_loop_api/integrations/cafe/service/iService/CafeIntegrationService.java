package com.loop.new_loop_api.integrations.cafe.service.iService;

import com.loop.new_loop_api.integrations.common.service.iService.StockControlSender;

import java.util.UUID;

public interface CafeIntegrationService extends StockControlSender {

    /** Re-sends a failed attempt on an operator's request, whatever the retry policy says. */
    void retry(UUID logId);

    /** Re-sends a failed attempt only if the retry policy still says it is due. */
    void retryIfDue(UUID logId);

    /** Logs that a conflicted exit's date ended and it will not be retried again. */
    void announceWindowEnd(UUID logId);
}
