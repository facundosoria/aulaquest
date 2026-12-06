package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.accounting.LostLivesClient;
import com.utn.tpi.roadmap.clients.accounting.LostLivesUnavailableException;
import com.utn.tpi.roadmap.clients.backoffice.ParUnavailableException;
import com.utn.tpi.roadmap.common.time.StudentZone;
import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.entities.ContentReadingEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.models.Node;
import com.utn.tpi.roadmap.models.RankingEntry;
import com.utn.tpi.roadmap.models.RankingZone;
import com.utn.tpi.roadmap.models.Section;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.ContentReadingRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Un chequeo por criterio de insignia (HU-21, T-21.1): solo responde si se
 * cumple, con los datos que Roadmap ya tiene. No otorga nada.
 */
@Slf4j
@SuppressWarnings("PMD.CommentSize")
@Service
@RequiredArgsConstructor
public class BadgeCriteriaChecks {

    /** Día calendario de los alumnos: de 00:00 a 23:59 en Argentina. */
    private static final ZoneId STUDENTS_ZONE = StudentZone.ID;

    /** Inscriptos mínimos para premiar un porcentaje del ranking, igual que las zonas. */
    private static final int ELITE_MIN_STUDENTS = 10;

    /** Escala de un porcentaje. */
    private static final int PERCENT = 100;

    /** Nodos superados. */
    private final CompletedNodeRepository completedNodes;

    /** Nodos de contenido leídos. */
    private final ContentReadingRepository contentReadings;

    /** Roadmap de la cohorte, con sus secciones y nodos vigentes. */
    private final RoadmapRepository roadmaps;

    /** Parámetros efectivos de la cohorte, con fallback global. */
    private final EffectiveCourseParameterService parameters;

    /** Ranking de la cohorte, con puesto y zona (HU-24). */
    private final RankingService ranking;

    /** Vidas perdidas históricas de Accounting (T-25.2), para la sección perfecta. */
    private final LostLivesClient lostLives;

    /** Racha de días con actividad (HU-73, T-73.2). */
    private final StreakService streaks;

    /**
     * MIN_XP: el XP total llega al mínimo.
     * @param totalXp XP del alumno en la cohorte
     * @param minXp mínimo de la insignia
     * @return true si alcanza el mínimo
     */
    public boolean hasMinXp(long totalXp, Integer minXp) {
        return minXp != null && totalXp >= minXp;
    }

    /**
     * LEVEL_REACHED: el nivel según PAR-09 llega al pedido. Sin curva, no otorga.
     * @param courseCohortId cohorte del curso
     * @param totalXp XP del alumno en la cohorte
     * @param level nivel de la insignia
     * @return true si alcanza el nivel
     */
    public boolean hasReachedLevel(UUID courseCohortId, long totalXp, Integer level) {
        if (level == null) {
            return false;
        }
        try {
            return LevelService.resolve(totalXp, parameters.levelCurve(courseCohortId)).level() >= level;
        } catch (ParUnavailableException e) {
            log.warn("Sin curva PAR-09, no se evalúa LEVEL_REACHED: {}", e.getMessage());
            return false;
        }
    }

    /**
     * Checks that the first completion happened while the badge already existed.
     * This prevents a later challenge result from awarding a badge created after
     * the student had completed its node.
     * @param studentId student
     * @param nodeId badge node
     * @param badgeCreatedAt badge creation time
     * @return true only for a non-retroactive completion
     */
    public boolean completedNodeAfter(UUID studentId, UUID nodeId, Instant badgeCreatedAt) {
        if (nodeId == null) {
            return false;
        }
        Instant challengeAt = completedNodes.findByStudentIdAndNodeId(studentId, nodeId)
                .map(CompletedNodeEntity::getCompletedAt).orElse(null);
        Instant contentAt = contentReadings.findByStudentIdAndNodeId(studentId, nodeId)
                .map(ContentReadingEntity::getReadAt).orElse(null);
        Instant completedAt = challengeAt == null ? contentAt
                : contentAt == null || challengeAt.isBefore(contentAt) ? challengeAt : contentAt;
        return completedAt != null && (badgeCreatedAt == null || !completedAt.isBefore(badgeCreatedAt));
    }

    /**
     * OPTIONAL_NODE_COMPLETED: superó al menos un nodo opcional de la cohorte.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId alumno
     * @return true si superó alguno
     */
    public boolean completedOptionalNode(UUID courseCohortId, UUID studentId) {
        return completedNodes.countCompleted(courseCohortId, studentId, false) > 0;
    }

    /**
     * Sin nodo puntual ("Primeros pasos"): superó cualquier obligatorio.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId alumno
     * @return true si superó alguno
     */
    public boolean completedMandatoryNode(UUID courseCohortId, UUID studentId) {
        return completedNodes.countCompleted(courseCohortId, studentId, true) > 0;
    }

    /**
     * SECTION_IN_ONE_DAY: completó una sección entera en un mismo día (T-21.3).
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId alumno
     * @return true si alguna sección de la cohorte lo cumple
     */
    public boolean completedSectionInOneDay(UUID courseCohortId, UUID studentId) {
        return roadmaps.findByCourseCohortIdAndPrimaryTrue(courseCohortId).map(RoadmapEntity::toModel)
                .map(roadmap -> roadmap.getSections().stream()
                        .anyMatch(section -> sectionInOneDay(section, studentId)))
                .orElse(false);
    }

    /**
     * SECTION_NO_LIVES_LOST: completó una sección entera y no perdió vidas
     * (T-30.3). Accounting expone el histórico del curso, no de la sección, así
     * que se exige cero vidas perdidas en el curso. Si Accounting no responde,
     * no se otorga: el próximo resultado lo vuelve a evaluar.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId alumno
     * @return true si tiene una sección completa y cero vidas perdidas
     */
    public boolean completedSectionWithoutLostLives(UUID courseCohortId, UUID studentId) {
        if (!hasCompletedSection(courseCohortId, studentId)) {
            return false;
        }
        try {
            Integer lost = lostLives.lostLivesOf(courseCohortId).get(studentId);
            return lost != null && lost == 0;
        } catch (LostLivesUnavailableException ex) {
            log.warn("Sin vidas perdidas de Accounting, no se evalúa SECTION_NO_LIVES_LOST: {}", ex.getMessage());
            return false;
        }
    }

    /**
     * FIRST_ON_NODE: fue el primero de la cohorte en superar algún nodo (T-21.3).
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId alumno
     * @return true si fue primero, o empatado, en al menos un nodo
     */
    public boolean firstOnSomeNode(UUID courseCohortId, UUID studentId) {
        return completedNodes.countFirstCompleted(courseCohortId, studentId) > 0;
    }

    /**
     * ZONE_P90: está en el decil superior del ranking de la cohorte (T-21.6).
     * Con menos de 10 inscriptos no hay zonas y no se otorga. Usa el ranking
     * local: corre con el lock del alumno tomado y no debe esperar a Accounting.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId alumno
     * @return true si su fila del ranking está en P90
     */
    public boolean inEliteZone(UUID courseCohortId, UUID studentId) {
        return inEliteZone(courseCohortId, studentId, null);
    }

    /**
     * ZONE_P90 con porcentaje propio: está en el X % superior del ranking (por XP).
     * Sin porcentaje es la zona P90 de siempre (10 %). Con menos de 10
     * inscriptos no se otorga, igual que las zonas.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId alumno
     * @param topPercent porcentaje superior pedido por la insignia; null = P90
     * @return true si su puesto entra en ese porcentaje
     */
    public boolean inEliteZone(UUID courseCohortId, UUID studentId, Integer topPercent) {
        List<RankingEntry> rows = ranking.localRankingOf(courseCohortId);
        if (topPercent == null) {
            return rows.stream()
                    .anyMatch(row -> row.studentId().equals(studentId) && row.zone() == RankingZone.P90);
        }
        // Mismo corte entero que el P90 (decileSize): con 10 % da el mismo puesto.
        int cutoff = Math.max(1, rows.size() * topPercent / PERCENT);
        return rows.size() >= ELITE_MIN_STUDENTS && rows.stream()
                .anyMatch(row -> row.studentId().equals(studentId) && row.position() <= cutoff);
    }

    /**
     * MAX_STREAK: la racha máxima del historial llega al mínimo (HU-73, T-73.4).
     * Usa la máxima, no la vigente: una racha cortada no pierde el logro.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId alumno
     * @param minStreak racha mínima de la insignia; null no otorga
     * @return true si la racha máxima alcanza el mínimo
     */
    public boolean hasMaxStreak(UUID courseCohortId, UUID studentId, Integer minStreak) {
        return minStreak != null && streaks.view(studentId, courseCohortId).max() >= minStreak;
    }

    /**
     * La sección cuenta sus desafíos disponibles: el contenido no genera
     * completado, el examen no se inicia y un no disponible no se puede hacer.
     * @param section sección con sus nodos vigentes
     * @param studentId alumno
     * @return true si los superó todos el mismo día; false si no tiene ninguno
     */
    private boolean sectionInOneDay(Section section, UUID studentId) {
        Set<UUID> challenges = challengeIds(section);
        if (challenges.isEmpty()) {
            return false;
        }
        List<CompletedNodeEntity> done = completedChallenges(studentId, challenges);
        boolean allDone = done.stream().map(CompletedNodeEntity::getNodeId).distinct().count() == challenges.size();
        return allDone && done.stream()
                .map(completed -> LocalDate.ofInstant(completed.getCompletedAt(), STUDENTS_ZONE))
                .distinct()
                .count() == 1;
    }

    /**
     * Si el alumno completó todos los desafíos disponibles de la sección.
     * @param section sección con sus nodos vigentes
     * @param studentId alumno
     * @return true si no falta ninguno; false si no tiene desafíos
     */
    private boolean completedSection(Section section, UUID studentId) {
        Set<UUID> challenges = challengeIds(section);
        return !challenges.isEmpty()
                && completedChallenges(studentId, challenges).stream()
                        .map(CompletedNodeEntity::getNodeId)
                        .distinct()
                        .count() == challenges.size();
    }

    /**
     * Si el alumno tiene al menos una sección completa entre los roadmaps
     * vigentes de la cohorte (principal y adicionales).
     * @param courseCohortId cohorte
     * @param studentId alumno
     * @return true si alguna sección está completa
     */
    private boolean hasCompletedSection(UUID courseCohortId, UUID studentId) {
        return roadmaps.findAllByCourseCohortId(courseCohortId).stream()
                .filter(roadmap -> !roadmap.isArchived())
                .map(RoadmapEntity::toModel)
                .flatMap(roadmap -> roadmap.getSections().stream())
                .anyMatch(section -> completedSection(section, studentId));
    }

    /**
     * Desafíos iniciables de la sección: el contenido no genera completado y un
     * desafío o examen sin desafío asociado tampoco, porque no se puede rendir.
     * @param section sección con sus nodos vigentes
     * @return ids de los desafíos que cuentan
     */
    private Set<UUID> challengeIds(Section section) {
        return section.getNodes().stream()
                .filter(node -> node.isStartable()
                        && node.isAvailable() && node.isChallengePublished())
                .map(Node::getId)
                .collect(Collectors.toSet());
    }

    /**
     * Nodos superados por el alumno entre los desafíos pedidos.
     * @param studentId alumno
     * @param challenges desafíos de la sección
     * @return las filas de completados
     */
    private List<CompletedNodeEntity> completedChallenges(UUID studentId, Set<UUID> challenges) {
        return completedNodes.findByStudentIdAndNodeIdIn(studentId, challenges);
    }
}
