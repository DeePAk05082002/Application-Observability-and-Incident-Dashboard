package com.obs.incident.repo;

import com.obs.incident.domain.ErrorGroupEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class ErrorGroupRepository {

    private final JdbcTemplate jdbc;

    private final RowMapper<ErrorGroupEntity> mapper = (rs, rowNum) -> new ErrorGroupEntity(
            rs.getString("fingerprint"),
            rs.getObject("service_id", UUID.class),
            rs.getString("error_type"),
            rs.getString("normalized_message"),
            JsonSupport.instant(rs, "first_seen_at"),
            JsonSupport.instant(rs, "last_seen_at"),
            rs.getLong("occurrence_count"),
            rs.getString("sample_trace_id"));

    public ErrorGroupRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public ErrorGroupEntity upsert(String fingerprint, UUID serviceId, String errorType,
                                   String normalizedMessage, Instant seenAt, String sampleTraceId) {
        String sql = """
                INSERT INTO error_groups (fingerprint, service_id, error_type, normalized_message,
                                          first_seen_at, last_seen_at, occurrence_count, sample_trace_id)
                VALUES (?, CAST(? AS uuid), ?, ?, ?, ?, 1, ?)
                ON CONFLICT (fingerprint) DO UPDATE SET
                    last_seen_at = GREATEST(error_groups.last_seen_at, EXCLUDED.last_seen_at),
                    first_seen_at = LEAST(error_groups.first_seen_at, EXCLUDED.first_seen_at),
                    occurrence_count = error_groups.occurrence_count + 1,
                    sample_trace_id = COALESCE(EXCLUDED.sample_trace_id, error_groups.sample_trace_id),
                    service_id = COALESCE(EXCLUDED.service_id, error_groups.service_id)
                RETURNING *
                """;
        return jdbc.queryForObject(sql, mapper,
                fingerprint, serviceId, errorType, normalizedMessage,
                JsonSupport.ts(seenAt), JsonSupport.ts(seenAt), sampleTraceId);
    }

    public List<ErrorGroupEntity> findAll(UUID serviceId, String errorType, Instant since) {
        StringBuilder sql = new StringBuilder("SELECT * FROM error_groups WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (serviceId != null) {
            sql.append(" AND service_id = ?");
            args.add(serviceId);
        }
        if (errorType != null && !errorType.isBlank()) {
            sql.append(" AND error_type = ?");
            args.add(errorType);
        }
        if (since != null) {
            sql.append(" AND last_seen_at >= ?");
            args.add(JsonSupport.ts(since));
        }
        sql.append(" ORDER BY last_seen_at DESC");
        return jdbc.query(sql.toString(), mapper, args.toArray());
    }

    public Optional<ErrorGroupEntity> findByFingerprint(String fingerprint) {
        return jdbc.query("SELECT * FROM error_groups WHERE fingerprint = ?", mapper, fingerprint)
                .stream().findFirst();
    }
}
