package com.loop.new_loop_api.dispensers.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.BatchSize;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "dispenser_movements")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DispenserMovement {

    private static final int COLLECTION_BATCH_SIZE = 100;

    /** Value of {@code odooStatus} once Odoo accepted the dispatch (salida) of a LOAD. */
    public static final String ODOO_STATUS_SENT = "SENT";

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private DispenserMovementType type;

    @Column(name = "route_code", nullable = false, length = 50)
    private String routeCode;

    @Column(nullable = false)
    private String technician;

    @Column(name = "location_id", nullable = false)
    private Integer locationId;

    @Column(name = "state_id", nullable = false)
    private Integer stateId;

    @Column(name = "movement_date", nullable = false)
    private LocalDate movementDate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    @Builder.Default
    private DispenserMovementStatus status = DispenserMovementStatus.REGISTERED;

    @ElementCollection
    @BatchSize(size = COLLECTION_BATCH_SIZE)
    @CollectionTable(name = "dispenser_movement_serials", joinColumns = @JoinColumn(name = "movement_id"))
    @Column(name = "serial", length = 100)
    @Builder.Default
    private List<String> serials = new ArrayList<>();

    // Scanned serials flagged as "dispenser no registrado" in jMobile: kept for traceability but not sent out.
    @ElementCollection
    @BatchSize(size = COLLECTION_BATCH_SIZE)
    @CollectionTable(name = "dispenser_movement_excluded_serials", joinColumns = @JoinColumn(name = "movement_id"))
    @Column(name = "serial", length = 100)
    @Builder.Default
    private List<String> excludedSerials = new ArrayList<>();

    // LOAD serials Aguas received but Odoo left out of the dispatch because they were not available in expedición.
    @ElementCollection
    @BatchSize(size = COLLECTION_BATCH_SIZE)
    @CollectionTable(name = "dispenser_movement_odoo_skipped_serials", joinColumns = @JoinColumn(name = "movement_id"))
    @Column(name = "serial", length = 100)
    @Builder.Default
    private List<String> odooSkippedSerials = new ArrayList<>();

    // UNLOAD serials that came back still bagged (undelivered new dispenser). Odoo gets them apart from the
    // ones to repair, so it doesn't open a work order for them.
    @ElementCollection
    @BatchSize(size = COLLECTION_BATCH_SIZE)
    @CollectionTable(name = "dispenser_movement_bagged_serials", joinColumns = @JoinColumn(name = "movement_id"))
    @Column(name = "serial", length = 100)
    @Builder.Default
    private List<String> baggedSerials = new ArrayList<>();

    @Column(name = "aguas_movement_id", length = 50)
    private String aguasMovementId;

    // Odoo tracking, sent after Aguas succeeds: repair intake for UNLOAD, dispatch/salida to
    // reparto for LOAD. A row is always one type or the other, so these columns are shared
    // without conflict between the two flows.
    @Column(name = "odoo_status", length = 20)
    private String odooStatus;

    @Column(name = "odoo_picking_id")
    private Integer odooPickingId;

    @Column(name = "odoo_picking_name", length = 100)
    private String odooPickingName;

    // External reference sent to Odoo (LOAD/salida only) so retries reuse the same value and
    // Odoo can dedupe a retried call instead of moving stock twice.
    @Column(name = "odoo_reference", length = 100)
    private String odooReference;

    // Odoo "equipos no normalizados" intake (UNLOAD only): the excluded (unregistered) serials go to a
    // dedicated Odoo location instead of repair, so they are tracked apart from the repair picking above.
    @Column(name = "odoo_no_normalizado_status", length = 20)
    private String odooNoNormalizadoStatus;

    @Column(name = "odoo_no_normalizado_picking_id")
    private Integer odooNoNormalizadoPickingId;

    @Column(name = "odoo_no_normalizado_picking_name", length = 100)
    private String odooNoNormalizadoPickingName;

    @Column(name = "registered_by")
    private UUID registeredBy;

    @Column(name = "registered_by_username")
    private String registeredByUsername;

    // Measured by the app from the first serial scanned until the movement was submitted; null if unknown.
    @Column(name = "load_duration_seconds")
    private Integer loadDurationSeconds;

    // The route's branch when the movement was registered: movements only reference the route by code.
    @Column(name = "branch_id")
    private UUID branchId;

    // Set when this movement is the result of editing another one (an edit is a cancel plus a create).
    @Column(name = "replaces_movement_id")
    private UUID replacesMovementId;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    /** Serials actually forwarded to Aguas/Odoo: everything scanned minus the excluded ones. */
    public List<String> serialsToSend() {
        if (serials == null) return List.of();
        if (excludedSerials == null || excludedSerials.isEmpty()) return List.copyOf(serials);
        return serials.stream().filter(serial -> !excludedSerials.contains(serial)).toList();
    }

    /** Forwarded serials that go to Odoo's workshop: bagged ones need no repair. */
    public List<String> repairSerials() {
        return serialsToSend().stream().filter(serial -> !isBagged(serial)).toList();
    }

    /** Forwarded serials that came back still bagged; an excluded one stays out, like in serialsToSend(). */
    public List<String> baggedSerialsToSend() {
        return serialsToSend().stream().filter(this::isBagged).toList();
    }

    public boolean isBagged(String serial) {
        return baggedSerials != null && baggedSerials.stream().anyMatch(serial::equalsIgnoreCase);
    }

    /** A LOAD whose dispensers Odoo moved to the reparto: cancelling it must undo that in Odoo. */
    public boolean isDispatchedToOdoo() {
        return type == DispenserMovementType.LOAD && ODOO_STATUS_SENT.equals(odooStatus) && odooReference != null;
    }
}
