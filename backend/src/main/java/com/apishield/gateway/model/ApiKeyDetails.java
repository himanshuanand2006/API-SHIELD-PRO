package com.apishield.gateway.model;

import java.time.Instant;
import java.util.UUID;

public record ApiKeyDetails(
    UUID keyId,
    String keyPrefix,
    String clientName,
    String algorithm,
    int maxRequests,
    int windowSeconds,
    int burstCapacity,
    double refillRate,
    boolean active,
    Instant expiresAt
) {
    public boolean isExpired(Instant now) {
        return expiresAt != null && expiresAt.isBefore(now);
    }

    public String serialize() {
        return String.join("|",
            keyId.toString(),
            keyPrefix,
            clientName.replace("|", "_"),
            algorithm,
            String.valueOf(maxRequests),
            String.valueOf(windowSeconds),
            String.valueOf(burstCapacity),
            String.valueOf(refillRate),
            String.valueOf(active),
            expiresAt == null ? "" : expiresAt.toString()
        );
    }

    public static ApiKeyDetails deserialize(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String[] parts = raw.split("\\|", -1);
        if (parts.length < 10) return null;
        return new ApiKeyDetails(
            UUID.fromString(parts[0]),
            parts[1],
            parts[2],
            parts[3],
            Integer.parseInt(parts[4]),
            Integer.parseInt(parts[5]),
            Integer.parseInt(parts[6]),
            Double.parseDouble(parts[7]),
            Boolean.parseBoolean(parts[8]),
            parts[9].isEmpty() ? null : Instant.parse(parts[9])
        );
    }
}
