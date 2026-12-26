package com.loop.new_loop_api.routes.service;

import com.loop.new_loop_api.common.entity.Business;
import com.loop.new_loop_api.audit.service.iService.AuditService;
import com.loop.new_loop_api.common.service.ActivationService;
import com.loop.new_loop_api.branches.entity.Branch;
import com.loop.new_loop_api.branches.exception.BranchNotFoundException;
import com.loop.new_loop_api.branches.repository.BranchRepository;
import com.loop.new_loop_api.routes.dto.CreateRouteRequest;
import com.loop.new_loop_api.routes.dto.RouteResponse;
import com.loop.new_loop_api.routes.dto.RouteSummaryResponse;
import com.loop.new_loop_api.routes.dto.RouteSummaryResponse.BranchSummary;
import com.loop.new_loop_api.routes.dto.UpdateRouteRequest;
import com.loop.new_loop_api.routes.entity.Route;
import com.loop.new_loop_api.routes.exception.RouteBusinessChangeNotAllowedException;
import com.loop.new_loop_api.routes.exception.RouteCodeAlreadyExistsException;
import com.loop.new_loop_api.routes.exception.RouteNotFoundException;
import com.loop.new_loop_api.routes.exception.UserIsNotDriverException;
import com.loop.new_loop_api.routes.mapper.RouteMapper;
import com.loop.new_loop_api.routes.repository.RouteBranchCount;
import com.loop.new_loop_api.routes.repository.RouteRepository;
import com.loop.new_loop_api.routes.service.iService.RouteService;
import com.loop.new_loop_api.stockcontrols.entity.ControlStatus;
import com.loop.new_loop_api.stockcontrols.repository.StockControlRepository;
import com.loop.new_loop_api.users.entity.Role;
import com.loop.new_loop_api.users.entity.User;
import com.loop.new_loop_api.users.exception.UserNotFoundException;
import com.loop.new_loop_api.users.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class RouteServiceImpl implements RouteService {

    private final RouteRepository    routeRepository;
    private final RouteMapper        routeMapper;
    private final BranchRepository   branchRepository;
    private final UserRepository     userRepository;
    private final AuditService       auditService;
    private final ActivationService  activationService;
    private final StockControlRepository stockControlRepository;

    @Override
    @Transactional
    public RouteResponse createRoute(CreateRouteRequest request) {
        validateCodeIsAvailable(request.getCode());
        var branch   = findBranchById(request.getBranchId());
        var driver   = resolveDriver(request.getDriverId());
        var route    = routeMapper.toEntity(request, branch, driver);
        var response = routeMapper.toResponse(routeRepository.save(route));
        auditService.register("CREATE_ROUTE", "Route", response.getId(), null, response);
        return response;
    }

    @Override
    @Transactional(readOnly = true)
    public Page<RouteResponse> getAllRoutes(String search, Pageable pageable) {
        var normalizedSearch = (search == null || search.isBlank()) ? null : search.trim();
        // Natural ordering is defined inside the native query, so we drop the Pageable's own sort
        // and keep only page/size for the LIMIT/OFFSET.
        var pageRequest = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize());
        return routeRepository.searchRoutes(normalizedSearch, pageRequest).map(routeMapper::toResponse);
    }

    @Override
    @Transactional(readOnly = true)
    public RouteResponse getRouteById(UUID id) {
        return routeMapper.toResponse(findRouteById(id));
    }

    @Override
    @Transactional(readOnly = true)
    public RouteSummaryResponse getSummary() {
        var byBranch = summarizeByBranch(routeRepository.countByBranchAndActive());
        var active   = byBranch.stream().mapToLong(BranchSummary::active).sum();
        var inactive = byBranch.stream().mapToLong(BranchSummary::inactive).sum();
        return new RouteSummaryResponse(active + inactive, active, inactive, byBranch);
    }

    @Override
    @Transactional
    public RouteResponse updateRoute(UUID id, UpdateRouteRequest request) {
        var route    = findRouteById(id);
        var oldValue = routeMapper.toResponse(route);
        validateCodeIsAvailable(request.getCode(), route);
        validateBusinessChange(request.getBusiness(), route);
        var branch   = request.getBranchId() != null ? findBranchById(request.getBranchId()) : null;
        var driver   = request.getDriverId() != null ? resolveDriver(request.getDriverId()) : null;
        routeMapper.updateEntity(request, route, branch, driver);
        var response = routeMapper.toResponse(routeRepository.save(route));
        auditService.register("UPDATE_ROUTE", "Route", id, oldValue, response);
        return response;
    }

    @Override
    @Transactional
    public void deactivateRoute(UUID id) {
        activationService.setActive(routeRepository, findRouteById(id), id, false, "Route", "DEACTIVATE_ROUTE");
    }

    @Override
    @Transactional
    public void activateRoute(UUID id) {
        activationService.setActive(routeRepository, findRouteById(id), id, true, "Route", "ACTIVATE_ROUTE");
    }

    private List<BranchSummary> summarizeByBranch(List<RouteBranchCount> rows) {
        var byBranch = new LinkedHashMap<UUID, BranchSummary>();
        for (var row : rows) {
            byBranch.merge(row.branchId(), toBranchSummary(row), RouteServiceImpl::addCounts);
        }
        return byBranch.values().stream()
                .sorted(Comparator.comparing(BranchSummary::branchName, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    private static BranchSummary toBranchSummary(RouteBranchCount row) {
        return Boolean.TRUE.equals(row.active())
                ? new BranchSummary(row.branchId(), row.branchName(), row.count(), 0)
                : new BranchSummary(row.branchId(), row.branchName(), 0, row.count());
    }

    private static BranchSummary addCounts(BranchSummary a, BranchSummary b) {
        return new BranchSummary(a.branchId(), a.branchName(), a.active() + b.active(), a.inactive() + b.inactive());
    }

    private void validateCodeIsAvailable(String code) {
        if (routeRepository.existsByCode(code)) {
            throw new RouteCodeAlreadyExistsException(code);
        }
    }

    private void validateCodeIsAvailable(String newCode, Route route) {
        if (newCode != null && !newCode.equals(route.getCode()) && routeRepository.existsByCode(newCode)) {
            throw new RouteCodeAlreadyExistsException(newCode);
        }
    }


    private void validateBusinessChange(Business requested, Route route) {
        if (requested != null && requested != route.getBusiness()
                && stockControlRepository.existsByRouteIdAndStatusNot(route.getId(), ControlStatus.CANCELLED)) {
            throw new RouteBusinessChangeNotAllowedException();
        }
    }

    private User resolveDriver(UUID driverId) {
        if (driverId == null) return null;
        var user = findUserById(driverId);
        if (user.getRole() != Role.REPARTIDOR) {
            throw new UserIsNotDriverException(driverId);
        }
        return user;
    }

    private Route findRouteById(UUID id) {
        return routeRepository.findById(id)
                .orElseThrow(() -> new RouteNotFoundException(id));
    }

    private Branch findBranchById(UUID id) {
        return branchRepository.findById(id)
                .orElseThrow(() -> new BranchNotFoundException(id));
    }

    private User findUserById(UUID id) {
        return userRepository.findById(id)
                .orElseThrow(() -> new UserNotFoundException(id));
    }
}
