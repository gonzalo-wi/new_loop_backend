package com.loop.new_loop_api.performance.service;

import com.loop.new_loop_api.common.exception.ForbiddenException;
import com.loop.new_loop_api.common.security.AuthenticatedUser;
import com.loop.new_loop_api.common.security.CurrentUserProvider;
import com.loop.new_loop_api.performance.domain.AlwaysReturnCodes;
import com.loop.new_loop_api.performance.domain.LoadBalanceCalculator.ControlLine;
import com.loop.new_loop_api.performance.domain.LoadBalanceCalculator.Product;
import com.loop.new_loop_api.performance.domain.MetricsRange;
import com.loop.new_loop_api.performance.domain.MetricsScope;
import com.loop.new_loop_api.performance.domain.RouteArrivalsExport.ArrivalRow;
import com.loop.new_loop_api.performance.exception.InvalidMetricsRangeException;
import com.loop.new_loop_api.performance.repository.AnalyticsExportRepository;
import com.loop.new_loop_api.products.entity.ProductType;
import com.loop.new_loop_api.stockcontrols.entity.ControlType;
import com.loop.new_loop_api.users.entity.Role;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AnalyticsExportServiceImplTest {

    private static final ZoneId    ARGENTINA = ZoneId.of("America/Argentina/Buenos_Aires");
    private static final LocalDate TODAY     = LocalDate.of(2026, 12, 9); // Wednesday
    private static final LocalDate DEC_1     = LocalDate.of(2026, 12, 1);
    private static final LocalDate DEC_31    = LocalDate.of(2026, 12, 31);

    @Mock private AnalyticsExportRepository repository;
    @Mock private CurrentUserProvider       currentUserProvider;

    private AnalyticsExportServiceImpl service;

    private final UUID branchId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        // 22:00 in Argentina is already the next day in UTC: the default week must follow the clock's zone.
        var clock = Clock.fixed(TODAY.atTime(22, 0).atZone(ARGENTINA).toInstant(), ARGENTINA);
        service = new AnalyticsExportServiceImpl(repository, currentUserProvider, clock,
                AlwaysReturnCodes.parse(AlwaysReturnCodes.DEFAULT));
    }

    // ---------- arrivals ----------

    @Test
    void shouldReturnAWholeMonthOfArrivalsSortedForAnAdmin() {
        actingAs(Role.ADMIN, null);
        when(repository.findArrivals(any(), any())).thenReturn(List.of(
                new ArrivalRow("Norte", "Rto 10", DEC_1, DEC_1.atTime(15, 0)),
                new ArrivalRow("Norte", "Rto 2", DEC_1, DEC_1.atTime(19, 30))));

        var result = service.getRouteArrivals(DEC_1, DEC_31, null);

        var scope = ArgumentCaptor.forClass(MetricsScope.class);
        var range = ArgumentCaptor.forClass(MetricsRange.class);
        verify(repository).findArrivals(scope.capture(), range.capture());
        assertThat(scope.getValue().allBranches()).isTrue();
        assertThat(range.getValue().from()).isEqualTo(DEC_1);
        assertThat(range.getValue().to()).isEqualTo(DEC_31);
        assertThat(result.from()).isEqualTo(DEC_1);
        assertThat(result.to()).isEqualTo(DEC_31);
        assertThat(result.arrivals()).extracting(a -> a.routeCode() + " " + a.arrivedAt())
                .containsExactly("Rto 2 19:30:00", "Rto 10 15:00:00");
    }

    @Test
    void shouldDefaultArrivalsToTheCurrentWeek() {
        actingAs(Role.ADMIN, null);

        var result = service.getRouteArrivals(null, null, null);

        assertThat(result.from()).isEqualTo(LocalDate.of(2026, 12, 7));
        assertThat(result.to()).isEqualTo(LocalDate.of(2026, 12, 13));
        assertThat(result.arrivals()).isEmpty();
    }

    @Test
    void shouldLetAnAdminPickABranchForArrivals() {
        actingAs(Role.ADMIN, null);

        service.getRouteArrivals(DEC_1, DEC_31, branchId);

        assertThat(arrivalsScope()).isEqualTo(new MetricsScope(false, branchId));
    }

    @Test
    void shouldKeepASupervisorInTheirOwnBranchForArrivals() {
        actingAs(Role.SUPERVISOR, branchId);

        service.getRouteArrivals(DEC_1, DEC_31, UUID.randomUUID());

        assertThat(arrivalsScope()).isEqualTo(new MetricsScope(false, branchId));
    }

    @Test
    void shouldDenyArrivalsToASupervisorWithoutBranch() {
        actingAs(Role.SUPERVISOR, null);

        assertThatThrownBy(() -> service.getRouteArrivals(null, null, null)).isInstanceOf(ForbiddenException.class);
        verifyNoInteractions(repository);
    }

    @Test
    void shouldDenyArrivalsToOtherRoles() {
        actingAs(Role.CONTROLADOR, branchId);

        assertThatThrownBy(() -> service.getRouteArrivals(null, null, null)).isInstanceOf(ForbiddenException.class);
        verifyNoInteractions(repository);
    }

    @Test
    void shouldDenyArrivalsWhenNobodyIsAuthenticated() {
        when(currentUserProvider.current()).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getRouteArrivals(null, null, null)).isInstanceOf(ForbiddenException.class);
        verifyNoInteractions(repository);
    }

    @Test
    void shouldRejectAnArrivalsRangeLongerThanNinetyTwoDays() {
        actingAs(Role.ADMIN, null);

        assertThatThrownBy(() -> service.getRouteArrivals(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 6, 1), null))
                .isInstanceOf(InvalidMetricsRangeException.class);
        verifyNoInteractions(repository);
    }

    @Test
    void shouldRejectAnArrivalsRangeThatEndsBeforeItStarts() {
        actingAs(Role.ADMIN, null);

        assertThatThrownBy(() -> service.getRouteArrivals(DEC_31, DEC_1, null))
                .isInstanceOf(InvalidMetricsRangeException.class);
        verifyNoInteractions(repository);
    }

    // ---------- load balance ----------

    @Test
    void shouldReturnTheLoadBalanceOfCompleteTripsForAnAdmin() {
        actingAs(Role.ADMIN, null);
        var route   = UUID.randomUUID();
        var product = new Product(UUID.randomUUID(), "B20", "Bidón 20 L", 1, false, ProductType.RETORNABLE);
        when(repository.findControlLines(any(), any())).thenReturn(List.of(
                new ControlLine(ControlType.EXIT, "Norte", route, "Rto 1", DEC_1, product, 100, 0, "Ana", true),
                new ControlLine(ControlType.ENTRY, "Norte", route, "Rto 1", DEC_1, product, 110, 12, "Beto", false)));

        var result = service.getLoadBalance(DEC_1, DEC_31, null);

        var scope = ArgumentCaptor.forClass(MetricsScope.class);
        var range = ArgumentCaptor.forClass(MetricsRange.class);
        verify(repository).findControlLines(scope.capture(), range.capture());
        assertThat(scope.getValue().allBranches()).isTrue();
        assertThat(range.getValue().from()).isEqualTo(DEC_1);
        assertThat(range.getValue().to()).isEqualTo(DEC_31);
        assertThat(result.from()).isEqualTo(DEC_1);
        assertThat(result.to()).isEqualTo(DEC_31);
        assertThat(result.rows()).singleElement().satisfies(row -> {
            assertThat(row.loaded()).isEqualTo(100);
            assertThat(row.returnedFull()).isEqualTo(12);
            assertThat(row.productOrder()).isEqualTo(1);
            assertThat(row.productType()).isEqualTo(ProductType.RETORNABLE);
            assertThat(row.alwaysReturns()).isFalse();
            assertThat(row.exitControllerName()).isEqualTo("Ana");
            assertThat(row.entryControllerName()).isEqualTo("Beto");
            assertThat(row.exitTruckOrdered()).isTrue();
            assertThat(row.entryTruckOrdered()).isFalse();
        });
    }

    @Test
    void shouldFlagTheConfiguredAlwaysReturningProductsInTheLoadBalance() {
        actingAs(Role.ADMIN, null);
        var route = UUID.randomUUID();
        var crate = new Product(UUID.randomUUID(), "c", "Canasta de soda", 4, false, ProductType.RETORNABLE);
        when(repository.findControlLines(any(), any())).thenReturn(List.of(
                new ControlLine(ControlType.EXIT, "Norte", route, "Rto 1", DEC_1, crate, 20, 0, null, true),
                new ControlLine(ControlType.ENTRY, "Norte", route, "Rto 1", DEC_1, crate, 20, 20, null, true)));

        var result = service.getLoadBalance(DEC_1, DEC_31, null);

        assertThat(result.rows()).singleElement().satisfies(row -> {
            assertThat(row.alwaysReturns()).isTrue();
            assertThat(row.exitControllerName()).isNull();
        });
    }

    @Test
    void shouldReturnEquipmentProductsFlaggedAsAlwaysReturning() {
        actingAs(Role.ADMIN, null);
        var route  = UUID.randomUUID();
        var pallet = new Product(UUID.randomUUID(), "XX", "Equipo", 9, true, ProductType.RETORNABLE);
        when(repository.findControlLines(any(), any())).thenReturn(List.of(
                new ControlLine(ControlType.EXIT, "Norte", route, "Rto 1", DEC_1, pallet, 4, 0, "Ana", true),
                new ControlLine(ControlType.ENTRY, "Norte", route, "Rto 1", DEC_1, pallet, 4, 4, "Beto", true)));

        var result = service.getLoadBalance(DEC_1, DEC_31, null);

        assertThat(result.rows()).singleElement().satisfies(row -> {
            assertThat(row.loaded()).isEqualTo(4);
            assertThat(row.alwaysReturns()).isTrue();
        });
    }

    @Test
    void shouldDefaultTheLoadBalanceToTheCurrentWeek() {
        actingAs(Role.ADMIN, null);

        var result = service.getLoadBalance(null, null, null);

        assertThat(result.from()).isEqualTo(LocalDate.of(2026, 12, 7));
        assertThat(result.to()).isEqualTo(LocalDate.of(2026, 12, 13));
        assertThat(result.rows()).isEmpty();
    }

    @Test
    void shouldLetAnAdminPickABranchForTheLoadBalance() {
        actingAs(Role.ADMIN, null);

        service.getLoadBalance(DEC_1, DEC_31, branchId);

        assertThat(linesScope()).isEqualTo(new MetricsScope(false, branchId));
    }

    @Test
    void shouldKeepASupervisorInTheirOwnBranchForTheLoadBalance() {
        actingAs(Role.SUPERVISOR, branchId);

        service.getLoadBalance(DEC_1, DEC_31, UUID.randomUUID());

        assertThat(linesScope()).isEqualTo(new MetricsScope(false, branchId));
    }

    @Test
    void shouldDenyTheLoadBalanceToASupervisorWithoutBranch() {
        actingAs(Role.SUPERVISOR, null);

        assertThatThrownBy(() -> service.getLoadBalance(null, null, null)).isInstanceOf(ForbiddenException.class);
        verifyNoInteractions(repository);
    }

    @Test
    void shouldDenyTheLoadBalanceToOtherRoles() {
        actingAs(Role.REPARTIDOR, branchId);

        assertThatThrownBy(() -> service.getLoadBalance(null, null, null)).isInstanceOf(ForbiddenException.class);
        verifyNoInteractions(repository);
    }

    @Test
    void shouldRejectALoadBalanceRangeLongerThanNinetyTwoDays() {
        actingAs(Role.ADMIN, null);

        assertThatThrownBy(() -> service.getLoadBalance(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 6, 1), null))
                .isInstanceOf(InvalidMetricsRangeException.class);
        verifyNoInteractions(repository);
    }

    @Test
    void shouldRejectALoadBalanceRangeThatEndsBeforeItStarts() {
        actingAs(Role.ADMIN, null);

        assertThatThrownBy(() -> service.getLoadBalance(DEC_31, DEC_1, null))
                .isInstanceOf(InvalidMetricsRangeException.class);
        verifyNoInteractions(repository);
    }

    @Test
    void shouldDenyTheLoadBalanceWhenNobodyIsAuthenticated() {
        when(currentUserProvider.current()).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getLoadBalance(null, null, null)).isInstanceOf(ForbiddenException.class);
        verifyNoInteractions(repository);
    }

    // ---------- helpers ----------

    private MetricsScope arrivalsScope() {
        var scope = ArgumentCaptor.forClass(MetricsScope.class);
        verify(repository).findArrivals(scope.capture(), any());
        return scope.getValue();
    }

    private MetricsScope linesScope() {
        var scope = ArgumentCaptor.forClass(MetricsScope.class);
        verify(repository).findControlLines(scope.capture(), any());
        return scope.getValue();
    }

    private void actingAs(Role role, UUID branch) {
        when(currentUserProvider.current())
                .thenReturn(Optional.of(new AuthenticatedUser(UUID.randomUUID(), "user", "User", role, branch)));
    }
}
