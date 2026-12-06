package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.dtos.BadgeDtos.StudentBadge;
import com.utn.tpi.roadmap.dtos.BadgeDtos.StudentBadges;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.entities.BadgeAwardEntity;
import com.utn.tpi.roadmap.entities.BadgeEntity;
import com.utn.tpi.roadmap.repositories.BadgeAwardRepository;
import com.utn.tpi.roadmap.repositories.BadgeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Insignias ganadas y pendientes de un alumno (HU-22, T-22.1).
 */
@Service
@RequiredArgsConstructor
public class StudentBadgeService {

    /** Matrícula activa con fallback pull contra Courses (HU-48, T9). */
    private final EnrollmentResolver enrollmentResolver;

    /** Catálogo de insignias. */
    private final BadgeRepository badges;

    /** Insignias otorgadas. */
    private final BadgeAwardRepository awards;

    /**
     * Ganadas con su fecha y pendientes con su criterio, en la cohorte.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId alumno consultado
     * @return las dos listas; vacías si no hay insignias
     */
    public StudentBadges badgesOf(UUID courseCohortId, UUID studentId) {
        enrollmentResolver.requireEnrolled(courseCohortId, studentId);
        UUID organizationId = OrganizationContext.requireCurrent();
        Map<UUID, BadgeAwardEntity> awardOf = awards.findByCourseCohortIdAndStudentId(courseCohortId, studentId).stream()
                .collect(Collectors.toMap(BadgeAwardEntity::getBadgeId, Function.identity()));
        List<BadgeEntity> catalog = badges.findActiveForOrganization(organizationId, courseCohortId);
        Set<UUID> visibleIds = catalog.stream().map(BadgeEntity::getId).collect(Collectors.toSet());
        List<StudentBadge> earned = new ArrayList<>();
        List<StudentBadge> pending = new ArrayList<>();
        for (BadgeEntity badge : catalog) {
            BadgeAwardEntity award = awardOf.get(badge.getId());
            if (award == null) {
                pending.add(StudentBadge.pending(badge));
            } else {
                earned.add(StudentBadge.of(badge, award));
            }
        }
        // Una insignia dada de baja ya no está en el catálogo visible, pero si el
        // alumno la ganó antes sigue en su perfil (HU-20, T-30.2; DEC-005).
        Set<UUID> missing = awardOf.keySet().stream().filter(id -> !visibleIds.contains(id))
                .collect(Collectors.toSet());
        if (!missing.isEmpty()) {
            for (BadgeEntity badge : badges.findAllByIdIncludingDeletedForOrganizationAndCourse(
                    missing, organizationId, courseCohortId)) {
                earned.add(StudentBadge.of(badge, awardOf.get(badge.getId())));
            }
        }
        earned.sort(Comparator.comparing(StudentBadge::getAwardedAt).reversed());
        pending.sort(Comparator.comparing(StudentBadge::getName));
        return new StudentBadges(List.copyOf(earned), List.copyOf(pending));
    }
}
