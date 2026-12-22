package com.obs.incident.repo;

import com.obs.incident.domain.IncidentEntity;
import com.obs.incident.domain.IncidentStatus;
import com.obs.incident.domain.Severity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class IncidentRepository {

    private final JdbcTemplate jdbc;

    private final RowMapper<IncidentEntity> mapper = (rs, rowNum) -> new IncidentEntity(
            rs.getObject("id", UUID.class),
            rs.getString("title"),
            rs.getString("description"),
            Severity.valueOf(rs.getString("severity")),
            IncidentStatus.fromDb(rs.getString("status")),
            rs.getObject("service_id", UUID.class),
            JsonSupport.instant(rs, "created_at"),
            JsonSupport.instant(rs, "acknowledged_at"),
            rs.getString("acknowledged_by"),
            JsonSupport.instant(rs, "resolved_at"),
            rs.getString("assigned_to"),
            rs.getString("resolution_summary"));

    public IncidentRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public IncidentEntity insert(IncidentEntity incident) {
        String sql = """
                INSERT INTO incidents (title, description, severity, status, service_id, created_at,
                                       acknowledged_at, acknowledged_by, resolved_at, assigned_to,
                                       resolution_summary)
                VALUES (?, ?, ?, ?, CAST(? AS uuid), ?, ?, ?, ?, ?, ?)
                RETURNING *
                """;
        return jdbc.queryForObject(sql, mapper,
                incident.title(),
                incident.description(),
                incident.severity().name(),
                incident.status().dbValue(),
                incident.serviceId(),
                JsonSupport.ts(incident.createdAt()),
                JsonSupport.ts(incident.acknowledgedAt()),
                incident.acknowledgedBy(),
                JsonSupport.ts(incident.resolvedAt()),
                incident.assignedTo(),
                incident.resolutionSummary());
    }

    public Optional<IncidentEntity> findById(UUID id) {
        return jdbc.query("SELECT * FROM incidents WHERE id = ?", mapper, id).stream().findFirst();
    }

    public List<IncidentEntity> findAll(String status, String severity, UUID serviceId) {
        StringBuilder sql = new StringBuilder("SELECT * FROM incidents WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (status != null && !status.isBlank()) {
            sql.append(" AND status = ?");
            args.add(IncidentStatus.parse(status).dbValue());
        }
        if (severity != null && !severity.isBlank()) {
            sql.append(" AND severity = ?");
            args.add(Severity.parse(severity).name());
        }
        if (serviceId != null) {
            sql.append(" AND service_id = ?");
            args.add(serviceId);
        }
        sql.append(" ORDER BY created_at DESC");
        return jdbc.query(sql.toString(), mapper, args.toArray());
    }

    public Optional<IncidentEntity> findOpenByService(UUID serviceId) {
        String sql = """
                SELECT * FROM incidents
                WHERE service_id = ? AND status <> 'resolved'
                ORDER BY created_at DESC
                LIMIT 1
                """;
        return jdbc.query(sql, mapper, serviceId).stream().findFirst();
    }

    public List<IncidentEntity> findOpenByAlertId(UUID alertId) {
        String sql = """
                SELECT DISTINCT i.* FROM incidents i
                JOIN incident_links l ON l.incident_id = i.id
                WHERE l.alert_id = ? AND i.status <> 'resolved'
                ORDER BY i.created_at DESC
                """;
        return jdbc.query(sql, mapper, alertId);
    }

    public long countOpenByService(UUID serviceId) {
        Long count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM incidents WHERE service_id = ? AND status <> 'resolved'",
                Long.class, serviceId);
        return count == null ? 0 : count;
    }

    public int update(IncidentEntity incident) {
        String sql = """
                UPDATE incidents
                   SET title = ?, description = ?, severity = ?, status = ?, service_id = CAST(? AS uuid),
                       acknowledged_at = ?, acknowledged_by = ?, resolved_at = ?, assigned_to = ?,
                       resolution_summary = ?
                 WHERE id = ?
                """;
        return jdbc.update(sql,
                incident.title(),
                incident.description(),
                incident.severity().name(),
                incident.status().dbValue(),
                incident.serviceId(),
                JsonSupport.ts(incident.acknowledgedAt()),
                incident.acknowledgedBy(),
                JsonSupport.ts(incident.resolvedAt()),
                incident.assignedTo(),
                incident.resolutionSummary(),
                incident.id());
    }
}
