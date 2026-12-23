package com.obs.common.logging;

import org.slf4j.Logger;
import org.slf4j.MDC;

/**
 * Writes error logs with structured MDC fields ({@code error_type}, {@code operation})
 * so the incident API fingerprinter can group repeated failures.
 */
public final class StructuredLogger {

    private StructuredLogger() {
    }

    public static void error(Logger log, String errorType, String operation, String message, Object... args) {
        MDC.put("error_type", errorType);
        MDC.put("operation", operation);
        try {
            log.error(message, args);
        } finally {
            MDC.remove("error_type");
            MDC.remove("operation");
        }
    }

    public static void warn(Logger log, String errorType, String operation, String message, Object... args) {
        MDC.put("error_type", errorType);
        MDC.put("operation", operation);
        try {
            log.warn(message, args);
        } finally {
            MDC.remove("error_type");
            MDC.remove("operation");
        }
    }
}
