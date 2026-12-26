package com.loop.new_loop_api.routes.mapper;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.loop.new_loop_api.branches.entity.Branch;
import com.loop.new_loop_api.common.entity.Business;
import com.loop.new_loop_api.routes.dto.CreateRouteRequest;
import com.loop.new_loop_api.routes.dto.UpdateRouteRequest;
import com.loop.new_loop_api.routes.entity.Route;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RouteMapperTest {

    private final RouteMapper  routeMapper  = new RouteMapper();
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void shouldCreateWaterRouteWhenBusinessIsOmitted() throws Exception {
        var request = objectMapper.readValue("{\"code\":\"Rto 1\"}", CreateRouteRequest.class);

        var route = routeMapper.toEntity(request, new Branch(), null);

        assertThat(route.getBusiness()).isEqualTo(Business.WATER);
        assertThat(routeMapper.toResponse(route).getBusiness()).isEqualTo(Business.WATER);
    }

    @Test
    void shouldCreateRouteWithTheRequestedBusiness() throws Exception {
        var request = objectMapper.readValue("{\"code\":\"Rto 500\",\"business\":\"COFFEE\"}", CreateRouteRequest.class);

        assertThat(routeMapper.toEntity(request, new Branch(), null).getBusiness()).isEqualTo(Business.COFFEE);
    }

    @Test
    void shouldKeepBusinessWhenUpdateOmitsItAndChangeItWhenSent() throws Exception {
        var route = Route.builder().code("Rto 500").business(Business.COFFEE).build();

        routeMapper.updateEntity(objectMapper.readValue("{}", UpdateRouteRequest.class), route, null, null);
        assertThat(route.getBusiness()).isEqualTo(Business.COFFEE);

        routeMapper.updateEntity(objectMapper.readValue("{\"business\":\"WATER\"}", UpdateRouteRequest.class),
                route, null, null);
        assertThat(route.getBusiness()).isEqualTo(Business.WATER);
    }
}
