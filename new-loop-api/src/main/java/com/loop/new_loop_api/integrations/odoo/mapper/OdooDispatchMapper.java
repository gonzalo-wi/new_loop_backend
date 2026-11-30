package com.loop.new_loop_api.integrations.odoo.mapper;

import com.loop.new_loop_api.dispensers.entity.DispenserMovement;
import com.loop.new_loop_api.integrations.odoo.dto.OdooDispatchAvailableParams;
import com.loop.new_loop_api.integrations.odoo.dto.OdooDispatchAvailableRequest;
import com.loop.new_loop_api.integrations.odoo.dto.OdooDispatchCancelParams;
import com.loop.new_loop_api.integrations.odoo.dto.OdooDispatchCancelRequest;
import com.loop.new_loop_api.integrations.odoo.dto.OdooDispatchCreateParams;
import com.loop.new_loop_api.integrations.odoo.dto.OdooDispatchCreateRequest;
import com.loop.new_loop_api.integrations.odoo.dto.OdooDispatchValidateParams;
import com.loop.new_loop_api.integrations.odoo.dto.OdooDispatchValidateRequest;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Component
public class OdooDispatchMapper {

    private static final String EXTERNAL_REFERENCE_PREFIX = "LOOP";
    private static final int    UUID_SUFFIX_LENGTH         = 8;

    public OdooDispatchCreateRequest toCreateRequest(DispenserMovement movement, String referenciaExterna) {
        return toCreateRequest(movement, movement.serialsToSend(), referenciaExterna);
    }

    /** Overload for a specific equipos subset (used to re-dispatch only the ones Odoo has available). */
    public OdooDispatchCreateRequest toCreateRequest(DispenserMovement movement, List<String> equipos,
                                                     String referenciaExterna) {
        var params = OdooDispatchCreateParams.builder()
                .fecha(movement.getMovementDate().toString().replace("-", ""))
                .idreparto(movement.getRouteCode())
                .equipos(normalizeSerials(equipos))
                .referenciaExterna(referenciaExterna)
                .build();

        return OdooDispatchCreateRequest.builder()
                .params(params)
                .build();
    }

    public OdooDispatchValidateRequest toValidateRequest(List<String> equipos) {
        var params = OdooDispatchValidateParams.builder()
                .equipos(normalizeSerials(equipos))
                .build();

        return OdooDispatchValidateRequest.builder()
                .params(params)
                .build();
    }

    public OdooDispatchAvailableRequest toAvailableRequest(Integer limite, Integer offset) {
        var params = OdooDispatchAvailableParams.builder()
                .limite(limite)
                .offset(offset)
                .build();

        return OdooDispatchAvailableRequest.builder()
                .params(params)
                .build();
    }

    /** {@code referenciaExterna} is the one the movement was dispatched with in /salida/create. */
    public OdooDispatchCancelRequest toCancelRequest(String referenciaExterna) {
        var params = OdooDispatchCancelParams.builder()
                .referenciaExterna(referenciaExterna)
                .build();

        return OdooDispatchCancelRequest.builder()
                .params(params)
                .build();
    }

    /** Odoo matches serials case-sensitively and stores them in uppercase. */
    public static String normalizeSerial(String serial) {
        return serial.trim().toUpperCase(Locale.ROOT);
    }

    /** Also drops case-only repeats: Odoo rejects the whole request when a serial appears twice. */
    public static List<String> normalizeSerials(List<String> serials) {
        return new ArrayList<>(serials.stream().map(OdooDispatchMapper::normalizeSerial).distinct().toList());
    }

    /**
     * Deterministic external reference for /salida/create: same movement id always yields the
     * same reference, so a retry (before or after a network cut) reuses it and Odoo can dedupe
     * instead of moving stock twice.
     */
    public String buildExternalReference(DispenserMovement movement) {
        var datePart   = movement.getMovementDate().toString().replace("-", "");
        var uuidSuffix = movement.getId().toString().replace("-", "")
                .substring(0, UUID_SUFFIX_LENGTH).toUpperCase();
        return String.join("-", EXTERNAL_REFERENCE_PREFIX, datePart, movement.getRouteCode(), uuidSuffix);
    }
}
