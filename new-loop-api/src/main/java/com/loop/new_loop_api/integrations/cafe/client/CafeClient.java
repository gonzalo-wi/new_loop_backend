package com.loop.new_loop_api.integrations.cafe.client;

import com.loop.new_loop_api.integrations.cafe.dto.CafeEntryRequest;
import com.loop.new_loop_api.integrations.cafe.dto.CafeExitRequest;
import feign.Response;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

@FeignClient(name = "cafeClient", url = "${integrations.cafe.base-url}", configuration = CafeFeignConfig.class)
public interface CafeClient {

    @PostMapping(value = "/api/cafe/products/in",
            consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    Response sendEntry(@RequestBody CafeEntryRequest request);

    @PostMapping(value = "/api/cafe/products/out",
            consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    Response sendExit(@RequestBody CafeExitRequest request);
}
