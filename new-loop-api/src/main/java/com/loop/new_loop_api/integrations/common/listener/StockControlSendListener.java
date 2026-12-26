package com.loop.new_loop_api.integrations.common.listener;

import com.loop.new_loop_api.integrations.common.service.StockControlSenders;
import com.loop.new_loop_api.stockcontrols.event.StockControlCorrectedEvent;
import com.loop.new_loop_api.stockcontrols.event.StockControlReadyToSendEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
public class StockControlSendListener {

    private final StockControlSenders senders;

    /**
     * Runs after the stock control transaction commits, on a separate thread, so the API
     * response is not blocked and an external failure never rolls back the local control.
     */
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onReady(StockControlReadyToSendEvent event) {
        senders.forBusiness(event.business()).send(event.controlId());
    }

    /**
     * Runs after a SUPERVISOR or ADMIN correction commits: re-sends the control so the
     * corrected data overwrites the previous remito.
     */
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onCorrected(StockControlCorrectedEvent event) {
        senders.forBusiness(event.business()).resend(event.controlId());
    }
}
