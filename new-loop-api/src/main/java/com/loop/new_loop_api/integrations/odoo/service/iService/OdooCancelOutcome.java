package com.loop.new_loop_api.integrations.odoo.service.iService;

/**
 * Result of undoing an Odoo dispatch. {@code error} is the operator text, in Spanish because the app shows it
 * verbatim: the series and reasons Odoo gave, or that Odoo did not respond. Null when {@code cancelled}.
 */
public record OdooCancelOutcome(boolean cancelled, String error) {

    public static OdooCancelOutcome success() {
        return new OdooCancelOutcome(true, null);
    }

    public static OdooCancelOutcome failure(String error) {
        return new OdooCancelOutcome(false, error);
    }
}
