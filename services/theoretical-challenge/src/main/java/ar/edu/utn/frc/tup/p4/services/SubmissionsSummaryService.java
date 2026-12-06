package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.courses.SubmissionsSummaryResponse;
import ar.edu.utn.frc.tup.p4.dtos.courses.SubmissionsSummaryResponse.ChallengeCounts;
import ar.edu.utn.frc.tup.p4.dtos.courses.SubmissionsSummaryResponse.Counts;
import ar.edu.utn.frc.tup.p4.models.AppealStatus;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTotal;
import ar.edu.utn.frc.tup.p4.repositories.GradeAppealRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Resumen de entregas de un curso, para la pagina Entregas del front: por desafio, cuantas apelaciones estan
 * pendientes y cuantas entregas tienen alertas de integridad abiertas. Los pendientes de correccion no van: el front
 * los toma de la matriz de Engine, la misma fuente que su lista de pendientes.
 *
 * <p>Cada conteo reusa el criterio del listado que ya existe (apelaciones y revision de integridad), asi el numero
 * del resumen coincide con lo que el profesor ve al abrir cada lista. La base agrupa; al servicio llega una fila por
 * desafio.</p>
 *
 * <p>Sin {@code @Transactional}, como {@link CohortSummaryService}: la validacion contra Cursos es una llamada HTTP y
 * dentro de una transaccion retendria una conexion del pool.</p>
 */
@Service
@RequiredArgsConstructor
public class SubmissionsSummaryService {

    /** Estado de una alerta de integridad sin resolver, el mismo filtro predeterminado de la revision (HU115). */
    private static final String OPEN_FLAG = "OPEN";

    /**
     * Entregas con alguna alerta abierta, por desafio: el mismo criterio que el total de la revision de integridad
     * del curso ({@link IntegrityReviewService#list}).
     */
    private static final String OPEN_ALERTS_SQL = "SELECT c.challenge_id, count(DISTINCT e.id) total "
            + "FROM teoricos.evaluation e JOIN teoricos.contents c ON c.id=e.content_id "
            + "JOIN teoricos.integrity_flag f ON f.evaluation_id=e.id AND f.deleted_at IS NULL "
            + "WHERE e.deleted_at IS NULL AND c.deleted_at IS NULL AND c.organization_id=:organization "
            + "AND c.course_cohort_id=:cohort AND f.status=:open GROUP BY c.challenge_id";

    /** Los contenidos sin desafio van al final de la lista. */
    private static final Comparator<UUID> CHALLENGE_ORDER = Comparator.nullsLast(Comparator.naturalOrder());

    /** Quien puede leer el resumen del curso, segun Cursos. */
    private final CourseBankGuard access;

    /** Las apelaciones pendientes. */
    private final GradeAppealRepository appeals;

    /** Las alertas de integridad, que no tienen repositorio JPA. */
    private final NamedParameterJdbcTemplate jdbc;

    /** El reloj del servicio. */
    private final Clock clock;

    /**
     * Arma el resumen de entregas del curso.
     *
     * @param organizationId HU112: la organizacion de quien llama
     * @param cohortId       la cohorte de Cursos
     * @param userId         quien llama, como lo identifica el gateway
     * @param withAlerts     si quien llama puede ver integridad; sin ese permiso las alertas van en null
     * @param page           pagina pedida, base 0
     * @param size           desafios por pagina
     * @return los totales del curso y la pagina de desafios con algo que contar
     */
    public SubmissionsSummaryResponse summarize(final UUID organizationId, final UUID cohortId, final String userId,
                                                final boolean withAlerts, final int page, final int size) {
        access.requireCohortSummaryReader(organizationId, cohortId, userId);
        final Map<UUID, Long> openAppeals = byChallenge(
                appeals.countPendingInCourseByChallenge(organizationId, cohortId, AppealStatus.PENDING));
        final Map<UUID, Long> openAlerts = withAlerts ? openAlerts(organizationId, cohortId) : Map.of();

        final Set<UUID> ids = new HashSet<>(openAppeals.keySet());
        ids.addAll(openAlerts.keySet());
        final List<UUID> ordered = new ArrayList<>(ids);
        ordered.sort(CHALLENGE_ORDER);
        final List<ChallengeCounts> rows = ordered.stream().map(id -> new ChallengeCounts(id,
                openAppeals.getOrDefault(id, 0L), withAlerts ? openAlerts.getOrDefault(id, 0L) : null)).toList();

        final Counts totals = new Counts(sum(openAppeals), withAlerts ? sum(openAlerts) : null);
        // shortcut: pagina en memoria porque la base ya devuelve una fila por desafio (pocas decenas por curso);
        // si un curso llegara a miles de desafios, paginar en SQL sobre la union de las dos consultas.
        return new SubmissionsSummaryResponse(cohortId, clock.instant(), totals, PageResponseDto.slice(rows, page, size));
    }

    /**
     * Las entregas con alertas abiertas, por desafio.
     *
     * @param organizationId la organizacion de quien llama
     * @param cohortId       la cohorte
     * @return el conteo de cada desafio con alertas
     */
    private Map<UUID, Long> openAlerts(final UUID organizationId, final UUID cohortId) {
        final MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("organization", organizationId).addValue("cohort", cohortId).addValue("open", OPEN_FLAG);
        return byChallenge(jdbc.query(OPEN_ALERTS_SQL, params,
                (rs, row) -> new ChallengeTotal(rs.getObject("challenge_id", UUID.class), rs.getLong("total"))));
    }

    /**
     * Pasa las filas de la base a un mapa; acepta la clave null de los contenidos sin desafio.
     *
     * @param totals las filas agrupadas
     * @return el conteo de cada desafio
     */
    private static Map<UUID, Long> byChallenge(final List<ChallengeTotal> totals) {
        final Map<UUID, Long> counts = new HashMap<>();
        totals.forEach(total -> counts.merge(total.challengeId(), total.total(), Long::sum));
        return counts;
    }

    /**
     * Suma los conteos de todos los desafios.
     *
     * @param counts el conteo de cada desafio
     * @return el total del curso
     */
    private static long sum(final Map<UUID, Long> counts) {
        return counts.values().stream().mapToLong(Long::longValue).sum();
    }
}
