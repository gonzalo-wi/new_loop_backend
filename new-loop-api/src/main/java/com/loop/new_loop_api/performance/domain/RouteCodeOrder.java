package com.loop.new_loop_api.performance.domain;

import java.util.Comparator;

/**
 * The order the plant lists routes in: by the number in the code ("Rto 2" before "Rto 10"), then the
 * codes without a number, alphabetically. Text order alone would put "Rto 10" before "Rto 2".
 */
public final class RouteCodeOrder {

    private static final Comparator<String> BY_TEXT =
            String.CASE_INSENSITIVE_ORDER.thenComparing(Comparator.naturalOrder());

    public static final Comparator<String> COMPARATOR = Comparator.nullsLast(
            Comparator.<String, Long>comparing(RouteNumber::of, Comparator.nullsLast(Comparator.naturalOrder()))
                    .thenComparing(BY_TEXT));

    private RouteCodeOrder() {
    }
}
