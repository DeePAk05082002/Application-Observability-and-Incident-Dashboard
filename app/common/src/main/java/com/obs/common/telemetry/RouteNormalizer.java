package com.obs.common.telemetry;

import java.util.regex.Pattern;

/**
 * Replaces dynamic path segments with {@code {id}} when a Spring route template is not
 * available (for example when a failure-simulation filter short-circuits the request).
 */
public final class RouteNormalizer {

    private static final Pattern ID_SEGMENT = Pattern.compile(
            "(^|/)([0-9]+|[0-9a-fA-F]{8}-[0-9a-fA-F-]{27,}|[0-9a-fA-F]{16,})(?=/|$)");

    private RouteNormalizer() {
    }

    public static String normalize(String path) {
        if (path == null || path.isEmpty()) {
            return "";
        }
        return ID_SEGMENT.matcher(path).replaceAll("$1{id}");
    }
}
