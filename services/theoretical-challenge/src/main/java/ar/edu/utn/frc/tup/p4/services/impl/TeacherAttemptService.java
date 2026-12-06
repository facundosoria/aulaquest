package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.dtos.teacherattempts.TeacherAttemptPageResponse;
import ar.edu.utn.frc.tup.p4.dtos.teacherattempts.TeacherAttemptReviewResponse;
import ar.edu.utn.frc.tup.p4.dtos.teacherattempts.TeacherAttemptSummary;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.models.AttemptResultStatus;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.security.OrganizationGuard;
import ar.edu.utn.frc.tup.p4.services.AttemptReviewService;
import ar.edu.utn.frc.tup.p4.services.ContentAccessGuard;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * D22 - Los intentos de los alumnos de un contenido, para el profesor que es su dueno.
 *
 * <p>Reemplaza la correccion a ciegas estructural de CI-75: la entrega guarda a su alumno y el profesor puede
 * abrirla. Solo el autor del contenido, dentro de su organizacion, la ve. Un contenido ajeno, de otra
 * organizacion, dado de baja o inexistente da 404, igual que el resto del banco (HU11, D8). Un intento que
 * no es de ese contenido tambien da 404, para no confirmar que existe en otro.</p>
 */
@Service
@RequiredArgsConstructor
public class TeacherAttemptService {

    /** El tamano de pagina mas chico que se acepta. */
    static final int MIN_PAGE_SIZE = 1;

    /** El tamano de pagina mas grande que se acepta, igual que el listado de contenidos. */
    static final int MAX_PAGE_SIZE = 100;

    /** El intento no existe o no es de este contenido. */
    static final String NO_ATTEMPT = AttemptNotFoundException.MESSAGE;

    /** El contenido, con su autor y su organizacion. */
    private final ContentRepository contents;

    /** Las entregas del contenido. */
    private final EvaluationRepository evaluations;

    /** Las preguntas de la revision, las mismas que ve el alumno (HU74). */
    private final AttemptReviewService reviews;

    /** Lectura del curso del contenido, o del autor si no tiene curso. */
    private final ContentAccessGuard access;

    /**
     * Las entregas de un contenido propio, de la mas nueva a la mas vieja.
     *
     * @param organizationId la organizacion de quien llama
     * @param teacherId      el profesor que trae el gateway
     * @param contentId      el contenido
     * @param page           la pagina, desde 0
     * @param size           el tamano de pagina
     * @return la pagina de entregas, con su alumno
     * @throws ResponseStatusException 404 si el contenido no es del profesor; 400 si la pagina es invalida
     */
    @Transactional(readOnly = true)
    public TeacherAttemptPageResponse list(final UUID organizationId, final String teacherId, final UUID contentId,
                                           final int page, final int size) {
        if (page < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "page: la pagina no puede ser negativa");
        }
        if (size < MIN_PAGE_SIZE || size > MAX_PAGE_SIZE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "size: el tamano de pagina tiene que estar entre " + MIN_PAGE_SIZE + " y " + MAX_PAGE_SIZE);
        }
        PageOffsets.requireFits(page, size);
        readableContent(organizationId, teacherId, contentId);
        // El desempate por id hace que el orden no cambie entre dos pedidos con la misma hora de entrega.
        final Sort newestFirst = Sort.by(Sort.Order.desc("closedAt"), Sort.Order.desc("id"));
        final Page<TeacherAttemptSummary> found = evaluations.findByContentIdAndDeletedAtIsNull(contentId,
                        PageRequest.of(page, size, newestFirst))
                .map(evaluation -> summaryOf(evaluation));
        return new TeacherAttemptPageResponse(found.getContent(), page, size, found.getTotalElements(),
                found.getTotalPages());
    }

    /**
     * El intento de un alumno en un contenido propio, con sus respuestas, el puntaje y la clave.
     *
     * @param organizationId la organizacion de quien llama
     * @param teacherId      el profesor que trae el gateway
     * @param contentId      el contenido
     * @param attemptId      el intento del motor
     * @return la revision del intento
     * @throws ResponseStatusException 404 si el contenido no es del profesor o el intento no es de ese contenido
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public TeacherAttemptReviewResponse review(final UUID organizationId, final String teacherId,
                                               final UUID contentId, final UUID attemptId) {
        final ContentEntity content = readableContent(organizationId, teacherId, contentId);
        final EvaluationEntity evaluation = evaluations.findByDeliveryId(attemptId)
                .filter(found -> found.getDeletedAt() == null && contentId.equals(found.getContentId()))
                .orElseThrow(AttemptNotFoundException::new);
        final AttemptReviewService.TeacherReview review = reviews.reviewForTeacher(content, evaluation);
        return new TeacherAttemptReviewResponse(attemptId, evaluation.getStudentId(), review.status(),
                gradeOf(review.status(), evaluation), content.getGradeScale(), evaluation.getClosedAt(),
                review.questions(), review.annulled());
    }

    /**
     * El contenido vivo en su organizacion que el profesor ve por su curso (o por autor, sin curso). Quien no lo ve
     * recibe el mismo 404 que uno inexistente.
     *
     * @param organizationId la organizacion de quien llama
     * @param teacherId      el profesor
     * @param contentId      el contenido
     * @return el contenido
     */
    private ContentEntity readableContent(final UUID organizationId, final String teacherId, final UUID contentId) {
        final ContentEntity content = contents.findByIdAndOrganizationIdAndDeletedAtIsNull(contentId, organizationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, OrganizationGuard.NO_CONTENT));
        access.requireReader(content, teacherId);
        return content;
    }

    private static TeacherAttemptSummary summaryOf(final EvaluationEntity evaluation) {
        final AttemptResultStatus status = AttemptReviewService.statusOf(evaluation);
        return new TeacherAttemptSummary(evaluation.getDeliveryId(), evaluation.getStudentId(), status,
                gradeOf(status, evaluation), evaluation.getClosedAt());
    }

    /**
     * La nota que se muestra, con la regla de {@code result}: solo la del intento corregido por completo. Una
     * nota vencida o que el motor rechazo no es la del intento (HU82, HU102).
     *
     * @param status     el estado del intento
     * @param evaluation la entrega
     * @return la nota sobre 100, o null
     */
    private static BigDecimal gradeOf(final AttemptResultStatus status, final EvaluationEntity evaluation) {
        return status == AttemptResultStatus.GRADED ? evaluation.getGrade() : null;
    }
}
