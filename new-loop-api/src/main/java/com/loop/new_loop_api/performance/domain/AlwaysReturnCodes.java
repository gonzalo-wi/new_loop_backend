package com.loop.new_loop_api.performance.domain;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Codes of the products that leave and come back (crates, pallets, carts), so their load balance is always
 * 100 % (spec 010, change 2026-12-18). Pure: the list is configuration, read by the caller.
 */
public final class AlwaysReturnCodes {

    /** Codes the client named; used when the property is not set. */
    public static final String DEFAULT = "3,C,N1,N,ZC,ZR,PM";

    private final Set<String> codes;

    private AlwaysReturnCodes(Set<String> codes) {
        this.codes = codes;
    }

    /** Comma separated codes; entries are trimmed and blank ones ignored. Null reads as empty. */
    public static AlwaysReturnCodes parse(String csv) {
        if (csv == null) return new AlwaysReturnCodes(Set.of());
        return new AlwaysReturnCodes(Arrays.stream(csv.split(","))
                .map(AlwaysReturnCodes::normalize)
                .filter(code -> !code.isEmpty())
                .collect(Collectors.toUnmodifiableSet()));
    }

    /** Case and surrounding spaces do not matter; a null code never matches. */
    public boolean contains(String code) {
        return code != null && codes.contains(normalize(code));
    }

    private static String normalize(String code) {
        return code.trim().toUpperCase(Locale.ROOT);
    }
}
