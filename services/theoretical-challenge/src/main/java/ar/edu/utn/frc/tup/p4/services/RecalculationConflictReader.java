package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.corrections.RecalculationConflictResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.TotalGradeConflictResponse;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRevisionRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRevisionRepository.ConflictRow;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** HU53, CI-70/CI-75: permite descubrir y resolver conflictos sin revelar la entrega del alumno. */
@Service
@RequiredArgsConstructor
public class RecalculationConflictReader {

    /** Permisos de lectura del curso. */
    private final ContentAccessGuard access;

    /** La consulta aplica pertenencia y baja logica en cada tabla. */
    private final EvaluationRevisionRepository preparations;
    /** Lector de candidatos ya persistidos, sin recalcular ni mutar. */
    private final RecalculationScorer scorer;

    /** Consolida el candidato de nota total para mostrar las dos opciones. */
    private final GradeConsolidator consolidator;

    /**
     * O-6: deja ver ajustes totales en conflicto por intento, sin identificar al alumno. Una fila por intento:
     * la preparacion mas nueva, que es la que resuelve el endpoint.
     * @param organizationId HU112: caller organization
     * @param teacherId docente del gateway
     * @return nota manual vigente y candidata calculada por intento
     */
    public List<TotalGradeConflictResponse> totalGradeConflicts(final UUID organizationId, final String teacherId) {
        return totalGradeConflicts(organizationId, teacherId, null);
    }

    /**
     * O-6 con curso: sin curso, lo propio que no es de ningun curso; con curso, lo que ve cualquier lector del curso.
     * @param organizationId HU112: caller organization
     * @param teacherId docente del gateway
     * @param cohortId curso opcional
     * @return nota manual vigente y candidata calculada por intento
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<TotalGradeConflictResponse> totalGradeConflicts(final UUID organizationId, final String teacherId,
                                                                final UUID cohortId) {
        access.requireCourseReader(organizationId, cohortId, teacherId);
        final Map<UUID, TotalGradeConflictResponse> result = new LinkedHashMap<>();
        final List<EvaluationRevisionRepository.TotalGradeConflictRow> rows = cohortId == null
                ? preparations.findTotalGradeConflictsOf(organizationId, teacherId)
                : preparations.findTotalGradeConflictsInCourse(organizationId, cohortId);
        for (final EvaluationRevisionRepository.TotalGradeConflictRow row : rows) {
            if (!result.containsKey(row.attemptId())) {
                result.put(row.attemptId(), totalGradeResponse(row));
            }
        }
        return List.copyOf(result.values());
    }

    /**
     * Calcula la nota candidata de un conflicto de nota total.
     * @param row la preparacion en conflicto
     * @return la respuesta con la nota manual y la calculada
     */
    private TotalGradeConflictResponse totalGradeResponse(final EvaluationRevisionRepository.TotalGradeConflictRow row) {
        final var items = scorer.read(row.itemsSnapshot()).stream()
                .map(score -> new EvaluationItemEntity(null,
                        score.contentItemId(), score.assigned(), score.obtained())).toList();
        return new TotalGradeConflictResponse(row.attemptId(), row.contentId(), row.currentGrade(),
                consolidator.consolidate(items).total(), row.gradeScale());
    }

    /**
     * Agrupa los conflictos por correccion anonima y conserva el maximo mas restrictivo.
     * @param organizationId HU112: the caller's organization
     * @param teacherId docente del gateway
     * @return preguntas que requieren ajustar un puntaje por HU34
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<RecalculationConflictResponse> conflicts(final UUID organizationId, final String teacherId) {
        return conflicts(organizationId, teacherId, null);
    }

    /**
     * Consulta acotada al curso autorizado.
     * @param organizationId HU112: the caller's organization
     * @param teacherId identidad
     * @param cohortId curso opcional
     * @return resultado de la consulta
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<RecalculationConflictResponse> conflicts(final UUID organizationId, final String teacherId,
                                                         final UUID cohortId) {
        access.requireCourseReader(organizationId, cohortId, teacherId);
        final Map<UUID, List<RecalculationScorer.Score>> snapshots = new HashMap<>();
        final Map<UUID, RecalculationConflictResponse> conflicts = new LinkedHashMap<>();
        final List<ConflictRow> rows = cohortId == null
                ? preparations.findConflictsOf(organizationId, teacherId)
                : preparations.findConflictsInCourse(organizationId, cohortId);
        for (final ConflictRow row : rows) {
            final List<RecalculationScorer.Score> scores = snapshots.computeIfAbsent(row.preparationId(),
                    ignored -> scorer.read(row.itemsSnapshot()));
            scores.stream().filter(score -> score.contentItemId().equals(row.contentItemId())
                            && score.obtained() != null && score.obtained().compareTo(score.assigned()) > 0)
                    .findFirst().ifPresent(score -> {
                        final RecalculationConflictResponse previous = conflicts.get(row.correctionId());
                        if (previous == null || score.assigned().compareTo(previous.pendingPoints()) < 0) {
                            conflicts.put(row.correctionId(), response(row, score));
                        }
                    });
        }
        return List.copyOf(conflicts.values());
    }

    private static RecalculationConflictResponse response(final ConflictRow row, final RecalculationScorer.Score score) {
        return new RecalculationConflictResponse(row.correctionId(), row.contentId(), row.statement(), row.pointsObtained(),
                row.currentPoints(), score.assigned(), row.gradeScale());
    }
}
