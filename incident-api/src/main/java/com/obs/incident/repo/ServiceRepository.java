package com.obs.incident.repo;

import com.obs.incident.domain.ServiceEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class ServiceRepository {

    private final JdbcTemplate jdbc;

    private final RowMapper<ServiceEntity> mapper = (rs, rowNum) -> new ServiceEntity(
            rs.getObject("id", UUID.class),
            rs.getString("name"),
            rs.getString("environment"),
            rs.getString("description"),
            JsonSupport.instant(rs, "created_at"),
            JsonSupport.instant(rs, "updated_at"));

    public ServiceRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<ServiceEntity> findAll() {
        return jdbc.query("SELECT * FROM services ORDER BY name", mapper);
    }

    public Optional<ServiceEntity> findById(UUID id) {
        List<ServiceEntity> rows = jdbc.query("SELECT * FROM services WHERE id = ?", mapper, id);
        return rows.stream().findFirst();
    }

    public Optional<ServiceEntity> findByName(String name) {
        List<ServiceEntity> rows = jdbc.query("SELECT * FROM services WHERE name = ?", mapper, name);
        return rows.stream().findFirst();
    }
}
