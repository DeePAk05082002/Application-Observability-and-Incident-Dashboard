package com.obs.incident.repo;

import com.obs.incident.domain.IncidentEventEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Repository
public class IncidentEventRepository {

    private final JdbcTemplate jdbc;

    private final RowMapper<IncidentEventEntity> mapper = (rs, rowNum) -> new IncidentEventEntity(
            rs.getLong("id"),
            rs.getObject("incident_id", UUID.class),
            rs.getString("event_type"),
            rs.getString("message"),
            rs.getString("actor"),
            JsonSupport.fromJson(rs.getString("metadata")),
            JsonSupport.instant(rs, "created_at"));

    public IncidentEventRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public IncidentEventEntity append(UUID incidentId, String eventType, String message,
                                      String actor, Map<String, Object> metadata) {
        String sql = """
                INSERT INTO incident_events (incident_id, event_type, message, actor, metadata)
                VALUES (?, ?, ?, ?, CAST(? AS jsonb))
                RETURNING *
                """;
        return jdbc.queryForObject(sql, mapper,
                incidentId, eventType, message,
                actor == null || actor.isBlank() ? "system" : actor,
                JsonSupport.toJson(metadata));
    }

    public List<IncidentEventEntity> findByIncidentId(UUID incidentId) {
        String sql = """
                SELECT * FROM incident_events
                WHERE incident_id = ?
                ORDER BY created_at ASC, id ASC
                """;
        return jdbc.query(sql, mapper, incidentId);
    }

    public boolean hasAlertResolvedEvent(UUID incidentId, UUID alertId) {
        String sql = """
                SELECT EXISTS (
                  SELECT 1 FROM incident_events
                  WHERE incident_id = ?
                    AND event_type = 'alert_resolved'
                    AND metadata ->> 'alertId' = ?
                )
                """;
        Boolean exists = jdbc.queryForObject(sql, Boolean.class, incidentId, alertId.toString());
        return Boolean.TRUE.equals(exists);
    }
}
