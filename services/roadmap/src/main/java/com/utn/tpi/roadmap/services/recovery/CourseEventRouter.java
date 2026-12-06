package com.utn.tpi.roadmap.services.recovery;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.UUID;

/**
 * Reparte los avisos del curso (#508). El staff recibe todo por su stream. Los alumnos reciben solo lo que no
 * revela datos de otros: que el ranking cambió, que cambió el catálogo de insignias, y que ellos ganaron una
 * insignia. Los avisos a alumnos no llevan ids ni datos del recurso.
 * <p>
 * {@code @Primary} es lo que hace que quienes inyectan {@link CourseEventSink} (por ejemplo
 * {@code BadgeEvaluator}, {@code RoadmapManagementService} y {@code BadgeCatalogService}) reciban este router y no
 * {@code RecoveryStreamService}, que también lo implementa y solo conoce al staff.
 */
@Primary
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class CourseEventRouter implements CourseEventSink {

    /** Stream del profesor dueño y el staff. */
    private final RecoveryStreamService staff;

    /** Stream de los alumnos matriculados. */
    private final StudentStreamService students;

    /**
     * Publica al staff y, si corresponde, a los alumnos del curso.
     * @param courseCohortId cohorte
     * @param event nombre del evento
     * @param payload datos
     */
    @Override
    public void publish(UUID courseCohortId, String event, Object payload) {
        staff.publish(courseCohortId, event, payload);
        if (courseCohortId == null) {
            return;
        }
        if (PROGRESS_CHANGED.equals(event)) {
            whenCommitted(() -> students.publishRankingChanged(courseCohortId));
        } else if (BADGES_CHANGED.equals(event) && payload instanceof BadgesChanged badges) {
            routeBadges(courseCohortId, badges);
        }
    }

    private void routeBadges(UUID courseCohortId, BadgesChanged badges) {
        if (AWARDED.equals(badges.change()) && badges.studentId() != null) {
            whenCommitted(() -> students.publishToStudent(courseCohortId, badges.studentId(), BADGES_CHANGED,
                    new BadgesChanged(AWARDED, null, null)));
        } else if (CATALOG.equals(badges.change())) {
            whenCommitted(() -> students.publishToCourse(courseCohortId, BADGES_CHANGED,
                    new BadgesChanged(CATALOG, null, null)));
        }
    }

    /**
     * Corre la acción al confirmar la transacción actual, o en el acto si no hay.
     * @param action lo que se manda a los alumnos
     */
    private static void whenCommitted(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }
}
