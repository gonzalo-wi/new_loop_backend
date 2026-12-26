package com.loop.new_loop_api.integrations.cafe.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record CafeExitProduct(String idProducto, Integer total) {
}
