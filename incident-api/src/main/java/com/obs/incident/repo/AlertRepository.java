package com.obs.incident.repo;

import com.obs.incident.domain.AlertEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Repository
public class AlertRepository {

    private final JdbcTemplate jdbc;

    private final RowMapper<AlertEntity> mapper = (rs, rowNum) -> new AlertEntity(
            rs.getObject("id", UUID.class),
            rs.getString("fingerprint"),
            rs.getString("name"),
            rs.getObject("service_id", UUID.class),
            rs.getString("severity"),
            rs.getString("status"),
            JsonSupport.instant(rs, "starts_at"),
            JsonSupport.instant(rs, "ends_at"),
            JsonSupport.fromJson(rs.getString("labels")),
            JsonSupport.fromJson(rs.getString("annotations")));

    public AlertRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record UpsertResult(UUID id, boolean inserted) {
    }

    /**
     * Idempotent upsert keyed on (fingerprint, starts_at) using a single statement so
     * duplicate webhook deliveries never create duplicate rows or abort a transaction.
     */
    public UpsertResult upsert(String fingerprint, String name, UUID serviceId, String severity,
                               String status, Instant startsAt, Instant endsAt,
                               Map<String, Object> labels, Map<String, Object> annotations) {
        String sql = """
                WITH ins AS (
                  INSERT INTO alerts (fingerprint, name, service_id, severity, status, starts_at, ends_at, labels, annotations)
                  VALUES (?, ?, CAST(? AS uuid), ?, ?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb))
                  ON CONFLICT (fingerprint, starts_at) DO NOTHING
                  RETURNING id, true AS inserted
                ), upd AS (
                  UPDATE alerts
                     SET name = ?, severity = ?, status = ?, ends_at = ?,
                         labels = CAST(? AS jsonb), annotations = CAST(? AS jsonb)
                   WHERE fingerprint = ? AND starts_at = ?
                     AND NOT EXISTS (SELECT 1 FROM ins)
                  RETURNING id, false AS inserted
                )
                SELECT id, inserted FROM ins
                UNION ALL
                SELECT id, inserted FROM upd
                """;
        String labelsJson = JsonSupport.toJson(labels);
        String annotationsJson = JsonSupport.toJson(annotations);
        return jdbc.queryForObject(sql, (rs, rowNum) ->
                        new UpsertResult(rs.getObject("id", UUID.class), rs.getBoolean("inserted")),
                fingerprint, name, serviceId, severity, status,
                JsonSupport.ts(startsAt), JsonSupport.ts(endsAt), labelsJson, annotationsJson,
                name, severity, status, JsonSupport.ts(endsAt), labelsJson, annotationsJson,
                fingerprint, JsonSupport.ts(startsAt));
    }

    public List<AlertEntity> findByFilters(String status, String severity, UUID serviceId) {
        StringBuilder sql = new StringBuilder("SELECT * FROM alerts WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (status != null && !status.isBlank()) {
            sql.append(" AND status = ?");
            args.add(status.trim().toLowerCase());
        }
        if (severity != null && !severity.isBlank()) {
            sql.append(" AND severity = ?");
            args.add(severity.trim().toUpperCase());
        }
        if (serviceId != null) {
            sql.append(" AND service_id = ?");
            args.add(serviceId);
        }
        sql.append(" ORDER BY starts_at DESC");
        return jdbc.query(sql.toString(), mapper, args.toArray());
    }

    public List<AlertEntity> findLinkedToIncident(UUID incidentId) {
        String sql = """
                SELECT a.* FROM alerts a
                JOIN incident_links l ON l.alert_id = a.id
                WHERE l.incident_id = ?
                ORDER BY a.starts_at DESC
                """;
        return jdbc.query(sql, mapper, incidentId);
    }

    public long countFiringByService(UUID serviceId) {
        Long count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM alerts WHERE service_id = ? AND status = 'firing'",
                Long.class, serviceId);
        return count == null ? 0 : count;
    }

    public List<AlertEntity> findFiringByService(UUID serviceId) {
        return jdbc.query("SELECT * FROM alerts WHERE service_id = ? AND status = 'firing'",
                mapper, serviceId);
    }

    public Optional<AlertEntity> findById(UUID id) {
        return jdbc.query("SELECT * FROM alerts WHERE id = ?", mapper, id).stream().findFirst();
    }
}
