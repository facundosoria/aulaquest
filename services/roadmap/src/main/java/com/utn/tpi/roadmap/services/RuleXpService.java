package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.XpSourceType;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * XP con el que se evalúa el XP mínimo de una regla (HU-58, T-58.1, T-20.2).
 * Mide el XP del roadmap del nodo o de la sección que la lleva (HT-17, P2):
 * el total del curso si es COURSE, el propio si es ROADMAP. El cálculo es de
 * {@link XpScopeService}; acá solo se elige el ámbito y se trae el de uno o
 * de todos. El XP de cofre de Mercado suma al nivel pero no abre nodos
 * (DEC-033, #476): se descuenta del total del curso.
 */
@Service
@RequiredArgsConstructor
public class RuleXpService {

    /** Único lugar que sabe cuánto XP tiene un alumno en un ámbito. */
    private final XpScopeService scopes;

    /** Matrículas, con el {@code total_xp} del curso. */
    private final StudentCourseRepository studentCourses;

    /** Ledger, para descontar el XP que no es avance académico. */
    private final XpMovementRepository movements;

    /**
     * XP de un alumno para las reglas del roadmap.
     * @param roadmap roadmap del nodo o de la sección con la regla
     * @param studentId alumno
     * @return su XP académico; 0 si no está inscripto en el curso
     */
    @Transactional(readOnly = true)
    public long xpOf(RoadmapEntity roadmap, UUID studentId) {
        XpScope scope = XpScope.of(RoadmapRef.of(roadmap), roadmap);
        return studentCourses.findByCourseCohortIdAndStudentId(roadmap.getCourseCohortId(), studentId)
                .map(enrollment -> scopes.xpOf(scope, enrollment) - chestXpOf(scope, enrollment))
                .orElse(0L);
    }

    /**
     * XP de cofre incluido en el XP del ámbito. Un roadmap ROADMAP mide su ledger
     * propio, que nunca tiene filas de cofre: no tienen roadmap y suman al curso.
     * @param scope ámbito de la regla
     * @param enrollment matrícula del alumno
     * @return el XP a descontar
     */
    private long chestXpOf(XpScope scope, StudentCourseEntity enrollment) {
        return scope.isCourse()
                ? movements.sumCourseXpBySource(enrollment.getCourseCohortId(), enrollment.getStudentId(),
                        XpSourceType.MARKET_CHEST)
                : 0L;
    }
}
