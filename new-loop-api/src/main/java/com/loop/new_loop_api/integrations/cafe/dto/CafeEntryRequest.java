package com.loop.new_loop_api.integrations.cafe.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.loop.new_loop_api.integrations.cafe.domain.CafeEnvironment;

import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record CafeEntryRequest(Integer idReparto,
                               List<CafeEntryProduct> products,
                               String supervisor,
                               String comments,
                               CafeEnvironment ambiente) {
}
