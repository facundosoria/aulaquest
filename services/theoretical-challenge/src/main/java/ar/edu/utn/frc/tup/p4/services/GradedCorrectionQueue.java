package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.corrections.PendingCorrectionResponse;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository.PendingRow;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository.ScoreRow;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * HU123 - La cola de correccion con las respuestas que el profesor ya corrigio, cada una en su lugar y con su nota
 * y su devolucion, para que vea su avance y cada respuesta conserve su numero.
 *
 * <p>Solo entran las corregidas de los contenidos que todavia tienen algo pendiente: la cola es de lo que falta
 * corregir, y un contenido corregido entero sale de ella como siempre. Tampoco entran las de una entrega con el
 * plazo de correccion vencido (HU82). Sigue sin ningun dato del alumno ni del intento (HU56). Vive aparte de
 * {@link ManualCorrectionService}, que arma cada respuesta igual que en la cola de siempre.</p>
 */
@Service
@RequiredArgsConstructor
public class GradedCorrectionQueue {

    /** Permisos de lectura del curso. */
    private final ContentAccessGuard access;

    /** Las filas de la cola y la nota de cada una. */
    private final ManualCorrectionRepository corrections;

    /** Arma cada respuesta como la cola de siempre (HU36-CA1). */
    private final ManualCorrectionService queue;

    /** El reloj de la consulta: lo que ya vencio no entra (HU82). */
    private final Clock clock;

    /**
     * La cola del profesor con las ya corregidas en su lugar, de la mas antigua a la mas nueva.
     *
     * @param organizationId HU112: the caller's organization
     * @param teacherId el profesor que trajo el gateway
     * @return la cola, con {@code current_score} y {@code teacher_feedback} en las corregidas
     */
    @Transactional(readOnly = true)
    public List<PendingCorrectionResponse> pendingWithGraded(final UUID organizationId, final String teacherId) {
        return pendingWithGraded(organizationId, teacherId, null);
    }

    /**
     * Consulta acotada al curso autorizado.
     * @param organizationId HU112: the caller's organization
     * @param teacherId identidad
     * @param cohortId curso opcional
     * @return resultado de la consulta
     */
    @Transactional(readOnly = true)
    public List<PendingCorrectionResponse> pendingWithGraded(final UUID organizationId, final String teacherId,
                                                             final UUID cohortId) {
        access.requireCourseReader(organizationId, cohortId, teacherId);
        final Instant now = clock.instant();
        final List<PendingRow> rows = cohortId == null
                ? corrections.findQueueWithGradedOf(organizationId, teacherId, now)
                : corrections.findQueueWithGradedInCourse(organizationId, cohortId, now);
        if (rows.isEmpty()) {
            return List.of();
        }
        final Map<UUID, BigDecimal> graded = gradedScores(
                corrections.findScoresOf(rows.stream().map(PendingRow::id).toList()));
        return queue.responsesOf(ofContentsStillPending(rows, graded), graded, now);
    }

    /**
     * La nota de cada respuesta ya corregida.
     *
     * @param scores la nota actual de cada respuesta de la cola, nula si espera nota
     * @return la nota por id, solo de las corregidas
     */
    private static Map<UUID, BigDecimal> gradedScores(final List<ScoreRow> scores) {
        return scores.stream()
                .filter(score -> score.pointsObtained() != null)
                .collect(Collectors.toMap(ScoreRow::id, ScoreRow::pointsObtained));
    }

    /**
     * Las filas de los contenidos que todavia tienen alguna respuesta sin nota, en el orden de la cola.
     *
     * @param rows   la cola con las corregidas
     * @param graded la nota de las corregidas por id
     * @return las filas que quedan
     */
    private static List<PendingRow> ofContentsStillPending(final List<PendingRow> rows,
                                                           final Map<UUID, BigDecimal> graded) {
        final Set<UUID> stillPending = rows.stream()
                .filter(row -> !graded.containsKey(row.id()))
                .map(PendingRow::contentId)
                .collect(Collectors.toSet());
        return rows.stream().filter(row -> stillPending.contains(row.contentId())).toList();
    }
}
