package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.attempts.WizardCurrentQuestionResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.StudentContentResponse;
import ar.edu.utn.frc.tup.p4.models.AttemptAccess;
import ar.edu.utn.frc.tup.p4.models.QuizMode;
import ar.edu.utn.frc.tup.p4.models.ReadableContent;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import jakarta.persistence.EntityManager;
import ar.edu.utn.frc.tup.p4.services.CalculatedDrawService;
import ar.edu.utn.frc.tup.p4.services.QuestionDrawService;
import ar.edu.utn.frc.tup.p4.services.ContentAccessGuard;
import ar.edu.utn.frc.tup.p4.services.ContentReadPort;
import ar.edu.utn.frc.tup.p4.services.DraftReadPort;
import ar.edu.utn.frc.tup.p4.services.EvaluationService;
import ar.edu.utn.frc.tup.p4.services.GradingService;
import ar.edu.utn.frc.tup.p4.services.WizardAttemptErrors;
import ar.edu.utn.frc.tup.p4.services.WizardAttemptService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * HU79 (#7235) - La pregunta actual del cuestionario del mago: la primera, en el orden del alumno,
 * sin respuesta guardada; nunca las siguientes. Usa el lector real con sus puertos simulados, para
 * probar que el mago toma el mismo orden y el mismo payload que la vista comun.
 */
class WizardCurrentQuestionTest {

    private static final String STUDENT = "student-79";
    private static final int TOTAL = 5;

    private final JsonMapper mapper = JsonMapper.builder().build();
    private final ContentReadPort contents = mock(ContentReadPort.class);
    private final DraftReadPort drafts = mock(DraftReadPort.class);
    private final StudentContentReader reader = new StudentContentReader(new ShuffleSeed("test-shuffle-secret"), contents, drafts,
            mock(CalculatedDrawService.class), Clock.systemUTC(), mock(ContentAccessGuard.class),
            mock(QuestionDrawService.class));
    private final WizardAttemptService wizard = new WizardAttemptService(reader, drafts,
            mock(ContentRepository.class), mock(GradingService.class), mock(EvaluationService.class),
            mock(ItemRepository.class), mock(EvaluationRepository.class), mock(EvaluationItemRepository.class),
            mock(EntityManager.class));
    private final UUID contentId = UUID.fromString("c2d47e1a-5b3f-4a8e-b1c9-0e2f3a4b5c79");
    private final UUID attemptId = UUID.fromString("d2d47e1a-5b3f-4a8e-b1c9-0e2f3a4b5c79");
    private AttemptAccess attempt;

    @BeforeEach
    void anOpenAttemptOfAWizardQuizWithFiveQuestions() {
        attempt = new AttemptAccess(STUDENT, contentId, attemptId, null);
        when(drafts.open(STUDENT, attemptId)).thenReturn(attempt);
        when(contents.read(contentId)).thenReturn(content(QuizMode.WIZARD));
        when(drafts.present(eq(attempt), any())).thenReturn(Optional.empty());
        when(drafts.questionOrder(any(), any(), anyBoolean())).thenAnswer(call -> call.getArgument(1));
    }

    @Test
    @DisplayName("HU79 CA1: sin respuestas, la pregunta actual es la primera del orden del alumno, 1 de 5")
    void withoutAnswersTheCurrentQuestionIsTheFirstOfTheStudentsOrder() {
        final WizardCurrentQuestionResponse current = wizard.current(STUDENT, attemptId);

        assertEquals(1, current.position());
        assertEquals(TOTAL, current.total());
        assertFalse(current.finished());
        assertEquals(studentOrder().getFirst(), current.question().itemVersionId(),
                "el mago respeta el mismo orden que la vista comun");
    }

    @Test
    @DisplayName("HU79 Escenario 1 / CA5: con dos confirmadas, la pregunta actual es la tercera del orden, 3 de 5")
    void withTwoConfirmedTheCurrentQuestionIsTheThird() {
        final List<Long> order = studentOrder();
        confirmed(order.get(0), order.get(1));

        final WizardCurrentQuestionResponse current = wizard.current(STUDENT, attemptId);

        assertEquals(3, current.position());
        assertEquals(order.get(2), current.question().itemVersionId());
    }

    @Test
    @DisplayName("HU79: con todas confirmadas, el cuestionario termino: finished, sin pregunta, 5 de 5")
    void withEveryQuestionConfirmedTheQuizIsFinished() {
        confirmed(studentOrder().toArray(Long[]::new));

        final WizardCurrentQuestionResponse current = wizard.current(STUDENT, attemptId);

        assertTrue(current.finished());
        assertEquals(TOTAL, current.position());
        assertEquals(TOTAL, current.total());
        assertNull(current.question());
    }

    /**
     * La respuesta trae una sola pregunta y sin la clave: ni las siguientes ni el criterio viajan.
     */
    @Test
    @DisplayName("HU79 CA1: la respuesta no incluye preguntas posteriores ni la clave de correccion")
    void theResponseCarriesOnlyTheCurrentQuestionWithoutTheCriterion() {
        final WizardCurrentQuestionResponse current = wizard.current(STUDENT, attemptId);
        final String serialized = mapper.writeValueAsString(current);

        final List<Long> others = studentOrder().subList(1, TOTAL);
        others.forEach(other -> assertFalse(serialized.contains("Pregunta " + other),
                "viajo el enunciado de una pregunta posterior: " + other));
        assertFalse(serialized.contains("correct_index"), "viajo la clave de correccion");
        assertFalse(mapper.readTree(serialized).at("/question/payload").has("criterion"));
    }

    @Test
    @DisplayName("HU79 (HU65, CI-53): la lectura fija las versiones presentadas con todas las del contenido")
    void theReadingFixesThePresentedVersionsWithEveryQuestion() {
        wizard.current(STUDENT, attemptId);

        verify(drafts).present(attempt, Set.of(1L, 2L, 3L, 4L, 5L));
    }

    @Test
    @DisplayName("HU79: un intento de un cuestionario comun no tiene pregunta actual: 409")
    void aStandardQuizHasNoCurrentQuestion() {
        when(contents.read(contentId)).thenReturn(content(QuizMode.STANDARD));

        final ResponseStatusException rejected = assertThrows(ResponseStatusException.class,
                () -> wizard.current(STUDENT, attemptId));

        assertEquals(HttpStatus.CONFLICT, rejected.getStatusCode());
        assertEquals(WizardAttemptErrors.NOT_WIZARD, rejected.getReason());
    }

    private void confirmed(final Long... versions) {
        final JsonNode response = mapper.readTree("{\"selected_index\":0}");
        when(drafts.present(eq(attempt), any())).thenReturn(Optional.of(new StudentContentResponse.Draft(
                List.of(versions).stream().map(version -> new StudentContentResponse.Answer(version, response))
                        .toList(), Instant.now())));
    }

    /**
     * El orden del alumno, leido de la vista comun: el mago tiene que respetar el mismo.
     *
     * @return las versiones en el orden en que las ve el alumno
     */
    private List<Long> studentOrder() {
        when(contents.read(contentId)).thenReturn(content(QuizMode.STANDARD));
        final List<Long> order = reader.studentView(STUDENT, attemptId).questions().stream()
                .map(StudentContentResponse.Question::itemVersionId)
                .toList();
        when(contents.read(contentId)).thenReturn(content(QuizMode.WIZARD));
        return order;
    }

    private ReadableContent content(final QuizMode mode) {
        final JsonNode payload = mapper.readTree("{\"options\":[\"a\",\"b\",\"c\",\"d\"]}");
        final JsonNode criterion = mapper.readTree("{\"correct_index\":2}");
        return new ReadableContent(contentId, "teacher-79", 100, mode, LongStream.rangeClosed(1, TOTAL)
                .mapToObj(version -> new ReadableContent.Question(version, "Pregunta " + version, "MULTIPLE_CHOICE",
                        new BigDecimal("20.00"), payload, criterion))
                .toList());
    }
}
