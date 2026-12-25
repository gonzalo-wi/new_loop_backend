package com.loop.new_loop_api.integrations.common.service.iService;

import com.loop.new_loop_api.common.entity.Business;

import java.util.UUID;

/** Delivers stock controls to the external system of one business (spec 012). */
public interface StockControlSender {

    /** The business whose controls this sender delivers. */
    Business business();

    /** Sends a stock control (IN for ENTRY, OUT for EXIT) and records the attempt. */
    void send(UUID controlId);

    /** Sends a stock control again even if it was already sent, overwriting its remito. */
    void resend(UUID controlId);
}
