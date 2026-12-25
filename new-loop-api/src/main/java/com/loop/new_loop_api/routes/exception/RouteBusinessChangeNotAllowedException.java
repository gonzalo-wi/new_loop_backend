package com.loop.new_loop_api.routes.exception;

import com.loop.new_loop_api.common.exception.ConflictException;

/** Keeps the controls of a route from being split between the two external systems (spec 012, FR-5). */
public class RouteBusinessChangeNotAllowedException extends ConflictException {
    public RouteBusinessChangeNotAllowedException() {
        super("Un reparto con controles no puede cambiar de negocio");
    }
}
