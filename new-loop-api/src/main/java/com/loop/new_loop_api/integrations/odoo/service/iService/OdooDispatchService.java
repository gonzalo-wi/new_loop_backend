package com.loop.new_loop_api.integrations.odoo.service.iService;

import com.loop.new_loop_api.dispensers.entity.DispenserMovement;

import java.util.List;
import java.util.Set;
import java.util.UUID;

public interface OdooDispatchService {

    /** Sends a LOAD dispenser movement to Odoo (dispatch/salida to reparto). Requires it to be already sent to Aguas. */
    void send(UUID movementId);

    /** Re-sends a previously failed Odoo attempt identified by its integration log id. */
    void retry(UUID logId);

    /**
     * Undoes the Odoo dispatch of a LOAD that is being cancelled (/salida/anular), so its dispensers go back
     * to expedición. Returns success without calling Odoo unless {@link DispenserMovement#isDispatchedToOdoo()};
     * {@code ya_anulado} also counts as success. A rejection or an unreachable Odoo comes back as a failure (it
     * does not throw) for the caller to block the cancel; every attempt is recorded as an integration log in its
     * own transaction, so a failed one survives the caller's rollback.
     */
    OdooCancelOutcome cancelDispatch(DispenserMovement movement);

    /** Closes a failed /salida/anular log without re-sending it: the blocked cancel left nothing to undo. */
    void retryCancel(UUID logId);

    /** Lists equipment available in Odoo to load onto the truck (read-only, raw Odoo result). */
    Object getAvailableEquipment(Integer limite, Integer offset);

    /** Validates serials against Odoo stock/location before confirming a load (read-only, raw Odoo result). */
    Object validateEquipment(List<String> equipos);

    /**
     * Subset of {@code equipos} that Odoo reports as NOT available for dispatch (unknown serial, wrong
     * location or no stock), in uppercase. Returns an empty set when validation is unreachable, so a lookup
     * failure never blocks the movement.
     */
    Set<String> findUnavailableEquipos(List<String> equipos);
}
