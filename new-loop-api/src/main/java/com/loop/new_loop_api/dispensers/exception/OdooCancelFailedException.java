package com.loop.new_loop_api.dispensers.exception;

import com.loop.new_loop_api.common.exception.ConflictException;

/**
 * The message is the operator text built by the Odoo service, in Spanish: the app shows it verbatim
 * ("No se pudo cancelar" + message). Ids and technical detail live in the integration log.
 */
public class OdooCancelFailedException extends ConflictException {
    public OdooCancelFailedException(String operatorMessage) {
        super(operatorMessage);
    }
}
