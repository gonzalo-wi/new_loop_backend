package com.loop.new_loop_api.stockcontrols.event;

import com.loop.new_loop_api.common.entity.Business;

import java.util.UUID;

/**
 * Published once a SUPERVISOR or ADMIN correction to an already-sent ENTRY control is saved locally,
 * so the corrected data can be re-sent, overwriting the previous remito.
 */
public record StockControlCorrectedEvent(UUID controlId, Business business) {
}
