package com.loop.new_loop_api.routes.service;

import com.loop.new_loop_api.audit.service.iService.AuditService;
import com.loop.new_loop_api.branches.repository.BranchRepository;
import com.loop.new_loop_api.common.entity.Business;
import com.loop.new_loop_api.routes.dto.UpdateRouteRequest;
import com.loop.new_loop_api.routes.exception.RouteBusinessChangeNotAllowedException;
import com.loop.new_loop_api.stockcontrols.entity.ControlStatus;
import com.loop.new_loop_api.stockcontrols.repository.StockControlRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.loop.new_loop_api.common.service.ActivationService;
import com.loop.new_loop_api.routes.dto.RouteResponse;
import com.loop.new_loop_api.routes.dto.RouteSummaryResponse;
import com.loop.new_loop_api.routes.entity.Route;
import com.loop.new_loop_api.routes.mapper.RouteMapper;
import com.loop.new_loop_api.routes.repository.RouteBranchCount;
import com.loop.new_loop_api.routes.repository.RouteRepository;
import com.loop.new_loop_api.users.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RouteServiceImplTest {

    @Mock private RouteRepository   routeRepository;
    @Mock private RouteMapper       routeMapper;
    @Mock private BranchRepository  branchRepository;
    @Mock private UserRepository    userRepository;
    @Mock private AuditService      auditService;
    @Mock private ActivationService activationService;
    @Mock private StockControlRepository stockControlRepository;

    @InjectMocks private RouteServiceImpl routeService;

    @Test
    void getAllRoutes_trimsSearch_dropsSort_andMapsResults() {
        var route    = new Route();
        var response = RouteResponse.builder().id(UUID.randomUUID()).code("Rto 2").build();
        Page<Route> repoPage = new PageImpl<>(List.of(route));

        var captor = ArgumentCaptor.forClass(Pageable.class);
        when(routeRepository.searchRoutes(eq("rto"), captor.capture())).thenReturn(repoPage);
        when(routeMapper.toResponse(route)).thenReturn(response);

        var result = routeService.getAllRoutes("  rto  ",
                PageRequest.of(2, 100, Sort.by("code").descending()));

        assertThat(result.getContent()).containsExactly(response);

        var forwarded = captor.getValue();
        assertThat(forwarded.getPageNumber()).isEqualTo(2);
        assertThat(forwarded.getPageSize()).isEqualTo(100);
        assertThat(forwarded.getSort().isSorted())
                .as("Pageable sort must be dropped; ordering lives in the native query")
                .isFalse();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   "})
    void getAllRoutes_normalizesBlankSearchToNull(String rawSearch) {
        when(routeRepository.searchRoutes(eq(null), any())).thenReturn(new PageImpl<>(List.of()));

        routeService.getAllRoutes(rawSearch, PageRequest.of(0, 20));

        verify(routeRepository).searchRoutes(eq(null), any());
    }

    @Test
    void getSummary_aggregatesCountsPerBranchAndOverall() {
        var norte = UUID.randomUUID();
        var sur   = UUID.randomUUID();
        when(routeRepository.countByBranchAndActive()).thenReturn(List.of(
                new RouteBranchCount(sur,   "Sur",   true,  4L),
                new RouteBranchCount(norte, "Norte", true,  10L),
                new RouteBranchCount(norte, "Norte", false, 2L)));

        var summary = routeService.getSummary();

        assertThat(summary.total()).isEqualTo(16);
        assertThat(summary.active()).isEqualTo(14);
        assertThat(summary.inactive()).isEqualTo(2);
        assertThat(summary.byBranch()).containsExactly(
                new RouteSummaryResponse.BranchSummary(norte, "Norte", 10, 2),
                new RouteSummaryResponse.BranchSummary(sur,   "Sur",   4,  0));
    }

    @Test
    void getSummary_returnsZerosWhenThereAreNoRoutes() {
        when(routeRepository.countByBranchAndActive()).thenReturn(List.of());

        var summary = routeService.getSummary();

        assertThat(summary).isEqualTo(new RouteSummaryResponse(0, 0, 0, List.of()));
    }

    @Test
    void shouldRejectBusinessChangeWhenRouteHasControls() throws Exception {
        var id    = UUID.randomUUID();
        var route = Route.builder().id(id).code("Rto 500").build();
        when(routeRepository.findById(id)).thenReturn(Optional.of(route));
        when(stockControlRepository.existsByRouteIdAndStatusNot(id, ControlStatus.CANCELLED)).thenReturn(true);

        assertThatThrownBy(() -> routeService.updateRoute(id, update("{\"business\":\"COFFEE\"}")))
                .isInstanceOf(RouteBusinessChangeNotAllowedException.class)
                .hasMessage("Un reparto con controles no puede cambiar de negocio");

        verify(routeRepository, never()).save(any());
    }

    @Test
    void shouldAllowBusinessChangeWhenRouteHasNoControlsOrOnlyCancelledOnes() throws Exception {
        var id      = UUID.randomUUID();
        var route   = Route.builder().id(id).code("Rto 500").build();
        var request = update("{\"business\":\"COFFEE\"}");
        when(routeRepository.findById(id)).thenReturn(Optional.of(route));
        when(stockControlRepository.existsByRouteIdAndStatusNot(id, ControlStatus.CANCELLED)).thenReturn(false);
        when(routeRepository.save(route)).thenReturn(route);
        when(routeMapper.toResponse(route)).thenReturn(RouteResponse.builder().id(id).build());

        routeService.updateRoute(id, request);

        verify(routeMapper).updateEntity(request, route, null, null);
        verify(routeRepository).save(route);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"business\":\"WATER\"}"})
    void shouldNotCheckControlsWhenBusinessDoesNotChange(String body) throws Exception {
        var id    = UUID.randomUUID();
        var route = Route.builder().id(id).code("Rto 1").business(Business.WATER).build();
        when(routeRepository.findById(id)).thenReturn(Optional.of(route));
        when(routeRepository.save(route)).thenReturn(route);
        when(routeMapper.toResponse(route)).thenReturn(RouteResponse.builder().id(id).build());

        routeService.updateRoute(id, update(body));

        verifyNoInteractions(stockControlRepository);
    }

    private static UpdateRouteRequest update(String json) throws Exception {
        return new ObjectMapper().readValue(json, UpdateRouteRequest.class);
    }
}
