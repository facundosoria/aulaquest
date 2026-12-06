package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryUnavailableException;
import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.dtos.HealthDtos.Lives;
import com.utn.tpi.roadmap.dtos.HealthDtos.Progress;
import com.utn.tpi.roadmap.dtos.HealthDtos.Streak;
import com.utn.tpi.roadmap.dtos.HealthDtos.StudentHealth;
import com.utn.tpi.roadmap.dtos.HealthDtos.Xp;
import com.utn.tpi.roadmap.dtos.LevelDtos.StudentLevel;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/** Compone la salud del alumno sin duplicar la propiedad de cada dominio. */
@Service
@RequiredArgsConstructor
public class StudentHealthService {

    /** Escala para representar el avance como porcentaje. */
    private static final double PERCENTAGE_SCALE = 100.0;

    /** Consulta el avance, XP y racha del alumno sin invocar Accounting. */
    private final NodeProgressService progress;

    /** Resuelve el nivel actual a partir de la curva PAR-09. */
    private final LevelService levels;

    /** Consulta las vidas vigentes en Accounting. */
    private final InventoryClient inventory;

    /** Obtiene salud; solo fallas técnicas de Accounting degradan vidas a null.
     * @param ref roadmap principal
     * @param studentId alumno consultado
     * @param groupSectionIds unidades por comisión
     * @param studentView aplica visibilidad
     * @return resumen de salud */
    public StudentHealth healthFor(RoadmapRef ref, UUID studentId, Set<UUID> groupSectionIds,
                                   boolean studentView) {
        NodeProgressService.HealthSummary summary = progress.healthSummary(ref, studentId, groupSectionIds,
                studentView);
        StudentLevel level = levels.levelForXp(ref.courseCohortId(), summary.xpTotal());
        StudentLives studentLives = livesOf(ref.courseCohortId(), studentId);
        Lives lives = studentLives == null ? null : new Lives(studentLives.currentLives(), summary.recoveryPending());
        Streak streak = summary.streak() == null ? null : new Streak(summary.streak().current(), summary.streak().max());
        double progressPct = summary.totalNodes() == 0 ? 0.0
                : summary.completedNodes() * PERCENTAGE_SCALE / summary.totalNodes();
        return new StudentHealth(studentId, ref.courseCohortId(), ref.requireRoadmapId(),
                new Progress(summary.completedNodes(), summary.totalNodes(), progressPct),
                new Xp(level.totalXp(), level.level(), level.currentLevelXp(), level.nextLevelXp(),
                        level.xpToNextLevel(), level.maxLevel()),
                lives, streak, Instant.now());
    }

    private StudentLives livesOf(UUID courseId, UUID studentId) {
        try {
            return inventory.fetchLives(courseId, studentId);
        } catch (InventoryUnavailableException unavailable) {
            return null;
        }
    }
}
