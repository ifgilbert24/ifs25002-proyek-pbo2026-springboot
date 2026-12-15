package org.delcom.ifs25002proyekpbo2026springboot.adapter.persistence;

import org.delcom.ifs25002proyekpbo2026springboot.domain.model.AuditLog;
import org.delcom.ifs25002proyekpbo2026springboot.domain.port.AuditLogRepository;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

@Repository
public class JdbcAuditLogRepository implements AuditLogRepository {
    private static final RowMapper<AuditLog> AUDIT_MAPPER = (rs, rowNum) -> {
        Timestamp ts = rs.getTimestamp("created_at");
        Instant createdAt = ts != null ? ts.toInstant() : Instant.now();
        return new AuditLog(
                rs.getLong("id"),
                rs.getString("action"),
                rs.getString("actor_username"),
                rs.getString("actor_role"),
                rs.getString("entity_type"),
                rs.getString("entity_id"),
                rs.getString("detail"),
                createdAt
        );
    };

    private final JdbcClient jdbcClient;

    public JdbcAuditLogRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public AuditLog append(AuditLog entry) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcClient.sql("""
                INSERT INTO audit_logs (action, actor_username, actor_role, entity_type, entity_id, detail, created_at)
                VALUES (:action, :actorUsername, :actorRole, :entityType, :entityId, :detail, :createdAt)
                """)
                .param("action", entry.action())
                .param("actorUsername", entry.actorUsername())
                .param("actorRole", entry.actorRole())
                .param("entityType", entry.entityType())
                .param("entityId", entry.entityId())
                .param("detail", entry.detail())
                .param("createdAt", Timestamp.from(entry.createdAt()))
                .update(keyHolder, "id");

        Number key = keyHolder.getKey();
        return new AuditLog(
                key != null ? key.longValue() : entry.id(),
                entry.action(),
                entry.actorUsername(),
                entry.actorRole(),
                entry.entityType(),
                entry.entityId(),
                entry.detail(),
                entry.createdAt()
        );
    }

    @Override
    public List<AuditLog> findRecent(int limit) {
        return jdbcClient.sql("""
                SELECT id, action, actor_username, actor_role, entity_type, entity_id, detail, created_at
                FROM audit_logs
                ORDER BY created_at DESC, id DESC
                LIMIT :limit
                """)
                .param("limit", limit)
                .query(AUDIT_MAPPER)
                .list();
    }

    @Override
    public List<AuditLog> findRecentByActor(String username, int limit) {
        return jdbcClient.sql("""
                SELECT id, action, actor_username, actor_role, entity_type, entity_id, detail, created_at
                FROM audit_logs
                WHERE actor_username = :username
                ORDER BY created_at DESC, id DESC
                LIMIT :limit
                """)
                .param("username", username)
                .param("limit", limit)
                .query(AUDIT_MAPPER)
                .list();
    }
}
