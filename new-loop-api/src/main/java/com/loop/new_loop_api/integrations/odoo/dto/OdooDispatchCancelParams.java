package com.loop.new_loop_api.integrations.odoo.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Builder;
import lombok.Getter;

/** params del payload JSON-RPC de Odoo /salida/anular: the reference sent in /salida/create. */
@Getter
@Builder
public class OdooDispatchCancelParams {

    @JsonProperty("referencia_externa")
    private String referenciaExterna;
}
