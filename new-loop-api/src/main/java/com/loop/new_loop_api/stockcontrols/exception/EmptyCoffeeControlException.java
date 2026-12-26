package com.loop.new_loop_api.stockcontrols.exception;

public class EmptyCoffeeControlException extends InvalidControlLinesException {
    public EmptyCoffeeControlException() {
        super("Un control de café necesita al menos un producto con cantidad");
    }
}
