package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.dtos.attempts.WizardAnswerRequest;
import ar.edu.utn.frc.tup.p4.dtos.attempts.WizardAnswerResponse;
import ar.edu.utn.frc.tup.p4.dtos.attempts.WizardCurrentQuestionResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.StudentContentResponse;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.QuizMode;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * HU79 - El intento del cuestionario del mago: el alumno lo resuelve de a una pregunta.
 *
 * <p>No guarda un estado propio. En el mago solo la confirmacion escribe el borrador, y solo agrega
 * la respuesta de la pregunta actual: lo guardado son exactamente las preguntas confirmadas, y la
 * pregunta actual es la primera, en el orden del alumno, que todavia no tiene respuesta.</p>
 *
 * <p>La lectura reutiliza la del intento comun ({@link ContentReader#presentAttempt}): el mismo
 * orden por alumno, el mismo payload sin la clave y la misma fijacion de las versiones presentadas.</p>
 */
@Service
@RequiredArgsConstructor
public class WizardAttemptService {

    /** Una respuesta correcta obtiene la fraccion completa: 1. En el mago no hay parciales. */
    private static final BigDecimal FULL_SCORE = BigDecimal.ONE;

    /** La respuesta del alumno tiene que ser un objeto JSON, por ejemplo {@code {"selected_index": 2}}. */
    static final String INVALID_RESPONSE = "response: tiene que ser un objeto JSON";

    /** La lectura comun del intento del alumno. */
    private final ContentReader reader;

    /** El borrador, donde queda guardada cada respuesta confirmada. */
    private final DraftReadPort drafts;

    /** El contenido del intento, para corregir la pregunta. */
    private final ContentRepository contents;

    /** La misma correccion que se usa al cerrar el intento. */
    private final GradingService grading;

    /** El cierre del intento, el mismo que la entrega comun. */
    private final EvaluationService evaluations;

    /** HU52 (opcion C): el bloqueo de la pregunta que ordena la confirmacion y la edicion de su clave. */
    private final ItemRepository items;

    /** HU52 (opcion C): la evaluacion del intento, si ya cerro. */
    private final EvaluationRepository evaluationRecords;

    /** HU52 (opcion C): el detalle por pregunta de la nota ya calculada. */
    private final EvaluationItemRepository evaluationItems;

    /** HU52 (opcion C): para releer la pregunta despues de bloquearla. */
    private final EntityManager entityManager;

    /**
     * HU79 CA1 y CA5: la pregunta actual, con su posicion y el total, sin las siguientes. Si el
     * alumno sale y vuelve, retoma en la misma pregunta, porque se calcula de lo guardado.
     *
     * @param studentId identidad del gateway
     * @param attemptId intento abierto por el motor
     * @return la pregunta actual, o el cuestionario terminado
     * @throws ResponseStatusException 409 si el intento no es de un cuestionario del mago
     */
    public WizardCurrentQuestionResponse current(final String studentId, final UUID attemptId) {
        final StudentContentResponse attempt = reader.presentAttempt(studentId, attemptId);
        if (attempt.quizMode() != QuizMode.WIZARD) {
            throw new TheoryException(TheoryErrorCode.THEORY_ATTEMPT_NOT_WIZARD, WizardAttemptErrors.NOT_WIZARD);
        }
        final List<StudentContentResponse.Question> ordered = attempt.questions();
        final Set<Long> confirmed = confirmedIn(attempt.draft());
        for (int i = 0; i < ordered.size(); i++) {
            if (!confirmed.contains(ordered.get(i).itemVersionId())) {
                return new WizardCurrentQuestionResponse(i + 1, ordered.size(), false, ordered.get(i));
            }
        }
        return new WizardCurrentQuestionResponse(ordered.size(), ordered.size(), true, null);
    }

    /**
     * HU79 CA2 y CA3: confirma la respuesta de la pregunta actual. Se corrige en ese momento, queda
     * bloqueada y se informa si es correcta, nunca cual era la correcta.
     *
     * <p>Todo en una transaccion que empieza bloqueando la fila del intento (la lectura comun la
     * bloquea al fijar lo presentado): dos confirmaciones simultaneas, como un doble clic, se
     * ordenan, y la segunda ve lo que guardo la primera.</p>
     *
     * <p>Confirmar otra vez la misma respuesta devuelve el mismo resultado sin cambiar nada; con
     * otra respuesta, 409. Una pregunta que no es la actual (siguiente, anterior sin confirmar o
     * ajena) da 409: no se puede saltear ni volver atras.</p>
     *
     * <p>La ultima confirmacion cierra el intento con el mismo cierre que la entrega comun, y se
     * publican {@code ATTEMPT_FINALIZED} y {@code CHALLENGE_CORRECTED} (CA4).</p>
     *
     * @param studentId identidad del gateway
     * @param attemptId intento abierto por el motor
     * @param request   la pregunta y la respuesta
     * @return si acerto, la posicion de la pregunta y si quedan preguntas
     * @throws ResponseStatusException 400 si la respuesta no es un objeto JSON, 409 si el intento no
     *                                 es del mago, si la pregunta no es la actual o si ya tenia otra respuesta
     */
    @Transactional
    public WizardAnswerResponse confirm(final String studentId, final UUID attemptId,
                                        final WizardAnswerRequest request) {
        if (request.response() == null || !request.response().isObject()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, INVALID_RESPONSE);
        }
        final StudentContentResponse attempt = reader.presentAttempt(studentId, attemptId);
        if (attempt.quizMode() != QuizMode.WIZARD) {
            throw new TheoryException(TheoryErrorCode.THEORY_ATTEMPT_NOT_WIZARD, WizardAttemptErrors.NOT_WIZARD);
        }
        final List<Long> order = attempt.questions().stream()
                .map(StudentContentResponse.Question::itemVersionId)
                .toList();
        final Set<Long> confirmed = confirmedIn(attempt.draft());
        final Long version = request.itemVersionId();
        if (!confirmed.contains(version) && !version.equals(firstUnconfirmed(order, confirmed))) {
            throw new TheoryException(TheoryErrorCode.THEORY_ATTEMPT_NOT_CURRENT_QUESTION,
                    WizardAttemptErrors.NOT_CURRENT_QUESTION, Map.of("itemVersionId", version));
        }
        // TRX-01: mantener el orden contenido -> pregunta que usa el editor y el cierre.
        contents.lockForGrading(attempt.contentId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "no existe el contenido"));
        final JsonNode stored = drafts.appendAnswer(studentId, attemptId, version, request.response());
        final ContentEntity content = contents.findById(attempt.contentId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "no existe el contenido"));
        final boolean correct = resultInTheGrade(attemptId, version)
                .orElseGet(() -> currentResult(content, version, stored, attemptId));
        final Set<Long> answered = new HashSet<>(confirmed);
        answered.add(version);
        final boolean finished = answered.size() == order.size();
        if (finished) {
            // HU79 CA4: la ultima confirmacion cierra el intento en esta misma transaccion.
            evaluations.finishSequential(attemptId, attempt.contentId());
        }
        return new WizardAnswerResponse(version, correct, order.indexOf(version) + 1, order.size(), finished);
    }

    /**
     * HU52 (CI-68, opcion C) - Si el intento ya cerro, el resultado de repetir una confirmacion es el
     * que quedo en la nota, no una correccion nueva: la clave se puede arreglar despues del cierre, y
     * corregir de nuevo le diria al alumno otra cosa que su nota.
     *
     * @param attemptId el intento
     * @param version   la pregunta confirmada
     * @return si acerto segun la nota guardada, o vacio si el intento sigue abierto
     */
    private Optional<Boolean> resultInTheGrade(final UUID attemptId, final Long version) {
        return evaluationRecords.findByDeliveryId(attemptId)
                .flatMap(evaluation -> evaluationItems.findResultItems(evaluation.getId()).stream()
                        .filter(row -> version.equals(row.itemVersionId()))
                        .findFirst())
                .map(row -> row.pointsObtained() != null && row.pointsObtained().compareTo(row.pointsPossible()) == 0);
    }

    /**
     * HU52 (CI-68, opcion C) - Corrige la confirmacion con la clave vigente, con la pregunta bloqueada
     * en modo compartido: si el profesor esta editando la clave, espera a que termine y corrige con la
     * nueva, la misma que va a usar el cierre. La edicion, a su vez, espera a esta confirmacion y la
     * rechaza si la ve ({@code WizardContentGuard}). Asi el resultado informado y la nota usan siempre
     * la misma clave.
     *
     * @param content   el contenido del intento
     * @param version   la pregunta confirmada
     * @param stored    la respuesta guardada
     * @param attemptId el intento
     * @return si acerto
     */
    private boolean currentResult(final ContentEntity content, final Long version, final JsonNode stored,
                                  final UUID attemptId) {
        // Se relee despues de bloquearla: hoy nada carga sus versiones antes, pero si algo lo hiciera,
        // sin releer se corregiria con las de antes de la edicion que se estuvo esperando.
        items.lockForGrading(version).ifPresent(entityManager::refresh);
        return grading.scoreQuestion(content, version, stored, attemptId).compareTo(FULL_SCORE) == 0;
    }

    private static Long firstUnconfirmed(final List<Long> order, final Set<Long> confirmed) {
        return order.stream().filter(version -> !confirmed.contains(version)).findFirst().orElse(null);
    }

    private static Set<Long> confirmedIn(final StudentContentResponse.Draft draft) {
        return draft == null ? Set.of() : draft.answers().stream()
                .map(StudentContentResponse.Answer::itemVersionId)
                .collect(Collectors.toSet());
    }
}
