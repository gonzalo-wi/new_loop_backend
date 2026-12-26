package com.loop.new_loop_api.integrations.cafe.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.loop.new_loop_api.integrations.cafe.domain.CafeEnvironment;

import java.util.List;

/** {@code date} is the delivery day as yyyy-MM-dd. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CafeExitRequest(Integer idReparto,
                              List<CafeExitProduct> products,
                              String date,
                              CafeEnvironment ambiente) {
}
