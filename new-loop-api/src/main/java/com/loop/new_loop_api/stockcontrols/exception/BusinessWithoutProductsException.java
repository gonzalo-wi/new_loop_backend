package com.loop.new_loop_api.stockcontrols.exception;

import com.loop.new_loop_api.common.entity.Business;

public class BusinessWithoutProductsException extends InvalidControlLinesException {
    public BusinessWithoutProductsException(Business business) {
        super("El negocio " + label(business) + " no tiene productos activos");
    }

    private static String label(Business business) {
        return switch (business) {
            case WATER -> "Agua";
            case COFFEE -> "Café";
        };
    }
}
