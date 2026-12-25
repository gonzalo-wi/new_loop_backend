package com.loop.new_loop_api.stockcontrols.event;

import com.loop.new_loop_api.common.entity.Business;

import java.util.UUID;

/**
 * Published once a stock control is saved locally and ready to be sent to the system of its business:
 * - EXIT controls right after creation
 * - ENTRY controls right after the driver approves them
 */
public record StockControlReadyToSendEvent(UUID controlId, Business business) {
}
