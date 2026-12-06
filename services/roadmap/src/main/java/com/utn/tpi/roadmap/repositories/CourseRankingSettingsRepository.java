package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.models.RankingVisibility;
import com.utn.tpi.roadmap.dtos.RankingSettings.RankingField;
import com.utn.tpi.roadmap.dtos.RankingSettings.Rules;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Optional;
import java.util.Set;
import java.util.Arrays;
import java.util.stream.Collectors;
import java.util.UUID;

/** Persistencia de los ajustes de ranking por cohorte. */
@Repository
@RequiredArgsConstructor
public class CourseRankingSettingsRepository {

    /** Upsert para el entorno de pruebas con H2. */
    private static final String H2_UPSERT = "MERGE INTO course_ranking_settings (organization_id, course_cohort_id, "
            + "visibility, compact_hidden_fields, full_hidden_fields) "
            + "KEY (organization_id, course_cohort_id) VALUES (?, ?, ?, ?, ?)";

    /** Upsert para Postgres, con resolución atómica de colisiones. */
    private static final String POSTGRES_UPSERT = "INSERT INTO course_ranking_settings "
            + "(organization_id, course_cohort_id, visibility, compact_hidden_fields, full_hidden_fields) "
            + "VALUES (?, ?, ?, ?, ?) "
            + "ON CONFLICT (organization_id, course_cohort_id) DO UPDATE SET visibility = EXCLUDED.visibility, "
            + "compact_hidden_fields = EXCLUDED.compact_hidden_fields, "
            + "full_hidden_fields = EXCLUDED.full_hidden_fields";

    /** Posición de la visibilidad en ambas sentencias. */
    private static final int VISIBILITY_PARAMETER = 3;
    /** Position of compact fields in the upsert. */
    private static final int COMPACT_FIELDS_PARAMETER = 4;
    /** Position of full fields in the upsert. */
    private static final int FULL_FIELDS_PARAMETER = 5;

    /** Acceso a la base del servicio. */
    private final JdbcTemplate jdbc;

    /** Sentencia elegida en el primer guardado con la conexión de esa transacción. */
    private String upsert;

    /**
     * Visibilidad guardada de la cohorte.
     * @param courseCohortId cohorte consultada
     * @return la visibilidad, o vacío si el profesor nunca la configuró
     */
    public Optional<RankingVisibility> findVisibility(UUID courseCohortId) {
        return jdbc.query("SELECT visibility FROM course_ranking_settings "
                        + "WHERE organization_id = ? AND course_cohort_id = ?",
                (row, index) -> RankingVisibility.valueOf(row.getString("visibility")),
                OrganizationContext.requireCurrent(), courseCohortId)
                .stream().findFirst();
    }

    /**
     * Campos ocultos a los compañeros del alumno.
     * @param courseCohortId cohorte consultada
     * @param visibility vista consultada
     * @return campos ocultos
     */
    public Set<RankingField> findHiddenFields(UUID courseCohortId, RankingVisibility visibility) {
        String column = visibility == RankingVisibility.COMPACT ? "compact_hidden_fields" : "full_hidden_fields";
        return jdbc.query("SELECT " + column + " FROM course_ranking_settings "
                        + "WHERE organization_id = ? AND course_cohort_id = ?",
                (row, index) -> row.getString(column),
                OrganizationContext.requireCurrent(), courseCohortId)
                .stream().findFirst().map(CourseRankingSettingsRepository::parseFields)
                .orElseGet(Set::of);
    }

    /**
     * Un nombre que ya no está en {@link RankingField} se ignora: un valor
     * viejo en la base no puede tirar el ranking de todo el curso.
     * @param stored nombres separados por coma, tal como se guardaron
     * @return los campos que todavía existen
     */
    static Set<RankingField> parseFields(String stored) {
        if (stored == null || stored.isBlank()) {
            return Set.of();
        }
        return Arrays.stream(stored.split(","))
                .map(String::trim)
                .flatMap(name -> Arrays.stream(RankingField.values()).filter(field -> field.name().equals(name)))
                .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * Guarda la visibilidad de la cohorte.
     * @param courseCohortId cohorte administrada
     * @param visibility visibilidad elegida
     */
    public void saveVisibility(UUID courseCohortId, RankingVisibility visibility) {
        saveVisibility(courseCohortId, visibility,
                findHiddenFields(courseCohortId, RankingVisibility.COMPACT),
                findHiddenFields(courseCohortId, RankingVisibility.FULL));
    }

    /**
     * Guarda la visibilidad y los campos ocultos en una sola operación.
     * @param courseCohortId cohorte administrada
     * @param visibility vista visible para el alumno
     * @param compactHiddenFields campos ocultos en vista compacta
     * @param fullHiddenFields campos ocultos en vista completa
     */
    public void saveVisibility(UUID courseCohortId, RankingVisibility visibility,
                               Set<RankingField> compactHiddenFields, Set<RankingField> fullHiddenFields) {
        UUID organizationId = OrganizationContext.requireCurrent();
        jdbc.execute((ConnectionCallback<Integer>) connection -> {
            try (PreparedStatement statement = connection.prepareStatement(upsertFor(connection))) {
                statement.setObject(1, organizationId);
                statement.setObject(2, courseCohortId);
                statement.setString(VISIBILITY_PARAMETER, visibility.name());
                statement.setString(COMPACT_FIELDS_PARAMETER, serialize(compactHiddenFields));
                statement.setString(FULL_FIELDS_PARAMETER, serialize(fullHiddenFields));
                return statement.executeUpdate();
            }
        });
    }

    /**
     * Lee los umbrales de la cohorte dentro de la organización actual.
     * @param cohort cohorte consultada
     * @return umbrales persistidos o los valores por defecto
     */
    public Rules rulesOf(UUID cohort) {
        return jdbc.query("""
                SELECT max_lost_lives, promotion_pct, risk_pct
                FROM course_ranking_settings
                WHERE organization_id = ? AND course_cohort_id = ?
                """, (row, index) -> new Rules(row.getInt("max_lost_lives"), row.getInt("promotion_pct"), row.getInt("risk_pct")),
                OrganizationContext.requireCurrent(), cohort)
                .stream().findFirst().orElse(Rules.DEFAULT);
    }

    /**
     * Actualiza los umbrales sobre los ajustes existentes de la cohorte.
     * @param cohort cohorte de la organización actual
     * @param rules umbrales validados
     */
    public void saveRules(UUID cohort, Rules rules) {
        jdbc.update("""
                UPDATE course_ranking_settings
                SET max_lost_lives = ?, promotion_pct = ?, risk_pct = ?
                WHERE organization_id = ? AND course_cohort_id = ?
                """, rules.maxLostLives(), rules.promotionPct(), rules.riskPct(), OrganizationContext.requireCurrent(), cohort);
    }

    private static String serialize(Set<RankingField> fields) {
        return fields.stream().map(Enum::name).sorted().collect(Collectors.joining(","));
    }

    private synchronized String upsertFor(Connection connection) throws SQLException {
        if (upsert == null) {
            String vendor = connection.getMetaData().getDatabaseProductName();
            upsert = "H2".equals(vendor) ? H2_UPSERT : POSTGRES_UPSERT;
        }
        return upsert;
    }
}
