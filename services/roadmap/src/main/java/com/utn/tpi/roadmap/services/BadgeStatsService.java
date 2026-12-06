package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.dtos.BadgeDtos.BadgeStat;
import com.utn.tpi.roadmap.repositories.BadgeAwardRepository;
import com.utn.tpi.roadmap.repositories.BadgeRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Estadísticas de insignias para el profesor: cuántos alumnos ganaron cada una.
 */
@Service
@RequiredArgsConstructor
public class BadgeStatsService {

    /** Catálogo de insignias. */
    private final BadgeRepository badges;

    /** Premios, para contar cuántos alumnos ganaron cada insignia. */
    private final BadgeAwardRepository awards;

    /** Alumnos matriculados, para el total. */
    private final StudentCourseRepository students;

    /**
     * Cuántos alumnos ganaron cada insignia del curso (las apagadas incluidas).
     * @param courseCohortId cohorte
     * @return una fila por insignia visible, con 0 si nadie la ganó
     */
    @Transactional(readOnly = true)
    public List<BadgeStat> stats(UUID courseCohortId) {
        Map<UUID, Long> earned = new HashMap<>();
        for (Object[] row : awards.countAwardsByBadge(courseCohortId)) {
            earned.put((UUID) row[0], (Long) row[1]);
        }
        long total = students.countByCourseCohortIdAndActiveTrue(courseCohortId);
        return badges.findByCourseCohortIdIsNullOrCourseCohortId(courseCohortId).stream()
                .map(b -> new BadgeStat(b.getId(), earned.getOrDefault(b.getId(), 0L), total))
                .toList();
    }
}
