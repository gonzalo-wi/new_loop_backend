package com.loop.new_loop_api.integrations.cafe.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record CafeEntryProduct(String idProducto,
                               @JsonProperty("vta_total") Integer total,
                               @JsonProperty("vta_lleno") Integer full,
                               @JsonProperty("recambio") Integer exchange) {
}
