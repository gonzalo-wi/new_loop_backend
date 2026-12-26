package com.loop.new_loop_api.stockcontrols.exception;

/** The product lines of a control are not acceptable for its business. */
public abstract class InvalidControlLinesException extends RuntimeException {
    protected InvalidControlLinesException(String message) {
        super(message);
    }
}
