package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.BaseEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.ProgressScope;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Único lugar que dice cuánto XP tiene un alumno en un ámbito (HT-17,
 * T-17.3): curso o roadmap COURSE, {@code total_xp}; roadmap ROADMAP, sus
 * movimientos que no sumaron al curso. Lo usan nivel, ranking y progreso.
 */
@Service
@RequiredArgsConstructor
public class XpScopeService {

    /** Roadmaps vigentes. */
    private final RoadmapRepository roadmaps;

    /** Ledger de XP. */
    private final XpMovementRepository movements;

    /**
     * Ámbito del roadmap resuelto por la ruta. Una ruta por curso también
     * puede haber resuelto un roadmap propio del alumno.
     * @param ref roadmap que resolvió la ruta
     * @return el ámbito
     * @throws com.utn.tpi.roadmap.common.web.ApiException 404 sin roadmap
     */
    @Transactional(readOnly = true)
    public XpScope scopeOf(RoadmapRef ref) {
        if (ref.roadmapId() == null) {
            return XpScope.ofCourse(ref.courseCohortId());
        }
        return roadmaps.findById(ref.requireRoadmapId())
                .map(roadmap -> XpScope.of(ref, roadmap))
                .orElseThrow(ref::notFound);
    }

    /**
     * XP del alumno en el ámbito.
     * @param scope ámbito
     * @param enrollment matrícula del alumno en el curso del ámbito
     * @return el XP
     */
    @Transactional(readOnly = true)
    public long xpOf(XpScope scope, StudentCourseEntity enrollment) {
        return scope.isCourse()
                ? enrollment.getTotalXp()
                : movements.sumXp(scope.ownRoadmapId(), enrollment.getStudentId());
    }

    /**
     * Versión por cohorte, para el ranking: el XP de cada alumno y los
     * roadmaps cuyos nodos cuentan en el ámbito.
     * @param scope ámbito
     * @return el XP de la cohorte en el ámbito
     */
    @Transactional(readOnly = true)
    public CohortXp cohortXpOf(XpScope scope) {
        if (scope.isCourse()) {
            return new CohortXp(scope, roadmapIdsOf(scope), Map.of());
        }
        Map<UUID, Long> ledger = new HashMap<>();
        for (Object[] row : movements.sumXpByStudent(scope.ownRoadmapId())) {
            ledger.put((UUID) row[0], ((Number) row[1]).longValue());
        }
        return new CohortXp(scope, roadmapIdsOf(scope), ledger);
    }

    /**
     * Roadmaps cuyos nodos cuentan en el ámbito, sin leer el XP: los COURSE
     * del curso o el roadmap propio.
     * @param scope ámbito
     * @return roadmaps del ámbito
     */
    @Transactional(readOnly = true)
    public List<UUID> roadmapIdsOf(XpScope scope) {
        if (!scope.isCourse()) {
            return List.of(scope.ownRoadmapId());
        }
        return roadmaps
                .findAllByCourseCohortIdAndProgressScope(scope.courseCohortId(), ProgressScope.COURSE).stream()
                .map(BaseEntity::getId)
                .toList();
    }

    /**
     * XP de una cohorte en un ámbito.
     * @param scope ámbito
     * @param roadmapIds roadmaps cuyos nodos cuentan: los COURSE del curso o el propio
     * @param ledger XP por alumno en el roadmap propio; vacío en el ámbito del curso
     */
    public record CohortXp(XpScope scope, List<UUID> roadmapIds, Map<UUID, Long> ledger) {

        /**
         * XP del alumno en el ámbito.
         * @param enrollment matrícula activa del alumno
         * @return {@code total_xp} en el curso; lo del ledger en un roadmap propio
         */
        public long xpOf(StudentCourseEntity enrollment) {
            return scope.isCourse() ? enrollment.getTotalXp() : ledger.getOrDefault(enrollment.getStudentId(), 0L);
        }
    }
}
