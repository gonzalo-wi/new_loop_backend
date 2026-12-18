package com.loop.new_loop_api.performance.service;

import com.loop.new_loop_api.common.security.CurrentUserProvider;
import com.loop.new_loop_api.performance.domain.AlwaysReturnCodes;
import com.loop.new_loop_api.performance.domain.LoadBalanceCalculator;
import com.loop.new_loop_api.performance.domain.MetricsRange;
import com.loop.new_loop_api.performance.domain.MetricsScope;
import com.loop.new_loop_api.performance.domain.RouteArrivalsExport;
import com.loop.new_loop_api.performance.dto.LoadBalanceResponse;
import com.loop.new_loop_api.performance.dto.RouteArrivalsResponse;
import com.loop.new_loop_api.performance.repository.AnalyticsExportRepository;
import com.loop.new_loop_api.performance.service.iService.AnalyticsExportService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;

/** Same access and range rules as the route statistics (spec 006): MetricsScope and MetricsRange. */
@Service
@RequiredArgsConstructor
public class AnalyticsExportServiceImpl implements AnalyticsExportService {

    private final AnalyticsExportRepository repository;
    private final CurrentUserProvider       currentUserProvider;
    private final Clock                     clock;
    private final AlwaysReturnCodes         alwaysReturnCodes;

    @Override
    @Transactional(readOnly = true)
    public RouteArrivalsResponse getRouteArrivals(LocalDate from, LocalDate to, UUID branchId) {
        var scope = scope(branchId);
        var range = MetricsRange.of(from, to, clock);
        return RouteArrivalsExport.build(range.from(), range.to(), repository.findArrivals(scope, range));
    }

    @Override
    @Transactional(readOnly = true)
    public LoadBalanceResponse getLoadBalance(LocalDate from, LocalDate to, UUID branchId) {
        var scope = scope(branchId);
        var range = MetricsRange.of(from, to, clock);
        return LoadBalanceCalculator.calculate(range.from(), range.to(), repository.findControlLines(scope, range),
                alwaysReturnCodes);
    }

    private MetricsScope scope(UUID branchId) {
        return MetricsScope.resolve(currentUserProvider.current().orElse(null), branchId);
    }
}
