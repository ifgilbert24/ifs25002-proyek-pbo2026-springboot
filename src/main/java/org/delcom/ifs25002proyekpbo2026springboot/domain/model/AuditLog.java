package org.delcom.ifs25002proyekpbo2026springboot.domain.model;

import java.time.Instant;
import java.util.Objects;

public record AuditLog(
        Long id,
        String action,
        String actorUsername,
        String actorRole,
        String entityType,
        String entityId,
        String detail,
        Instant createdAt
) {
    public AuditLog {
        Objects.requireNonNull(action, "Aksi audit wajib diisi.");
        Objects.requireNonNull(actorUsername, "Pelaku audit wajib diisi.");
        Objects.requireNonNull(actorRole, "Peran pelaku audit wajib diisi.");
        Objects.requireNonNull(entityType, "Tipe entitas audit wajib diisi.");
        if (detail != null && detail.length() > 500) {
            detail = detail.substring(0, 500);
        }
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }

    public static AuditLog of(
            String action,
            String actorUsername,
            String actorRole,
            String entityType,
            String entityId,
            String detail
    ) {
        return new AuditLog(null, action, actorUsername, actorRole, entityType, entityId, detail, Instant.now());
    }
}
