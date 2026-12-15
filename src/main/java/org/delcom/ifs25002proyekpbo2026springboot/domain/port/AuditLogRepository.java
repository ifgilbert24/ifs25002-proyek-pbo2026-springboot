package org.delcom.ifs25002proyekpbo2026springboot.domain.port;

import org.delcom.ifs25002proyekpbo2026springboot.domain.model.AuditLog;

import java.util.List;

public interface AuditLogRepository {
    AuditLog append(AuditLog entry);

    List<AuditLog> findRecent(int limit);

    List<AuditLog> findRecentByActor(String username, int limit);
}
