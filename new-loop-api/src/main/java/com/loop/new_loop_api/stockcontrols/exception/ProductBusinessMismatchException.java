package com.loop.new_loop_api.stockcontrols.exception;

public class ProductBusinessMismatchException extends InvalidControlLinesException {
    public ProductBusinessMismatchException(String code) {
        super("El producto " + code + " no pertenece al negocio del reparto");
    }
}
