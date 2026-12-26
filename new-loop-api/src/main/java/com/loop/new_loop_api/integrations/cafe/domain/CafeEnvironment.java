package com.loop.new_loop_api.integrations.cafe.domain;

import java.util.Locale;

/** The target database on Café's side. */
public enum CafeEnvironment {
    PRUEBA,
    TEST,
    PROD;

    /** Ignores case and surrounding spaces, as Café does; anything else must stop the application. */
    public static CafeEnvironment parse(String value) {
        if (value != null) {
            var name = value.trim().toUpperCase(Locale.ROOT);
            for (var environment : values()) {
                if (environment.name().equals(name)) {
                    return environment;
                }
            }
        }
        throw new IllegalStateException("Invalid integrations.cafe.environment: '" + value
                + "' (expected PRUEBA, TEST or PROD)");
    }
}
