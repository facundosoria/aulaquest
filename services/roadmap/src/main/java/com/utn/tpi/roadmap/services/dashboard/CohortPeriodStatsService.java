package com.utn.tpi.roadmap.services.dashboard;

import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.ContentReadingRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** Métricas de una cohorte acotadas a un período (#355). Se calculan sobre los registros
 * con fecha (xp_movement, completed_node y content_reading), no sobre los acumulados de
 * student_course, que no guardan cuándo se ganó cada punto.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class CohortPeriodStatsService {
    /** Ledger de XP del curso. */
    private final XpMovementRepository movements;
    /** Completados de nodos no CONTENT. */
    private final CompletedNodeRepository completed;
    /** Lecturas que completan nodos CONTENT. */
    private final ContentReadingRepository readings;

    /** XP neta que ganó cada alumno dentro del período. Las rectificaciones son movimientos
     * compensatorios y restan; los movimientos que no suman al curso llegan con XP 0.
     * @param courseCohortId cohorte consultada
     * @param studentIds población del resumen; un alumno sin movimientos aporta 0
     * @param period rango del resumen
     * @return una XP por alumno, ordenada de menor a mayor para los percentiles
     */
    public List<Long> xpEarnedBy(UUID courseCohortId, Collection<UUID> studentIds, SummaryPeriod period) {
        Map<UUID, Long> earned = new HashMap<>();
        studentIds.forEach(id -> earned.put(id, 0L));
        for (Object[] row : movements.findCourseMovementsBetween(courseCohortId, period.start(), period.end())) {
            earned.computeIfPresent((UUID) row[0], (id, xp) -> xp + ((Number) row[2]).longValue());
        }
        return earned.values().stream().sorted().toList();
    }

    /** Nodos que cada alumno completó o leyó dentro del período.
     * @param nodeIds nodos del resumen
     * @param studentIds población del resumen
     * @param period rango del resumen
     * @return nodos por alumno, con conjuntos mutables
     */
    public Map<UUID, Set<UUID>> completionsBetween(Collection<UUID> nodeIds, Collection<UUID> studentIds,
            SummaryPeriod period) {
        Map<UUID, Set<UUID>> done = new HashMap<>();
        if (nodeIds.isEmpty() || studentIds.isEmpty()) {
            return done;
        }
        Stream.concat(
                completed.findDashboardCompletionsBetween(nodeIds, studentIds, period.start(), period.end()).stream(),
                readings.findDashboardReadingsBetween(nodeIds, studentIds, period.start(), period.end()).stream())
                .forEach(row -> done.computeIfAbsent((UUID) row[0], ignored -> new HashSet<>()).add((UUID) row[1]));
        return done;
    }
}
