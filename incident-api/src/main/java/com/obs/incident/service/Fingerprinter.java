package com.obs.incident.service;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Produces a stable fingerprint for a repeated error by normalizing dynamic values
 * (UUIDs, timestamps, IPs, request/order IDs, hex tokens, numbers) in the message.
 */
@Component
public class Fingerprinter {

    private static final Pattern UUID_PATTERN = Pattern.compile(
            "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    private static final Pattern TIMESTAMP_PATTERN = Pattern.compile(
            "\\d{4}-\\d{2}-\\d{2}([t ]\\d{2}:\\d{2}(:\\d{2}(\\.\\d+)?)?(z|[+-]\\d{2}:?\\d{2})?)?");
    private static final Pattern IPV4_PATTERN = Pattern.compile(
            "\\b(?:\\d{1,3}\\.){3}\\d{1,3}\\b");
    private static final Pattern ID_TOKEN_PATTERN = Pattern.compile(
            "(req|request|order|trace|span|id)[-_][a-z0-9]+");
    private static final Pattern HEX_PATTERN = Pattern.compile("\\b[0-9a-f]{8,}\\b");
    private static final Pattern NUMBER_PATTERN = Pattern.compile("\\b\\d+(?:\\.\\d+)?\\b");
    private static final Pattern WHITESPACE_PATTERN = Pattern.compile("\\s+");

    public String normalize(String message) {
        if (message == null) {
            return "";
        }
        String normalized = message.toLowerCase(Locale.ROOT).trim();
        normalized = UUID_PATTERN.matcher(normalized).replaceAll("<uuid>");
        normalized = TIMESTAMP_PATTERN.matcher(normalized).replaceAll("<ts>");
        normalized = IPV4_PATTERN.matcher(normalized).replaceAll("<ip>");
        normalized = ID_TOKEN_PATTERN.matcher(normalized).replaceAll("<id>");
        normalized = HEX_PATTERN.matcher(normalized).replaceAll("<hex>");
        normalized = NUMBER_PATTERN.matcher(normalized).replaceAll("<n>");
        normalized = WHITESPACE_PATTERN.matcher(normalized).replaceAll(" ").trim();
        return normalized;
    }

    public String fingerprint(String service, String errorType, String operation, String message) {
        String normalized = normalize(message);
        String type = errorType == null || errorType.isBlank() ? "unknown" : errorType.trim();
        String op = operation == null ? "" : operation.trim();
        String svc = service == null ? "" : service.trim();
        String input = svc + "|" + type + "|" + op + "|" + normalized;
        return sha256Hex(input).substring(0, 16);
    }

    private String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}
