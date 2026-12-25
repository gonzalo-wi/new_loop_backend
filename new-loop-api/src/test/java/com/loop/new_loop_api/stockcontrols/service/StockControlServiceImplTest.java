package com.loop.new_loop_api.stockcontrols.service;

import com.loop.new_loop_api.audit.service.iService.AuditService;
import com.loop.new_loop_api.branches.entity.Branch;
import com.loop.new_loop_api.branches.repository.BranchRepository;
import com.loop.new_loop_api.common.entity.Business;
import com.loop.new_loop_api.products.entity.Product;
import com.loop.new_loop_api.stockcontrols.exception.EmptyCoffeeControlException;
import com.loop.new_loop_api.common.security.AuthenticatedUser;
import com.loop.new_loop_api.common.security.CurrentUserProvider;
import com.loop.new_loop_api.integrations.aguas.metrics.AguasControlMetrics;
import com.loop.new_loop_api.performance.service.OperationEventRecorder;
import com.loop.new_loop_api.products.repository.ProductRepository;
import com.loop.new_loop_api.routes.entity.Route;
import com.loop.new_loop_api.routes.repository.RouteRepository;
import com.loop.new_loop_api.stockcontrols.dto.CorrectStockControlRequest;
import com.loop.new_loop_api.stockcontrols.dto.CreateStockControlRequest;
import com.loop.new_loop_api.stockcontrols.dto.CreateStockControlItemRequest;
import com.loop.new_loop_api.stockcontrols.dto.PendingArrivalResponse;
import com.loop.new_loop_api.stockcontrols.dto.RejectStockControlRequest;
import com.loop.new_loop_api.stockcontrols.dto.StockControlResponse;
import com.loop.new_loop_api.stockcontrols.dto.UpdateStockControlRequest;
import com.loop.new_loop_api.stockcontrols.entity.ControlStatus;
import com.loop.new_loop_api.stockcontrols.entity.ControlType;
import com.loop.new_loop_api.stockcontrols.entity.StockControl;
import com.loop.new_loop_api.stockcontrols.entity.StockControlItem;
import com.loop.new_loop_api.stockcontrols.entity.StockControlListOrder;
import com.loop.new_loop_api.stockcontrols.event.StockControlCorrectedEvent;
import com.loop.new_loop_api.stockcontrols.event.StockControlReadyToSendEvent;
import com.loop.new_loop_api.stockcontrols.exception.ControlEditNotAllowedException;
import com.loop.new_loop_api.stockcontrols.exception.DuplicateControlException;
import com.loop.new_loop_api.stockcontrols.exception.CorrectionNotAllowedException;
import com.loop.new_loop_api.stockcontrols.exception.InvalidControlStatusException;
import com.loop.new_loop_api.stockcontrols.exception.RemitoBatchNotAvailableException;
import com.loop.new_loop_api.stockcontrols.exception.RemitoNotAvailableException;
import com.loop.new_loop_api.stockcontrols.exception.StockControlNotCorrectableException;
import com.loop.new_loop_api.stockcontrols.exception.StockControlNotFoundException;
import com.loop.new_loop_api.stockcontrols.exception.StockControlNotModifiableException;
import com.loop.new_loop_api.stockcontrols.mapper.StockControlMapper;
import com.loop.new_loop_api.stockcontrols.pdf.RemitoPdfGenerator;
import com.loop.new_loop_api.holidays.service.iService.HolidayService;
import com.loop.new_loop_api.stockcontrols.repository.StockControlRepository;
import com.loop.new_loop_api.stockcontrols.repository.StockControlSpecification;
import com.loop.new_loop_api.users.entity.Role;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StockControlServiceImplTest {

    @Mock private StockControlRepository stockControlRepository;
    @Mock private StockControlMapper     stockControlMapper;
    @Mock private BranchRepository       branchRepository;
    @Mock private RouteRepository        routeRepository;
    @Mock private ProductRepository      productRepository;
    @Mock private AuditService           auditService;
    @Mock private ApplicationEventPublisher eventPublisher;
    @Mock private RemitoPdfGenerator     remitoPdfGenerator;
    @Mock private CurrentUserProvider    currentUserProvider;
    @Mock private AguasControlMetrics    aguasControlMetrics;
    @Mock private OperationEventRecorder operationEventRecorder;
    @Mock private HolidayService         holidayService;

    private StockControlServiceImpl stockControlService;

    private UUID controlId;
    private StockControl control;

    @BeforeEach
    void setUp() {
        stockControlService = new StockControlServiceImpl(
                stockControlRepository, stockControlMapper, branchRepository, routeRepository,
                productRepository, auditService, eventPublisher, remitoPdfGenerator, currentUserProvider,
                aguasControlMetrics, operationEventRecorder, holidayService);

        controlId = UUID.randomUUID();
        control = entryControl(ControlStatus.SENT_TO_AGUAS);
    }

    private StockControl entryControl(ControlStatus status) {
        return StockControl.builder()
                .id(controlId)
                .type(ControlType.ENTRY)
                .status(status)
                .branch(Branch.builder().id(UUID.randomUUID()).name("Branch 1").build())
                .route(Route.builder().id(UUID.randomUUID()).code("R1").build())
                .controlDate(java.time.LocalDate.now())
                .truckOrdered(true)
                .observations("old obs")
                .build();
    }

    private AuthenticatedUser supervisor() {
        return new AuthenticatedUser(UUID.randomUUID(), "supervisor1", "Super Visor", Role.SUPERVISOR, UUID.randomUUID());
    }

    private AuthenticatedUser nonSupervisor(Role role) {
        return new AuthenticatedUser(UUID.randomUUID(), "user1", "Some User", role, UUID.randomUUID());
    }

    private CorrectStockControlRequest correctionRequest() {
        var request = new CorrectStockControlRequest();
        request.setReason("Cantidad mal cargada por el chofer");
        request.setObservations("new obs");
        request.setTruckOrdered(false);

        var item = new CreateStockControlItemRequest();
        item.setProductId(UUID.randomUUID());
        item.setTotalQuantity(10);
        item.setFullQuantity(8);
        item.setExchangeQuantity(2);
        request.setItems(List.of(item));
        return request;
    }

    // 1. Rejects when the current user is neither SUPERVISOR nor ADMIN
    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"SUPERVISOR", "ADMIN"}, mode = EnumSource.Mode.EXCLUDE)
    void should_throwCorrectionNotAllowedException_when_userIsNotSupervisorOrAdmin(Role role) {
        when(currentUserProvider.current()).thenReturn(Optional.of(nonSupervisor(role)));

        assertThatThrownBy(() -> stockControlService.correctControl(controlId, correctionRequest()))
                .isInstanceOf(CorrectionNotAllowedException.class);

        verify(stockControlRepository, never()).save(any());
        verify(auditService, never()).register(any(), any(), any(), any(), any(), any());
        verify(eventPublisher, never()).publishEvent(any());
        verifyNoInteractions(operationEventRecorder);
        verify(aguasControlMetrics, never()).recordCorrected();
    }

    @Test
    void should_throwCorrectionNotAllowedException_when_noAuthenticatedUser() {
        when(currentUserProvider.current()).thenReturn(Optional.empty());

        assertThatThrownBy(() -> stockControlService.correctControl(controlId, correctionRequest()))
                .isInstanceOf(CorrectionNotAllowedException.class);

        verify(stockControlRepository, never()).save(any());
    }

    // 2. Rejects when the control is not ENTRY
    @Test
    void should_throwStockControlNotCorrectableException_when_controlIsNotEntry() {
        var exitControl = entryControl(ControlStatus.SENT_TO_AGUAS);
        exitControl.setType(ControlType.EXIT);
        when(stockControlRepository.findById(controlId)).thenReturn(Optional.of(exitControl));
        when(currentUserProvider.current()).thenReturn(Optional.of(supervisor()));

        assertThatThrownBy(() -> stockControlService.correctControl(controlId, correctionRequest()))
                .isInstanceOf(StockControlNotCorrectableException.class);

        verify(stockControlRepository, never()).save(any());
        verify(eventPublisher, never()).publishEvent(any());
    }

    // 3. Rejects when the status is not correctable (e.g. CONTROLLED)
    @ParameterizedTest
    @EnumSource(value = ControlStatus.class, names = {"SENT_TO_AGUAS", "AGUAS_ERROR"}, mode = EnumSource.Mode.EXCLUDE)
    void should_throwStockControlNotCorrectableException_when_statusIsNotCorrectable(ControlStatus status) {
        var nonCorrectableControl = entryControl(status);
        when(stockControlRepository.findById(controlId)).thenReturn(Optional.of(nonCorrectableControl));
        when(currentUserProvider.current()).thenReturn(Optional.of(supervisor()));

        assertThatThrownBy(() -> stockControlService.correctControl(controlId, correctionRequest()))
                .isInstanceOf(StockControlNotCorrectableException.class);

        verify(stockControlRepository, never()).save(any());
        verify(eventPublisher, never()).publishEvent(any());
    }

    @Test
    void should_throwStockControlNotFoundException_when_controlDoesNotExist() {
        when(currentUserProvider.current()).thenReturn(Optional.of(supervisor()));
        when(stockControlRepository.findById(controlId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> stockControlService.correctControl(controlId, correctionRequest()))
                .isInstanceOf(StockControlNotFoundException.class);
    }

    // 4. Happy path from SENT_TO_AGUAS
    @Test
    void should_correctControlAndPublishEvent_when_supervisorCorrectsControlSentToAguas() {
        assertHappyPath(entryControl(ControlStatus.SENT_TO_AGUAS));
    }

    // 4b. Happy path from AGUAS_ERROR
    @Test
    void should_correctControlAndPublishEvent_when_supervisorCorrectsControlInAguasError() {
        assertHappyPath(entryControl(ControlStatus.AGUAS_ERROR));
    }

    // 4c. Admins can correct too
    @Test
    void should_correctControlAndPublishEvent_when_adminCorrectsControlSentToAguas() {
        assertHappyPath(entryControl(ControlStatus.SENT_TO_AGUAS), nonSupervisor(Role.ADMIN));
    }

    private void assertHappyPath(StockControl existingControl) {
        assertHappyPath(existingControl, supervisor());
    }

    private void assertHappyPath(StockControl existingControl, AuthenticatedUser user) {
        var request = correctionRequest();
        var oldValueResponse = StockControlResponse.builder().id(controlId).observations("old obs").build();
        var newValueResponse = StockControlResponse.builder().id(controlId).observations("new obs").build();
        var newItem = StockControlItem.builder().id(UUID.randomUUID()).build();

        when(stockControlRepository.findById(controlId)).thenReturn(Optional.of(existingControl));
        when(currentUserProvider.current()).thenReturn(Optional.of(user));
        when(stockControlMapper.toResponse(existingControl)).thenReturn(oldValueResponse, newValueResponse);
        when(productRepository.findById(any())).thenReturn(Optional.of(
                com.loop.new_loop_api.products.entity.Product.builder()
                        .id(request.getItems().get(0).getProductId())
                        .code("P1")
                        .active(true)
                        .build()));
        when(productRepository.findByActiveTrueAndBusiness(Business.WATER)).thenReturn(List.of());
        when(stockControlMapper.toItem(eq(request.getItems().get(0)), any(), eq(existingControl))).thenReturn(newItem);
        when(stockControlRepository.saveAndFlush(existingControl)).thenReturn(existingControl);
        when(stockControlRepository.save(existingControl)).thenReturn(existingControl);

        var result = stockControlService.correctControl(controlId, request);

        assertThat(result).isEqualTo(newValueResponse);
        assertThat(existingControl.getObservations()).isEqualTo("new obs");
        assertThat(existingControl.getTruckOrdered()).isFalse();
        assertThat(existingControl.getItems()).containsExactly(newItem);

        verify(auditService).register(
                eq("CORRECT_STOCK_CONTROL"), eq("StockControl"), eq(controlId),
                eq(oldValueResponse), eq(newValueResponse), eq(request.getReason()));

        var eventCaptor = ArgumentCaptor.forClass(StockControlCorrectedEvent.class);
        verify(eventPublisher).publishEvent(eventCaptor.capture());
        assertThat(eventCaptor.getValue()).isEqualTo(new StockControlCorrectedEvent(controlId, Business.WATER));

        verify(stockControlRepository, times(1)).save(existingControl);
        verify(aguasControlMetrics, times(1)).recordCorrected();
        verify(operationEventRecorder).controlCorrected(existingControl, request.getReason());
    }

    // 5. Driver rejection of an ENTRY waiting for the driver's check
    private RejectStockControlRequest rejectRequest() {
        var request = new RejectStockControlRequest();
        request.setReason("Faltan 2 bidones de 20L");
        return request;
    }

    @Test
    void should_markControlRejectedAndAudit_when_driverRejectsPendingControl() {
        var pending  = entryControl(ControlStatus.PENDING_DRIVER_APPROVAL);
        var response = StockControlResponse.builder().id(controlId).status(ControlStatus.REJECTED_BY_DRIVER).build();
        when(stockControlRepository.findByIdForUpdate(controlId)).thenReturn(Optional.of(pending));
        when(stockControlRepository.save(pending)).thenReturn(pending);
        when(stockControlMapper.toResponse(pending)).thenReturn(response);

        var result = stockControlService.rejectControl(controlId, rejectRequest());

        assertThat(result).isEqualTo(response);
        assertThat(pending.getStatus()).isEqualTo(ControlStatus.REJECTED_BY_DRIVER);
        assertThat(pending.getDriverRejectionReason()).isEqualTo("Faltan 2 bidones de 20L");
        assertThat(pending.getApprovedAt()).isNull();
        verify(auditService).register(
                eq("REJECT_STOCK_CONTROL"), eq("StockControl"), eq(controlId),
                eq(null), eq(response), eq("Faltan 2 bidones de 20L"));
        verify(eventPublisher, never()).publishEvent(any());
        verify(operationEventRecorder).controlRejected(pending);
    }

    @ParameterizedTest
    @EnumSource(value = ControlStatus.class, names = {"PENDING_DRIVER_APPROVAL"}, mode = EnumSource.Mode.EXCLUDE)
    void should_throwInvalidControlStatusException_when_rejectingControlNotPendingDriverApproval(ControlStatus status) {
        var notPending = entryControl(status);
        when(stockControlRepository.findByIdForUpdate(controlId)).thenReturn(Optional.of(notPending));

        assertThatThrownBy(() -> stockControlService.rejectControl(controlId, rejectRequest()))
                .isInstanceOf(InvalidControlStatusException.class);

        assertThat(notPending.getStatus()).isEqualTo(status);
        verifyNoInteractions(operationEventRecorder);
        verify(stockControlRepository, never()).save(any());
        verify(auditService, never()).register(any(), any(), any(), any(), any(), any());
        verify(eventPublisher, never()).publishEvent(any());
        verifyNoInteractions(operationEventRecorder);
    }

    @Test
    void should_storeTrimmedReason_when_driverRejectsWithSurroundingSpaces() {
        var pending = entryControl(ControlStatus.PENDING_DRIVER_APPROVAL);
        when(stockControlRepository.findByIdForUpdate(controlId)).thenReturn(Optional.of(pending));
        when(stockControlRepository.save(pending)).thenReturn(pending);
        var request = new RejectStockControlRequest();
        request.setReason("  Faltan bidones  ");

        stockControlService.rejectControl(controlId, request);

        assertThat(pending.getDriverRejectionReason()).isEqualTo("Faltan bidones");
    }

    @Test
    void should_throwStockControlNotFoundException_when_rejectingMissingControl() {
        when(stockControlRepository.findByIdForUpdate(controlId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> stockControlService.rejectControl(controlId, rejectRequest()))
                .isInstanceOf(StockControlNotFoundException.class);
    }

    // 6. Controller edits before the driver's check
    private StockControl stubUpdatableControl(ControlStatus status) {
        return stubUpdatableControl(status, Role.CONTROLADOR);
    }

    private StockControl stubUpdatableControl(ControlStatus status, Role editorRole) {
        when(currentUserProvider.current()).thenReturn(Optional.of(nonSupervisor(editorRole)));
        var existing = entryControl(status);
        when(stockControlRepository.findByIdForUpdate(controlId)).thenReturn(Optional.of(existing));
        lenient().when(stockControlRepository.saveAndFlush(existing)).thenReturn(existing);
        when(stockControlMapper.toResponse(existing)).thenReturn(StockControlResponse.builder().id(controlId).build());
        return existing;
    }

    @Test
    void should_sendControlBackToDriver_when_controllerUpdatesRejectedControl() {
        var rejected = stubUpdatableControl(ControlStatus.REJECTED_BY_DRIVER);
        rejected.setDriverRejectionReason("Faltan 2 bidones de 20L");

        stockControlService.updateControl(controlId, new UpdateStockControlRequest());

        assertThat(rejected.getStatus()).isEqualTo(ControlStatus.PENDING_DRIVER_APPROVAL);
        assertThat(rejected.getDriverRejectionReason()).isNull();
        assertThat(rejected.getConfirmedAt()).isNotNull();
        verify(auditService).register(eq("UPDATE_STOCK_CONTROL"), eq("StockControl"), eq(controlId), any(), any());
        verify(eventPublisher, never()).publishEvent(any());
        verify(operationEventRecorder).controlEdited(rejected, true);
    }

    @Test
    void should_keepControlPendingWithoutSendingToAguas_when_controllerUpdatesPendingControl() {
        var pending = stubUpdatableControl(ControlStatus.PENDING_DRIVER_APPROVAL);

        stockControlService.updateControl(controlId, new UpdateStockControlRequest());

        assertThat(pending.getStatus()).isEqualTo(ControlStatus.PENDING_DRIVER_APPROVAL);
        verify(eventPublisher, never()).publishEvent(any());
        verify(operationEventRecorder).controlEdited(pending, false);
    }

    @Test
    void should_keepStatusControlled_when_controllerUpdatesControlledControl() {
        var controlled = stubUpdatableControl(ControlStatus.CONTROLLED);

        stockControlService.updateControl(controlId, new UpdateStockControlRequest());

        assertThat(controlled.getStatus()).isEqualTo(ControlStatus.CONTROLLED);
        assertThat(controlled.getConfirmedAt()).isNull();
    }

    @ParameterizedTest
    @EnumSource(value = ControlStatus.class,
            names = {"CONTROLLED", "PENDING_DRIVER_APPROVAL", "REJECTED_BY_DRIVER"}, mode = EnumSource.Mode.EXCLUDE)
    void should_throwStockControlNotModifiableException_when_updatingControlPastDriverCheck(ControlStatus status) {
        when(currentUserProvider.current()).thenReturn(Optional.of(nonSupervisor(Role.CONTROLADOR)));
        when(stockControlRepository.findByIdForUpdate(controlId)).thenReturn(Optional.of(entryControl(status)));

        assertThatThrownBy(() -> stockControlService.updateControl(controlId, new UpdateStockControlRequest()))
                .isInstanceOf(StockControlNotModifiableException.class);

        verify(stockControlRepository, never()).saveAndFlush(any());
        verifyNoInteractions(operationEventRecorder);
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"SUPERVISOR", "ADMIN"})
    void should_sendControlBackToDriver_when_supervisorOrAdminUpdatesRejectedControl(Role role) {
        var rejected = stubUpdatableControl(ControlStatus.REJECTED_BY_DRIVER, role);

        stockControlService.updateControl(controlId, new UpdateStockControlRequest());

        assertThat(rejected.getStatus()).isEqualTo(ControlStatus.PENDING_DRIVER_APPROVAL);
        verify(operationEventRecorder).controlEdited(rejected, true);
    }

    // The driver checks the control; letting them edit it would let them approve their own numbers.
    @ParameterizedTest
    @EnumSource(value = ControlStatus.class,
            names = {"CONTROLLED", "PENDING_DRIVER_APPROVAL", "REJECTED_BY_DRIVER"})
    void should_throwControlEditNotAllowedException_when_driverUpdatesControl(ControlStatus status) {
        when(currentUserProvider.current()).thenReturn(Optional.of(nonSupervisor(Role.REPARTIDOR)));

        assertThatThrownBy(() -> stockControlService.updateControl(controlId, new UpdateStockControlRequest()))
                .isInstanceOf(ControlEditNotAllowedException.class);

        verify(stockControlRepository, never()).findByIdForUpdate(any());
        verify(stockControlRepository, never()).saveAndFlush(any());
        verify(auditService, never()).register(any(), any(), any(), any(), any());
    }

    @Test
    void should_throwControlEditNotAllowedException_when_noAuthenticatedUserUpdatesControl() {
        when(currentUserProvider.current()).thenReturn(Optional.empty());

        assertThatThrownBy(() -> stockControlService.updateControl(controlId, new UpdateStockControlRequest()))
                .isInstanceOf(ControlEditNotAllowedException.class);

        verify(stockControlRepository, never()).saveAndFlush(any());
    }

    // 7. Driver approval, locked against a concurrent edit by the controller
    @Test
    void should_acceptControlAndSendToAguas_when_driverApprovesPendingControl() {
        var pending = entryControl(ControlStatus.PENDING_DRIVER_APPROVAL);
        when(stockControlRepository.findByIdForUpdate(controlId)).thenReturn(Optional.of(pending));
        when(stockControlRepository.save(pending)).thenReturn(pending);

        stockControlService.approveControl(controlId);

        assertThat(pending.getStatus()).isEqualTo(ControlStatus.ACCEPTED_BY_DRIVER);
        assertThat(pending.getApprovedAt()).isNotNull();
        var eventCaptor = ArgumentCaptor.forClass(StockControlReadyToSendEvent.class);
        verify(eventPublisher).publishEvent(eventCaptor.capture());
        assertThat(eventCaptor.getValue()).isEqualTo(new StockControlReadyToSendEvent(controlId, Business.WATER));
        verify(operationEventRecorder).controlApproved(pending);
    }

    @ParameterizedTest
    @EnumSource(value = ControlStatus.class, names = {"PENDING_DRIVER_APPROVAL"}, mode = EnumSource.Mode.EXCLUDE)
    void should_throwInvalidControlStatusException_when_approvingControlNotPendingDriverApproval(ControlStatus status) {
        when(stockControlRepository.findByIdForUpdate(controlId)).thenReturn(Optional.of(entryControl(status)));

        assertThatThrownBy(() -> stockControlService.approveControl(controlId))
                .isInstanceOf(InvalidControlStatusException.class);

        verify(stockControlRepository, never()).save(any());
        verify(eventPublisher, never()).publishEvent(any());
        verifyNoInteractions(operationEventRecorder);
    }

    // 7b. Creation records the submitted control for operational metrics
    private CreateStockControlRequest createRequest(StockControl control) {
        var request = new CreateStockControlRequest();
        request.setType(control.getType());
        request.setBranchId(control.getBranch().getId());
        request.setRouteId(control.getRoute().getId());
        request.setControlDate(control.getControlDate());
        request.setItems(List.of());
        return request;
    }

    private void stubCreationLookups(StockControl control, boolean duplicate) {
        when(branchRepository.findById(control.getBranch().getId())).thenReturn(Optional.of(control.getBranch()));
        when(routeRepository.findById(control.getRoute().getId())).thenReturn(Optional.of(control.getRoute()));
        when(stockControlRepository.existsByTypeAndRouteIdAndControlDateAndStatusNot(
                control.getType(), control.getRoute().getId(), control.getControlDate(), ControlStatus.CANCELLED))
                .thenReturn(duplicate);
    }

    @Test
    void should_recordSubmittedControl_when_controlIsCreated() {
        var created = entryControl(ControlStatus.CONTROLLED);
        var request = createRequest(created);
        stubCreationLookups(created, false);
        when(stockControlMapper.toEntity(eq(request), any(), any(), any())).thenReturn(created);
        when(productRepository.findByActiveTrueAndBusiness(Business.WATER)).thenReturn(List.of(water));
        when(stockControlRepository.saveAndFlush(created)).thenReturn(created);

        stockControlService.createControl(request);

        verify(operationEventRecorder).controlSubmitted(created);
    }

    @Test
    void should_notRecordAnything_when_creationIsADuplicate() {
        var duplicate = entryControl(ControlStatus.CONTROLLED);
        stubCreationLookups(duplicate, true);

        assertThatThrownBy(() -> stockControlService.createControl(createRequest(duplicate)))
                .isInstanceOf(DuplicateControlException.class);

        verifyNoInteractions(operationEventRecorder);
    }

    // 8. History: a controller only lists the controls they created
    @Test
    void should_listOnlyOwnControls_when_controllerAsksForAnotherControllersControls() {
        var controller = nonSupervisor(Role.CONTROLADOR);
        assertListedControllerId(controller, UUID.randomUUID(), controller.id());
    }

    @Test
    void should_listOnlyOwnControls_when_controllerAsksWithoutControllerFilter() {
        var controller = nonSupervisor(Role.CONTROLADOR);
        assertListedControllerId(controller, null, controller.id());
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"SUPERVISOR", "ADMIN", "REPARTIDOR"})
    void should_keepRequestedControllerFilter_when_userIsNotController(Role role) {
        assertListedControllerId(nonSupervisor(role), null, null);
    }

    private void assertListedControllerId(AuthenticatedUser user, UUID requested, UUID expected) {
        when(currentUserProvider.current()).thenReturn(Optional.of(user));
        when(stockControlRepository.findAll(org.mockito.ArgumentMatchers.<Specification<StockControl>>any(), any(Pageable.class))).thenReturn(Page.empty());

        try (var specs = mockStatic(StockControlSpecification.class)) {
            stockControlService.getAllControls(null, null, null, requested, null, null, null, null, null, StockControlListOrder.CREATED, Pageable.unpaged());

            specs.verify(() -> StockControlSpecification.withFilters(
                    isNull(), isNull(), isNull(), expected == null ? isNull() : eq(expected),
                    any(), isNull(), isNull(), isNull(), isNull()));
        }
    }

    // 8b. Viewers: read-only, limited to their own branch
    @Test
    void should_forceViewerBranch_when_listingControls() {
        var viewer = nonSupervisor(Role.VISUALIZADOR);
        when(currentUserProvider.current()).thenReturn(Optional.of(viewer));
        when(stockControlRepository.findAll(org.mockito.ArgumentMatchers.<Specification<StockControl>>any(), any(Pageable.class))).thenReturn(Page.empty());

        try (var specs = mockStatic(StockControlSpecification.class)) {
            stockControlService.getAllControls(null, null, null, null, UUID.randomUUID(), null, null, null, null, StockControlListOrder.CREATED, Pageable.unpaged());

            specs.verify(() -> StockControlSpecification.withFilters(
                    isNull(), isNull(), isNull(), isNull(), eq(viewer.branchId()),
                    isNull(), isNull(), isNull(), isNull()));
        }
    }

    @Test
    void should_returnControl_when_viewerReadsAControlOfTheirBranch() {
        var viewer = nonSupervisor(Role.VISUALIZADOR);
        control.getBranch().setId(viewer.branchId());
        var response = StockControlResponse.builder().id(controlId).build();
        when(currentUserProvider.current()).thenReturn(Optional.of(viewer));
        when(stockControlRepository.findById(controlId)).thenReturn(Optional.of(control));
        when(stockControlMapper.toResponse(control)).thenReturn(response);

        assertThat(stockControlService.getControlById(controlId)).isSameAs(response);
    }

    @Test
    void should_answerNotFound_when_viewerReadsAControlOfAnotherBranch() {
        when(currentUserProvider.current()).thenReturn(Optional.of(nonSupervisor(Role.VISUALIZADOR)));
        when(stockControlRepository.findById(controlId)).thenReturn(Optional.of(control));

        assertThatThrownBy(() -> stockControlService.getControlById(controlId))
                .isInstanceOf(StockControlNotFoundException.class);
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"CONTROLADOR", "SUPERVISOR", "ADMIN", "REPARTIDOR"})
    void should_keepReturningAnyControl_when_userIsNotReadOnly(Role role) {
        var response = StockControlResponse.builder().id(controlId).build();
        when(currentUserProvider.current()).thenReturn(Optional.of(nonSupervisor(role)));
        when(stockControlRepository.findById(controlId)).thenReturn(Optional.of(control));
        when(stockControlMapper.toResponse(control)).thenReturn(response);

        assertThat(stockControlService.getControlById(controlId)).isSameAs(response);
    }

    // 9. Remito printed mark: operators share one panel session and need to know what was printed
    @Test
    void should_markRemitoPrinted_when_exitControlHasRemito() {
        var exit = exitControlWithRemito();
        var response = StockControlResponse.builder().id(controlId).remitoPrinted(true).build();
        when(stockControlRepository.findById(controlId)).thenReturn(Optional.of(exit));
        when(stockControlRepository.save(exit)).thenReturn(exit);
        when(stockControlMapper.toResponse(exit)).thenReturn(response);

        var result = stockControlService.markRemitoPrinted(controlId);

        assertThat(result).isEqualTo(response);
        assertThat(exit.getRemitoPrinted()).isTrue();
        verify(stockControlRepository).save(exit);
    }

    @Test
    void should_throwRemitoNotAvailableException_when_markingEntryControlPrinted() {
        when(stockControlRepository.findById(controlId)).thenReturn(Optional.of(entryControl(ControlStatus.SENT_TO_AGUAS)));

        assertThatThrownBy(() -> stockControlService.markRemitoPrinted(controlId))
                .isInstanceOf(RemitoNotAvailableException.class);

        verify(stockControlRepository, never()).save(any());
    }

    @Test
    void should_throwRemitoNotAvailableException_when_markingExitNotConfirmedWithAguas() {
        var exit = entryControl(ControlStatus.CONTROLLED);
        exit.setType(ControlType.EXIT);
        when(stockControlRepository.findById(controlId)).thenReturn(Optional.of(exit));

        assertThatThrownBy(() -> stockControlService.markRemitoPrinted(controlId))
                .isInstanceOf(RemitoNotAvailableException.class);

        verify(stockControlRepository, never()).save(any());
    }

    @Test
    void should_throwStockControlNotFoundException_when_markingUnknownControlPrinted() {
        when(stockControlRepository.findById(controlId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> stockControlService.markRemitoPrinted(controlId))
                .isInstanceOf(StockControlNotFoundException.class);
    }

    // 10. Holiday remito (spec 005): the calendar is read when the remito is rendered
    @Test
    void should_renderHolidayRemito_when_controlDateIsAHoliday() {
        var exit = exitControlWithRemito();
        var date = exit.getControlDate();
        when(stockControlRepository.findById(controlId)).thenReturn(Optional.of(exit));
        when(holidayService.holidaysAmong(List.of(date))).thenReturn(java.util.Set.of(date));

        stockControlService.generateRemitoPdf(controlId);

        verify(remitoPdfGenerator).generate(exit, true);
    }

    @Test
    void should_renderNormalRemito_when_controlDateIsNotAHoliday() {
        var exit = exitControlWithRemito();
        when(stockControlRepository.findById(controlId)).thenReturn(Optional.of(exit));
        when(holidayService.holidaysAmong(any())).thenReturn(java.util.Set.of());

        stockControlService.generateRemitoPdf(controlId);

        verify(remitoPdfGenerator).generate(exit, false);
    }

    @Test
    void should_lookUpTheHolidayForTheDriverRemitoToo() {
        var exit = exitControlWithRemito();
        var date = exit.getControlDate();
        var routeId = exit.getRoute().getId();
        when(stockControlRepository.findByTypeAndRouteIdAndControlDateAndStatusNot(
                ControlType.EXIT, routeId, date, ControlStatus.CANCELLED)).thenReturn(Optional.of(exit));
        when(holidayService.holidaysAmong(List.of(date))).thenReturn(java.util.Set.of(date));

        stockControlService.generateRemitoPdfByRouteAndDate(routeId, date);

        verify(remitoPdfGenerator).generate(exit, true);
    }

    // 11. Batch printing (spec 005)
    @Test
    void should_renderBatchInRequestOrder_withEachRemitoOwnLayout() {
        var first  = exitWithRemito("11", java.time.LocalDate.of(2026, 11, 23));
        var second = exitWithRemito("22", java.time.LocalDate.of(2026, 11, 24));
        when(stockControlRepository.findAllById(any())).thenReturn(List.of(second, first));
        when(holidayService.holidaysAmong(any())).thenReturn(java.util.Set.of(java.time.LocalDate.of(2026, 11, 23)));

        stockControlService.generateRemitosPdf(List.of(first.getId(), second.getId()));

        verify(remitoPdfGenerator).generate(List.of(
                new RemitoPdfGenerator.RemitoPage(first, true),
                new RemitoPdfGenerator.RemitoPage(second, false)));
    }

    @Test
    void should_failWholeBatch_listingEveryUnavailableRoute() {
        var ok      = exitWithRemito("11", java.time.LocalDate.now());
        var pending = exitWithRemito("22", java.time.LocalDate.now());
        pending.setAguasNroRemito(null);
        var missing = UUID.randomUUID();
        when(stockControlRepository.findAllById(any())).thenReturn(List.of(ok, pending));

        assertThatThrownBy(() -> stockControlService.generateRemitosPdf(List.of(ok.getId(), pending.getId(), missing)))
                .isInstanceOf(RemitoBatchNotAvailableException.class)
                .hasMessageContaining("route 22: the control has no remito number yet")
                .hasMessageContaining("control " + missing + ": not found")
                .hasMessageNotContaining("route 11");
        verifyNoInteractions(remitoPdfGenerator);
    }

    @Test
    void should_markEveryRemitoOfTheBatchPrinted() {
        var first  = exitWithRemito("11", java.time.LocalDate.now());
        var second = exitWithRemito("22", java.time.LocalDate.now());
        when(stockControlRepository.findAllById(any())).thenReturn(List.of(first, second));
        when(stockControlRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));

        stockControlService.markRemitosPrinted(List.of(first.getId(), second.getId()));

        assertThat(first.getRemitoPrinted()).isTrue();
        assertThat(second.getRemitoPrinted()).isTrue();
    }

    @Test
    void should_markNothingPrinted_when_anyRemitoOfTheBatchIsUnavailable() {
        var ok    = exitWithRemito("11", java.time.LocalDate.now());
        var entry = exitWithRemito("22", java.time.LocalDate.now());
        entry.setType(ControlType.ENTRY);
        when(stockControlRepository.findAllById(any())).thenReturn(List.of(ok, entry));

        assertThatThrownBy(() -> stockControlService.markRemitosPrinted(List.of(ok.getId(), entry.getId())))
                .isInstanceOf(RemitoBatchNotAvailableException.class);

        assertThat(ok.getRemitoPrinted()).isNotEqualTo(true);
        verify(stockControlRepository, never()).saveAll(any());
    }

    // 10. Viewers print the remitos of their own branch only
    @Test
    void should_renderRemito_when_viewerAsksForAnExitOfTheirBranch() {
        var viewer = nonSupervisor(Role.VISUALIZADOR);
        var exit = exitControlWithRemito();
        exit.getBranch().setId(viewer.branchId());
        when(currentUserProvider.current()).thenReturn(Optional.of(viewer));
        when(stockControlRepository.findById(controlId)).thenReturn(Optional.of(exit));
        when(remitoPdfGenerator.generate(exit, false)).thenReturn(new byte[] {1});

        assertThat(stockControlService.generateRemitoPdf(controlId)).containsExactly(1);
    }

    @Test
    void should_answerNotFound_when_viewerAsksForTheRemitoOfAnotherBranch() {
        when(currentUserProvider.current()).thenReturn(Optional.of(nonSupervisor(Role.VISUALIZADOR)));
        when(stockControlRepository.findById(controlId)).thenReturn(Optional.of(exitControlWithRemito()));

        assertThatThrownBy(() -> stockControlService.generateRemitoPdf(controlId))
                .isInstanceOf(StockControlNotFoundException.class);
        verifyNoInteractions(remitoPdfGenerator);
    }

    @Test
    void should_notMarkPrinted_when_viewerMarksTheRemitoOfAnotherBranch() {
        var exit = exitControlWithRemito();
        when(currentUserProvider.current()).thenReturn(Optional.of(nonSupervisor(Role.VISUALIZADOR)));
        when(stockControlRepository.findById(controlId)).thenReturn(Optional.of(exit));

        assertThatThrownBy(() -> stockControlService.markRemitoPrinted(controlId))
                .isInstanceOf(StockControlNotFoundException.class);
        assertThat(exit.getRemitoPrinted()).isNotEqualTo(true);
        verify(stockControlRepository, never()).save(any());
    }

    @Test
    void should_failBatch_when_viewerIncludesARemitoOfAnotherBranch() {
        var viewer = nonSupervisor(Role.VISUALIZADOR);
        var own   = exitWithRemito("11", java.time.LocalDate.now());
        var other = exitWithRemito("22", java.time.LocalDate.now());
        own.getBranch().setId(viewer.branchId());
        when(currentUserProvider.current()).thenReturn(Optional.of(viewer));
        when(stockControlRepository.findAllById(any())).thenReturn(List.of(own, other));

        assertThatThrownBy(() -> stockControlService.markRemitosPrinted(List.of(own.getId(), other.getId())))
                .isInstanceOf(RemitoBatchNotAvailableException.class)
                .hasMessageContaining("control " + other.getId() + ": not found")
                .hasMessageNotContaining("route 22");
        assertThat(own.getRemitoPrinted()).isNotEqualTo(true);
        verify(stockControlRepository, never()).saveAll(any());
    }

    // 9. Pending arrivals: by branch and route number; which routes are pending does not change
    @Test
    void should_listPendingRoutesInBranchAndRouteOrder() {
        var date    = java.time.LocalDate.of(2026, 12, 24);
        var laPlata = pendingExit("La Plata", "Rto 1");
        var ten     = pendingExit("Ciudadela", "Rto 10");
        var two     = pendingExit("Ciudadela", "Rto 2");
        var arrived = pendingExit("Ciudadela", "Rto 1");
        when(stockControlRepository.findControlsForDate(ControlType.EXIT, date, ControlStatus.CANCELLED, null))
                .thenReturn(List.of(laPlata, ten, arrived, two));
        when(stockControlRepository.findRouteIdsForDate(ControlType.ENTRY, date, ControlStatus.CANCELLED))
                .thenReturn(java.util.Set.of(arrived.getRoute().getId()));
        when(stockControlMapper.toPendingArrival(any())).thenAnswer(invocation -> {
            StockControl exit = invocation.getArgument(0);
            return PendingArrivalResponse.builder().routeCode(exit.getRoute().getCode()).build();
        });

        var summary = stockControlService.getPendingArrivals(date, null);

        assertThat(summary.getPendingRoutes()).extracting(PendingArrivalResponse::getRouteCode)
                .containsExactly("Rto 2", "Rto 10", "Rto 1");
        assertThat(summary.getTotalExpected()).isEqualTo(4);
        assertThat(summary.getPending()).isEqualTo(3);
        assertThat(summary.getArrived()).isEqualTo(1);
    }

    private StockControl pendingExit(String branchName, String routeCode) {
        return StockControl.builder()
                .id(UUID.randomUUID())
                .type(ControlType.EXIT)
                .branch(Branch.builder().id(UUID.randomUUID()).name(branchName).build())
                .route(Route.builder().id(UUID.randomUUID()).code(routeCode).build())
                .build();
    }

    // 10. Control list order
    @Test
    void should_passTheClientPageableUntouched_when_orderIsCreated() {
        var pageable = PageRequest.of(2, 30, Sort.by("controlDate"));

        assertThat(listedPageable(StockControlListOrder.CREATED, pageable)).isEqualTo(pageable);
    }

    @Test
    void should_dropTheClientSortAndKeepPageAndSize_when_orderIsRoute() {
        var pageable = PageRequest.of(2, 30, Sort.by("createdAt").descending());

        assertThat(listedPageable(StockControlListOrder.ROUTE, pageable)).isEqualTo(PageRequest.of(2, 30));
    }

    @Test
    void should_stayUnpaged_when_orderIsRouteAndThereIsNoPaging() {
        assertThat(listedPageable(StockControlListOrder.ROUTE, Pageable.unpaged(Sort.by("createdAt"))))
                .isEqualTo(Pageable.unpaged());
    }

    @ParameterizedTest
    @EnumSource(StockControlListOrder.class)
    void should_addTheRouteOrderOnlyWhenAsked(StockControlListOrder order) {
        try (var specs = mockStatic(StockControlSpecification.class)) {
            Specification<StockControl> filters = (r, q, cb) -> null;
            specs.when(() -> StockControlSpecification.withFilters(
                    any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(filters);
            specs.when(StockControlSpecification::orderedByRoute).thenReturn(filters);

            listedPageable(order, PageRequest.of(0, 20));

            specs.verify(StockControlSpecification::orderedByRoute,
                    times(order == StockControlListOrder.ROUTE ? 1 : 0));
        }
    }

    private Pageable listedPageable(StockControlListOrder order, Pageable requested) {
        when(stockControlRepository.findAll(org.mockito.ArgumentMatchers.<Specification<StockControl>>any(), any(Pageable.class)))
                .thenReturn(Page.empty());
        var pageable = ArgumentCaptor.forClass(Pageable.class);

        stockControlService.getAllControls(null, null, null, null, null, null, null, null, null, order, requested);

        verify(stockControlRepository).findAll(org.mockito.ArgumentMatchers.<Specification<StockControl>>any(), pageable.capture());
        return pageable.getValue();
    }

    private StockControl exitWithRemito(String routeCode, java.time.LocalDate date) {
        var exit = exitControlWithRemito();
        exit.setId(UUID.randomUUID());
        exit.setRoute(Route.builder().id(UUID.randomUUID()).code(routeCode).build());
        exit.setControlDate(date);
        return exit;
    }

    private StockControl exitControlWithRemito() {
        var exit = entryControl(ControlStatus.SENT_TO_AGUAS);
        exit.setType(ControlType.EXIT);
        exit.setAguasFormulario("R");
        exit.setAguasNroRemito(123L);
        return exit;
    }

    // 12. Product lines by business (spec 012); the real mapper so the stored lines can be asserted
    private final Product water    = product("B20", Business.WATER, true);
    private final Product capsules = product("K", Business.COFFEE, true);
    private final Product machines = product("P", Business.COFFEE, true);

    private static Product product(String code, Business business, boolean active) {
        return Product.builder().id(UUID.randomUUID()).code(code).business(business).active(active).build();
    }

    private StockControlServiceImpl serviceWithRealMapper() {
        return new StockControlServiceImpl(
                stockControlRepository, new StockControlMapper(), branchRepository, routeRepository,
                productRepository, auditService, eventPublisher, remitoPdfGenerator, currentUserProvider,
                aguasControlMetrics, operationEventRecorder, holidayService);
    }

    private static CreateStockControlItemRequest item(Product product, int total) {
        var item = new CreateStockControlItemRequest();
        item.setProductId(product.getId());
        item.setTotalQuantity(total);
        item.setFullQuantity(0);
        item.setExchangeQuantity(0);
        return item;
    }

    private CreateStockControlRequest exitCreation(Business business, CreateStockControlItemRequest... items) {
        var branch = Branch.builder().id(UUID.randomUUID()).name("Branch 1").build();
        var route  = Route.builder().id(UUID.randomUUID()).code("500").business(business).build();
        var date   = java.time.LocalDate.now();
        when(branchRepository.findById(branch.getId())).thenReturn(Optional.of(branch));
        when(routeRepository.findById(route.getId())).thenReturn(Optional.of(route));
        var request = new CreateStockControlRequest();
        request.setType(ControlType.EXIT);
        request.setBranchId(branch.getId());
        request.setRouteId(route.getId());
        request.setControlDate(date);
        request.setItems(List.of(items));
        return request;
    }

    private void stubProducts(Product... products) {
        for (var product : products) {
            when(productRepository.findById(product.getId())).thenReturn(Optional.of(product));
        }
    }

    private StockControl stubEditableControl(Business business, ControlStatus status, Product onControl) {
        var existing = entryControl(status);
        existing.getRoute().setBusiness(business);
        existing.getItems().add(StockControlItem.builder().stockControl(existing).product(onControl)
                .totalQuantity(1).fullQuantity(0).exchangeQuantity(0).build());
        when(currentUserProvider.current()).thenReturn(Optional.of(supervisor()));
        lenient().when(stockControlRepository.saveAndFlush(existing)).thenReturn(existing);
        return existing;
    }

    @Test
    void shouldFillAWaterControlOnlyWithWaterLinesAndDropZeroCoffeeLines() {
        var soda    = product("S1", Business.WATER, true);
        var request = exitCreation(Business.WATER, item(water, 3), item(capsules, 0));
        stubProducts(water, capsules);
        when(productRepository.findByActiveTrueAndBusiness(Business.WATER)).thenReturn(List.of(water, soda));
        when(stockControlRepository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        var response = serviceWithRealMapper().createControl(request);

        assertThat(response.getBusiness()).isEqualTo(Business.WATER);
        assertThat(response.getItems())
                .extracting(line -> line.getProductCode(), line -> line.getTotalQuantity())
                .containsExactly(org.assertj.core.api.Assertions.tuple("B20", 3),
                        org.assertj.core.api.Assertions.tuple("S1", 0));
    }

    @Test
    void shouldRejectACoffeeControlWithEverythingAtZero() {
        var request = exitCreation(Business.COFFEE, item(capsules, 0));
        stubProducts(capsules);
        when(productRepository.findByActiveTrueAndBusiness(Business.COFFEE)).thenReturn(List.of(capsules, machines));

        assertThatThrownBy(() -> serviceWithRealMapper().createControl(request))
                .isInstanceOf(EmptyCoffeeControlException.class);

        verify(stockControlRepository, never()).saveAndFlush(any());
        verify(eventPublisher, never()).publishEvent(any());
    }

    @ParameterizedTest
    @EnumSource(value = ControlStatus.class, names = {"PENDING_DRIVER_APPROVAL", "REJECTED_BY_DRIVER"})
    void shouldKeepAnInactiveLineWhenACoffeeControlIsEdited(ControlStatus status) {
        var retired  = product("OLD", Business.COFFEE, false);
        var existing = stubEditableControl(Business.COFFEE, status, retired);
        stubProducts(retired);
        when(productRepository.findByActiveTrueAndBusiness(Business.COFFEE)).thenReturn(List.of(capsules));
        var request = new UpdateStockControlRequest();
        request.setItems(List.of(item(retired, 2)));
        when(stockControlRepository.findByIdForUpdate(controlId)).thenReturn(Optional.of(existing));

        serviceWithRealMapper().updateControl(controlId, request);

        assertThat(existing.getItems())
                .extracting(line -> line.getProduct().getCode(), StockControlItem::getTotalQuantity)
                .containsExactly(org.assertj.core.api.Assertions.tuple("OLD", 2),
                        org.assertj.core.api.Assertions.tuple("K", 0));
    }

    @Test
    void shouldRejectAnEditThatLeavesACoffeeControlAtZero() {
        var existing = stubEditableControl(Business.COFFEE, ControlStatus.PENDING_DRIVER_APPROVAL, capsules);
        when(stockControlRepository.findByIdForUpdate(controlId)).thenReturn(Optional.of(existing));
        when(productRepository.findByActiveTrueAndBusiness(Business.COFFEE)).thenReturn(List.of(capsules));
        stubProducts(capsules);
        var request = new UpdateStockControlRequest();
        request.setItems(List.of(item(capsules, 0)));
        var service = serviceWithRealMapper();

        assertThatThrownBy(() -> service.updateControl(controlId, request))
                .isInstanceOf(EmptyCoffeeControlException.class);
    }

    @Test
    void shouldKeepALineOfAnotherBusinessWhenACorrectionOmitsIt() {
        var existing = stubEditableControl(Business.WATER, ControlStatus.SENT_TO_AGUAS, capsules);
        stubProducts(water);
        when(productRepository.findByActiveTrueAndBusiness(Business.WATER)).thenReturn(List.of(water));
        when(stockControlRepository.findById(controlId)).thenReturn(Optional.of(existing));
        when(stockControlRepository.save(existing)).thenReturn(existing);
        var request = new CorrectStockControlRequest();
        request.setReason("Cantidad mal cargada");
        request.setItems(List.of(item(water, 4)));

        serviceWithRealMapper().correctControl(controlId, request);

        assertThat(existing.getItems()).extracting(line -> line.getProduct().getCode()).containsExactly("B20", "K");
    }

    // 13. Events carry the business of the route, which picks the external system (spec 012)
    @Test
    void shouldPublishACoffeeExitWithItsBusinessWhenItIsCreated() {
        var request = exitCreation(Business.COFFEE, item(capsules, 2));
        stubProducts(capsules);
        when(productRepository.findByActiveTrueAndBusiness(Business.COFFEE)).thenReturn(List.of(capsules));
        when(stockControlRepository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        serviceWithRealMapper().createControl(request);

        var event = ArgumentCaptor.forClass(StockControlReadyToSendEvent.class);
        verify(eventPublisher).publishEvent(event.capture());
        assertThat(event.getValue().business()).isEqualTo(Business.COFFEE);
    }

    @Test
    void shouldPublishACoffeeEntryWithItsBusinessOnlyOnceTheDriverApprovesIt() {
        var pending = entryControl(ControlStatus.PENDING_DRIVER_APPROVAL);
        pending.getRoute().setBusiness(Business.COFFEE);
        when(stockControlRepository.findByIdForUpdate(controlId)).thenReturn(Optional.of(pending));
        when(stockControlRepository.save(pending)).thenReturn(pending);

        stockControlService.approveControl(controlId);

        verify(eventPublisher).publishEvent(new StockControlReadyToSendEvent(controlId, Business.COFFEE));
    }

    @Test
    void shouldPublishACoffeeCorrectionWithItsBusiness() {
        var existing = stubEditableControl(Business.COFFEE, ControlStatus.SENT_TO_AGUAS, capsules);
        when(stockControlRepository.findById(controlId)).thenReturn(Optional.of(existing));
        when(stockControlRepository.save(existing)).thenReturn(existing);
        var request = new CorrectStockControlRequest();
        request.setReason("Cantidad mal cargada");

        serviceWithRealMapper().correctControl(controlId, request);

        verify(eventPublisher).publishEvent(new StockControlCorrectedEvent(controlId, Business.COFFEE));
    }
}
