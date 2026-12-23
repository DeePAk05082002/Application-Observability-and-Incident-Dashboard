package com.obs.incident.repo;

import com.obs.incident.domain.IncidentLinkEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public class IncidentLinkRepository {

    private final JdbcTemplate jdbc;

    private final RowMapper<IncidentLinkEntity> mapper = (rs, rowNum) -> new IncidentLinkEntity(
            rs.getLong("id"),
            rs.getObject("incident_id", UUID.class),
            rs.getString("trace_id"),
            rs.getString("log_query"),
            rs.getString("error_fingerprint"),
            rs.getObject("alert_id", UUID.class));

    public IncidentLinkRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(UUID incidentId, String traceId, String logQuery,
                       String errorFingerprint, UUID alertId) {
        String sql = """
                INSERT INTO incident_links (incident_id, trace_id, log_query, error_fingerprint, alert_id)
                VALUES (?, ?, ?, ?, CAST(? AS uuid))
                ON CONFLICT DO NOTHING
                """;
        jdbc.update(sql, incidentId, traceId, logQuery, errorFingerprint, alertId);
    }

    public List<IncidentLinkEntity> findByIncidentId(UUID incidentId) {
        return jdbc.query("SELECT * FROM incident_links WHERE incident_id = ? ORDER BY id ASC",
                mapper, incidentId);
    }

    public boolean existsByIncidentAndAlert(UUID incidentId, UUID alertId) {
        Boolean exists = jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM incident_links WHERE incident_id = ? AND alert_id = ?)",
                Boolean.class, incidentId, alertId);
        return Boolean.TRUE.equals(exists);
    }
}
