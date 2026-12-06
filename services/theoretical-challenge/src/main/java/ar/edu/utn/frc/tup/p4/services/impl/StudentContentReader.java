package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.dtos.contents.DrawRuleRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.StudentContentResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.TeacherContentResponse;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.AttemptAccess;
import ar.edu.utn.frc.tup.p4.models.CalculatedDrawResult;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.QuizMode;
import ar.edu.utn.frc.tup.p4.models.ReadableContent;
import ar.edu.utn.frc.tup.p4.services.ContentAccessGuard;
import ar.edu.utn.frc.tup.p4.services.CalculatedDrawService;
import ar.edu.utn.frc.tup.p4.services.ContentReadPort;
import ar.edu.utn.frc.tup.p4.services.ContentReader;
import ar.edu.utn.frc.tup.p4.services.DraftReadPort;
import ar.edu.utn.frc.tup.p4.services.QuestionDrawService;
import ar.edu.utn.frc.tup.p4.services.WizardAttemptErrors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** HU15, CI-53 y HU100: arma vistas separadas; el orden del alumno lo resuelve el intento. */
@Service
@RequiredArgsConstructor
public class StudentContentReader implements ContentReader {

    /** TIP-02: mezcla privada y estable entre lecturas. */
    private final ShuffleSeed shuffleSeed;

    /** Resuelve las versiones exactas de las preguntas compuestas en HU14. */
    private final ContentReadPort contents;

    /** Resuelve el intento del alumno, fija lo presentado y lee su borrador. */
    private final DraftReadPort drafts;

    /** El sorteo de cada pregunta calculada del intento (HU38). */
    private final CalculatedDrawService calculatedDraws;

    /** HU102: la hora del servicio que viaja en la vista, para el timer del front (CI-76). */
    private final Clock clock;

    /** Permisos por curso, tambien para versiones reemplazadas. */
    private final ContentAccessGuard access;

    /** Bolsa de preguntas: las que recibio cada intento. */
    private final QuestionDrawService questionDraws;

    /**
     * HU65: el intento resuelve el contenido; el alumno no necesita conocer su id.
     *
     * <p>HU79 CA6: un intento del mago responde 409. Antes fija las versiones presentadas, lo
     * mismo que haria la lectura de la pregunta actual, asi que no cambia nada del intento.</p>
     *
     * @param studentId identidad del gateway
     * @param attemptId intento abierto por el motor
     * @return preguntas sin clave y borrador propio
     * @throws TheoryException 409 si el intento es de un cuestionario del mago
     */
    @Override
    public StudentContentResponse studentView(final String studentId, final UUID attemptId) {
        final StudentContentResponse view = presentAttempt(studentId, attemptId);
        // HU79 CA6: el mago nunca muestra todas las preguntas juntas; se lee de a una.
        if (view.quizMode() == QuizMode.WIZARD) {
            throw new TheoryException(TheoryErrorCode.THEORY_ATTEMPT_SEQUENTIAL_ONLY, WizardAttemptErrors.SEQUENTIAL_ONLY);
        }
        return view;
    }

    /**
     * {@inheritDoc}
     *
     * <p>El intento se resuelve una sola vez por pedido, y la presentacion devuelve el borrador en
     * la misma transaccion en la que fija las versiones.</p>
     */
    @Override
    public StudentContentResponse presentAttempt(final String studentId, final UUID attemptId) {
        final AttemptAccess attempt = drafts.open(studentId, attemptId);
        final UUID contentId = attempt.contentId();
        final ReadableContent content = contents.read(contentId);
        final List<StudentContentResponse.Question> questions = orderedFor(content, attempt).stream()
                .map(question -> studentQuestion(question, studentId, contentId, attemptId))
                .toList();
        final StudentContentResponse.Draft draft = drafts.present(attempt, questions.stream()
                        .map(StudentContentResponse.Question::itemVersionId)
                        .collect(Collectors.toSet()))
                .map(StudentContentReader::safeDraft).orElse(null);
        // HU102: el plazo y la hora del servicio viajan juntos, asi el timer no depende del reloj del equipo.
        return new StudentContentResponse(contentId, content.gradeScale(), content.quizMode(), questions, draft,
                content.presentationMode(), content.navigation(), content.levelKind(),
                attempt.closesAt(), clock.instant(), attempt.onTimeLimit(), content.challengeId());
    }

    /**
     * HU100: las preguntas en el orden de este intento: el del profesor, o el sorteado y guardado con
     * el intento si el contenido mezcla. El mago (HU79) lo toma de {@link #presentAttempt}, asi
     * respeta el mismo orden.
     *
     * <p>Sin la opcion no se consulta el intento: el orden es el del contenido y no hace falta ni
     * bloquear la fila ni abrir una transaccion por lectura. El mapa por version no puede chocar:
     * un contenido nunca repite una version, porque la composicion lo rechaza
     * ({@code ComposeContentRequest#isEachItemOnce}).</p>
     *
     * @param content el contenido del intento
     * @param attempt el intento del alumno
     * @return las preguntas ordenadas
     */
    private List<ReadableContent.Question> orderedFor(final ReadableContent content, final AttemptAccess attempt) {
        final List<ReadableContent.Question> received = receivedBy(content, attempt);
        if (!content.shuffleQuestions()) {
            return received;
        }
        final Map<Long, ReadableContent.Question> byVersion = received.stream()
                .collect(Collectors.toMap(ReadableContent.Question::itemVersionId, Function.identity()));
        final List<Long> composed = received.stream().map(ReadableContent.Question::itemVersionId).toList();
        return drafts.questionOrder(attempt, composed, content.shuffleQuestions()).stream()
                .map(byVersion::get)
                .toList();
    }

    /**
     * Bolsa de preguntas: solo las que le tocaron al intento, en el orden del contenido. Como las
     * versiones presentadas salen de aca, el borrador tampoco acepta respuestas a las que no le tocaron
     * (CI-53).
     *
     * @param content el contenido del intento
     * @param attempt el intento del alumno
     * @return todas las preguntas si el contenido no tiene reglas; si las tiene, las sorteadas
     */
    private List<ReadableContent.Question> receivedBy(final ReadableContent content, final AttemptAccess attempt) {
        return questionDraws.drawnVersionIds(attempt.attemptId(), attempt.contentId())
                .map(Set::copyOf)
                .map(drawn -> content.questions().stream().filter(question -> drawn.contains(question.itemVersionId()))
                        .toList())
                .orElse(content.questions());
    }

    /**
     * El profesor dueno recibe las claves, pero nunca borradores.
     * @param teacherId identidad del gateway
     * @param contentId contenido solicitado
     * @return vista completa del contenido propio
     */
    @Override
    public TeacherContentResponse teacher(final String teacherId, final UUID contentId) {
        final ReadableContent content = contents.read(contentId);
        access.requireReader(access.content(contentId), teacherId);
        return new TeacherContentResponse(contentId, content.gradeScale(), content.quizMode(), content.questions().stream()
                .map(question -> new TeacherContentResponse.Question(question.itemVersionId(), question.statement(),
                        question.type(), question.points(), question.payload(), question.criterion(), null,
                        question.drawRule()))
                .toList(), content.presentationMode(), content.navigation(), content.levelKind(),
                content.shuffleQuestions(), content.showCorrection(), content.drawRules().stream()
                        .map(rule -> new DrawRuleRequest(rule.rule(), rule.drawCount(), rule.distributionMode())).toList());
    }

    private StudentContentResponse.Question studentQuestion(final ReadableContent.Question question,
                                                            final String studentId, final UUID contentId,
                                                            final UUID attemptId) {
        final ItemType type = parseType(question.type());
        if (type == null || !type.isCalculated()) {
            return new StudentContentResponse.Question(question.itemVersionId(), question.statement(),
                    question.type(), question.points(), studentPayload(question, studentId, contentId));
        }
        // Sorteado al abrir el intento; drawOrGet solo sortea si falta, y siempre devuelve el guardado.
        final CalculatedDrawResult draw = calculatedDraws.drawOrGet(attemptId, question.itemVersionId(), type,
                question.payload(), question.criterion());
        return new StudentContentResponse.Question(question.itemVersionId(),
                withValues(question.statement(), draw.variableValues()), question.type(), question.points(),
                calculatedPayload(draw));
    }

    private static ItemType parseType(final String raw) {
        try {
            return raw == null ? null : ItemType.valueOf(raw);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    /**
     * HU38: el alumno ve los valores de su sorteo, no la definicion de las variables ni la
     * formula (que vive en el {@code criterion}).
     *
     * <p>Se arma de cero con lo unico que tiene que ver, en vez de quitarle campos al
     * payload guardado: si el payload trajera algo de mas (una formula cargada en el lugar
     * equivocado, antes de que el alta lo rechazara), tampoco llega al alumno.</p>
     *
     * @param draw el sorteo del intento
     * @return {@code values} con cada valor por nombre y, en la opcion multiple, {@code options}
     *         en el orden guardado; el alumno responde {@code value} o {@code selected_index}
     */
    private static JsonNode calculatedPayload(final CalculatedDrawResult draw) {
        final ObjectNode payload = JsonNodeFactory.instance.objectNode();
        draw.writeInto(payload);
        return payload;
    }

    /**
     * Reemplaza cada {@code {nombre}} del enunciado por el valor sorteado:
     * "base {b} y altura {h}" se lee "base 7 y altura 3".
     *
     * @param statement el enunciado cargado por el profesor
     * @param values    el valor de cada variable
     * @return el enunciado con los valores del intento
     */
    public static String withValues(final String statement, final Map<String, BigDecimal> values) {
        String filled = statement;
        for (final Map.Entry<String, BigDecimal> value : values.entrySet()) {
            filled = filled.replace("{" + value.getKey() + "}", value.getValue().toPlainString());
        }
        return filled;
    }

    @SuppressWarnings("PMD.UnusedPrivateMethod")
    private static StudentContentResponse.Draft safeDraft(final StudentContentResponse.Draft draft) {
        return new StudentContentResponse.Draft(draft.answers().stream()
                .map(answer -> new StudentContentResponse.Answer(answer.itemVersionId(),
                        VisiblePayload.withoutCriterion(answer.response())))
                .toList(), draft.savedAt());
    }

    private JsonNode studentPayload(final ReadableContent.Question question,
                                           final String studentId, final UUID contentId) {
        return VisiblePayload.of(question, shuffleSeed.derive("student:" + studentId.length() + ":" + studentId
                + ":" + contentId + ":" + question.itemVersionId()));
    }

}
