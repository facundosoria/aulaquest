package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.BadgeAwardEntity;
import com.utn.tpi.roadmap.entities.BadgeEntity;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.models.BadgeCriterion;
import com.utn.tpi.roadmap.models.BadgeType;
import com.utn.tpi.roadmap.repositories.BadgeAwardRepository;
import com.utn.tpi.roadmap.repositories.BadgeRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.services.recovery.CourseEventSink;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Evaluador de criterios de insignia (HU-21, T-21.1). Corre dentro de la
 * transacción del resultado, con la fila del alumno bloqueada, y otorga cada
 * insignia una sola vez: salta las que ya tiene, aun dadas de baja.
 */
@Slf4j
@SuppressWarnings("PMD.CommentSize")
@Service
@RequiredArgsConstructor
public class BadgeEvaluator {

    /** Catálogo de insignias. */
    private final BadgeRepository badges;

    /** Insignias otorgadas. */
    private final BadgeAwardRepository awards;

    /** Chequeos por criterio. */
    private final BadgeCriteriaChecks checks;

    /** Aviso BADGE_AWARDED por outbox (T-21.2). */
    private final BadgeEventService badgeEvents;

    /** Nodos, para guardar con qué nombre se ganó una insignia de nodo. */
    private final NodeRepository nodes;

    /** Matrículas: LIFE_RECOVERED llega fuera de una transacción de resultado. */
    private final StudentCourseRepository studentCourses;

    /** Aviso por SSE al staff del curso (#508); ausente en tests que no lo ejercitan. */
    @Autowired(required = false)
    private CourseEventSink events = CourseEventSink.NONE;

    /**
     * Otorga las insignias de la cohorte que el alumno cumple y todavía no tiene.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId alumno
     * @param totalXp XP del alumno después del resultado
     * @param attemptNumber número de intento del Motor; null si no lo informó
     * @param passed si el intento aprobó (T-30.4)
     * @return ids de las insignias otorgadas ahora
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<UUID> awardEarned(UUID courseCohortId, UUID studentId, long totalXp,
                                  Integer attemptNumber, boolean passed) {
        return awardMatching(courseCohortId, studentId,
                badge -> meets(badge, courseCohortId, studentId, totalXp, attemptNumber, passed));
    }

    /**
     * Otorga solo las insignias de umbral de XP ({@code MIN_XP} y
     * {@code LEVEL_REACHED}) para un XP que no viene de un intento, como el
     * premio de un cofre de Mercado (DEC-033, #476): no hay nodo, nota ni
     * número de intento que evaluar, y el XP comprado no es avance académico.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId alumno
     * @param totalXp XP del curso después de acreditar
     * @return ids de las insignias otorgadas ahora
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<UUID> awardXpThresholds(UUID courseCohortId, UUID studentId, long totalXp) {
        return awardMatching(courseCohortId, studentId, badge -> switch (badge.getCriterion()) {
            case MIN_XP -> checks.hasMinXp(totalXp, badge.getCriterionValue());
            case LEVEL_REACHED -> checks.hasReachedLevel(courseCohortId, totalXp, badge.getCriterionValue());
            case null, default -> false;
        });
    }

    /**
     * Otorga la insignia de bienvenida cuando se cierra aprobado el desafio tutorial del IDE. Es la unica
     * insignia que ese cierre puede dar: no corre el resto de los criterios, para que un tutorial no
     * regale "A la primera" ni "Pionero". Una sola vez por alumno y cohorte, aun dada de baja.
     * @param courseCohortId cohorte
     * @param studentId alumno que cerro el tutorial
     * @return ids de las insignias otorgadas ahora
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<UUID> awardIdeTutorial(UUID courseCohortId, UUID studentId) {
        return awardMatching(courseCohortId, studentId,
                badge -> badge.getCriterion() == BadgeCriterion.IDE_TUTORIAL_COMPLETED);
    }

    /**
     * Awards active badges tied to the node that was completed just now. It is
     * intentionally called only for a first completion, so creating a badge
     * later never awards it retroactively when content is opened again.
     * @param courseCohortId course cohort
     * @param studentId student who completed the node
     * @param nodeId node completed for the first time
     * @return identifiers awarded by this completion
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<UUID> awardForCompletedNode(UUID courseCohortId, UUID studentId, UUID nodeId) {
        return awardMatching(courseCohortId, studentId,
                badge -> nodeId.equals(badge.getNodeId())
                        && (badge.getCriterion() == null
                            || badge.getCriterion() == BadgeCriterion.SPECIFIC_MANDATORY_NODE)
                        && checks.completedNodeAfter(studentId, nodeId, badge.getCreatedAt()));
    }

    /**
     * Awards LIFE_RECOVERED when Accounting credits a recovery challenge;
     * T-30.5 opens its own transaction and locks the enrollment like a
     * challenge result. Awards once; missing enrollment does not award.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId alumno que recuperó una vida
     * @return ids de las insignias otorgadas ahora
     */
    @Transactional
    public List<UUID> awardLifeRecovered(UUID courseCohortId, UUID studentId) {
        if (studentCourses.findWithLockByCourseCohortIdAndStudentId(courseCohortId, studentId).isEmpty()) {
            log.debug("Sin matrícula para curso {} y alumno {}: no se otorga LIFE_RECOVERED",
                    courseCohortId, studentId);
            return List.of();
        }
        return awardMatching(courseCohortId, studentId,
                badge -> badge.getCriterion() == BadgeCriterion.LIFE_RECOVERED);
    }

    /**
     * Evalúa solo MAX_STREAK tras confirmar una actividad, con lock de matrícula.
     * @param courseCohortId cohorte de la actividad
     * @param studentId alumno que realizó la actividad
     * @return premios nuevos; una matrícula ausente o inactiva no recibe premios
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public List<UUID> awardActivityStreak(UUID courseCohortId, UUID studentId) {
        if (studentCourses.findWithLockByCourseCohortIdAndStudentId(courseCohortId, studentId)
                .filter(StudentCourseEntity::isActive).isEmpty()) {
            return List.of();
        }
        return awardMatching(courseCohortId, studentId,
                badge -> badge.getCriterion() == BadgeCriterion.MAX_STREAK
                        && checks.hasMaxStreak(courseCohortId, studentId, badge.getCriterionValue()));
    }

    /**
     * Recorre el catálogo visible y otorga las insignias que cumplen el criterio
     * y el alumno todavía no tiene. Debe correr dentro de una transacción.
     * @param courseCohortId cohorte
     * @param studentId alumno
     * @param criterion condición de la insignia
     * @return ids de las insignias otorgadas ahora
     */
    private List<UUID> awardMatching(UUID courseCohortId, UUID studentId, Predicate<BadgeEntity> criterion) {
        Set<UUID> owned = new HashSet<>();
        UUID organizationId = OrganizationContext.requireCurrent();
        awards.findBadgeIdsIncludingDeleted(courseCohortId, studentId, organizationId)
                .forEach(id -> owned.add(UUID.fromString(id)));
        List<UUID> awarded = new ArrayList<>();
        for (BadgeEntity badge : badges.findActiveForOrganization(organizationId, courseCohortId)) {
            if (!owned.contains(badge.getId()) && criterion.test(badge)) {
                NodeEntity node = badge.getNodeId() == null ? null : nodes.findById(badge.getNodeId()).orElse(null);
                awards.save(BadgeAwardEntity.builder()
                        .courseCohortId(courseCohortId)
                        .studentId(studentId)
                        .badgeId(badge.getId())
                        .awardedAt(Instant.now())
                        // El nodo puede borrarse después: la insignia ganada conserva cómo se llamaba.
                        .nodeName(node == null ? null : node.getName())
                        .unitName(node == null ? null : node.getSection().getName())
                        .build());
                badgeEvents.badgeAwarded(courseCohortId, studentId, badge.getId());
                awarded.add(badge.getId());
            }
        }
        if (!awarded.isEmpty()) {
            events.badgesChanged(courseCohortId, CourseEventSink.AWARDED, null, studentId);
        }
        return awarded;
    }

    /**
     * Si el alumno la cumple. PER_NODE sin criterio: superar su nodo.
     * @param badge insignia del catálogo
     * @param courseCohortId cohorte
     * @param studentId alumno
     * @param totalXp XP del alumno
     * @param attemptNumber número de intento del Motor; null si no lo informó
     * @param passed si el intento aprobó
     * @return true si cumple
     */
    private boolean meets(BadgeEntity badge, UUID courseCohortId, UUID studentId, long totalXp,
                          Integer attemptNumber, boolean passed) {
        if (badge.getCriterion() == null) {
            return badge.getType() == BadgeType.PER_NODE
                    && checks.completedNodeAfter(studentId, badge.getNodeId(), badge.getCreatedAt());
        }
        return switch (badge.getCriterion()) {
            case MIN_XP -> checks.hasMinXp(totalXp, badge.getCriterionValue());
            case LEVEL_REACHED -> checks.hasReachedLevel(courseCohortId, totalXp, badge.getCriterionValue());
            case SPECIFIC_MANDATORY_NODE -> badge.getNodeId() == null
                    ? checks.completedMandatoryNode(courseCohortId, studentId)
                    : checks.completedNodeAfter(studentId, badge.getNodeId(), badge.getCreatedAt());
            case OPTIONAL_NODE_COMPLETED -> checks.completedOptionalNode(courseCohortId, studentId);
            case SECTION_IN_ONE_DAY -> checks.completedSectionInOneDay(courseCohortId, studentId);
            case FIRST_ON_NODE -> checks.firstOnSomeNode(courseCohortId, studentId);
            case ZONE_P90 -> checks.inEliteZone(courseCohortId, studentId, badge.getCriterionValue());
            case SECTION_NO_LIVES_LOST -> checks.completedSectionWithoutLostLives(courseCohortId, studentId);
            case NODE_NO_RETRIES -> passed && attemptNumber != null && attemptNumber == 1;
            case LIFE_RECOVERED -> false;
            case MAX_STREAK -> checks.hasMaxStreak(courseCohortId, studentId, badge.getCriterionValue());
            // Solo la otorga el cierre de un tutorial (awardIdeTutorial): un resultado comun nunca la cumple.
            case IDE_TUTORIAL_COMPLETED -> false;
            default -> false;
        };
    }
}
