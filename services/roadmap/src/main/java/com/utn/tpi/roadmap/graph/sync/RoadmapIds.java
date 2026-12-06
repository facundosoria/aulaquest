package com.utn.tpi.roadmap.graph.sync;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Todos los roadmaps de Postgres, también los dados de baja, para recorrerlos
 * al reconstruir o reconciliar Neo4j (T-18.2).
 */
@Component
@RequiredArgsConstructor
public class RoadmapIds {

    /** Por fecha de alta, para que el reporte salga siempre en el mismo orden. */
    private static final String ALL_IDS = "SELECT id FROM roadmap ORDER BY created_at, id";

    /** Lectura por SQL: la entidad no muestra los dados de baja. */
    private final NamedParameterJdbcTemplate jdbc;

    /**
     * Ids de todos los roadmaps.
     *
     * @return vigentes y dados de baja, del más viejo al más nuevo
     */
    public List<UUID> all() {
        return jdbc.queryForList(ALL_IDS, new MapSqlParameterSource(), UUID.class);
    }
}
