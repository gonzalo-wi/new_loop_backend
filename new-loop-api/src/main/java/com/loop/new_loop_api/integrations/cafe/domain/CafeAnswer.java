package com.loop.new_loop_api.integrations.cafe.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

/**
 * What Café answered to a send. Only a 2xx that also says {@code success: true} counts, so a control is
 * never marked as sent without Café's confirmation.
 *
 * @param httpStatus null when there was no answer
 * @param message    Café's message and validation errors, or the raw body when there is no message
 */
public record CafeAnswer(boolean success, Integer httpStatus, String message, String formulario, Long nroRemito) {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int CONFLICT = 409;

    public static CafeAnswer from(int status, String body) {
        var root = parse(body);
        var success = status >= 200 && status < 300
                && root.path("success").isBoolean() && root.path("success").booleanValue();
        var data = root.path("data");
        return new CafeAnswer(success, status, messageOf(root, body),
                data.hasNonNull("formulario") ? data.get("formulario").asText() : null,
                data.hasNonNull("nroremito") ? data.get("nroremito").asLong() : null);
    }

    /** Café was not called, for the given reason. */
    public static CafeAnswer notSent(String reason) {
        return new CafeAnswer(false, null, reason, null, null);
    }

    public static CafeAnswer noAnswer(Exception cause) {
        return new CafeAnswer(false, null, cause.getClass().getSimpleName() + ": " + cause.getMessage(), null, null);
    }

    public boolean isConflict() {
        return httpStatus != null && httpStatus == CONFLICT;
    }

    /** A missing node when the body is absent or not JSON: the raw text is still kept as the message. */
    private static JsonNode parse(String body) {
        if (body == null) {
            return JSON.missingNode();
        }
        try {
            return JSON.readTree(body);
        } catch (JsonProcessingException e) {
            return JSON.missingNode();
        }
    }

    private static String messageOf(JsonNode root, String body) {
        if (!root.hasNonNull("message")) {
            return body != null ? body : "";
        }
        var message = root.get("message").asText();
        var errors = errorsOf(root.path("errors"));
        return errors.isEmpty() ? message : message + " " + String.join("; ", errors);
    }

    /** Café answers {@code {"field": ["detail", ...]}}; a plain list is read too. */
    private static List<String> errorsOf(JsonNode errors) {
        var result = new ArrayList<String>();
        if (errors.isArray()) {
            errors.forEach(error -> result.add(error.isTextual() ? error.asText() : error.toString()));
            return result;
        }
        errors.fields().forEachRemaining(field -> result.add(field.getKey() + ": "
                + StreamSupport.stream(field.getValue().spliterator(), false)
                        .map(JsonNode::asText)
                        .collect(Collectors.joining(", "))));
        return result;
    }
}
