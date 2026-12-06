package ar.edu.utn.frc.tup.p4.services.impl;

import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import ar.edu.utn.frc.tup.p4.dtos.contents.StudentContentResponse;
import ar.edu.utn.frc.tup.p4.models.AttemptAccess;
import ar.edu.utn.frc.tup.p4.models.LevelKind;
import ar.edu.utn.frc.tup.p4.models.NavigationMode;
import ar.edu.utn.frc.tup.p4.models.PresentationMode;
import ar.edu.utn.frc.tup.p4.models.QuizMode;
import ar.edu.utn.frc.tup.p4.models.ReadableContent;
import ar.edu.utn.frc.tup.p4.services.CalculatedDrawService;
import ar.edu.utn.frc.tup.p4.services.QuestionDrawService;
import ar.edu.utn.frc.tup.p4.services.ContentAccessGuard;
import ar.edu.utn.frc.tup.p4.services.ContentReadPort;
import ar.edu.utn.frc.tup.p4.services.DraftReadPort;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** HU15 y HU65: las proyecciones y la frontera de autorizacion del intento. */
class StudentContentReaderTest {

    private final JsonMapper mapper = JsonMapper.builder().build();
    private final ContentReadPort contents = mock(ContentReadPort.class);
    private final DraftReadPort drafts = mock(DraftReadPort.class);
    private final CalculatedDrawService draws = mock(CalculatedDrawService.class);
    private final ContentAccessGuard access = mock(ContentAccessGuard.class);
    private final StudentContentReader reader = new StudentContentReader(new ShuffleSeed("test-shuffle-secret"), contents, drafts, draws,
            Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC), access, mock(QuestionDrawService.class));
    private final UUID contentId = UUID.fromString("c2d47e1a-5b3f-4a8e-b1c9-0e2f3a4b5c6d");
    private final UUID attemptId = UUID.fromString("d2d47e1a-5b3f-4a8e-b1c9-0e2f3a4b5c6d");
    private final Instant deadline = Instant.parse("2026-09-21T12:00:00Z");
    private AttemptAccess attempt;
    private ReadableContent content;

    @BeforeEach
    void setUp() throws Exception {
        attempt = new AttemptAccess("student-1", contentId, attemptId, deadline);
        final JsonNode payload = mapper.readTree("""
                {"options": [{"id": "a", "criterio": "secreto", "criterion": "secreto"}],
                 "nested": {"criterion": {"correct": true}, "criterio": {"correct": true}}, "criterio": "clave"}
                """);
        final List<String> types = List.of("MULTIPLE_CHOICE", "TRUE_FALSE", "MATCHING", "ORDERING");
        content = new ReadableContent(contentId, "teacher-1", 100, QuizMode.STANDARD, IntStream.range(0, 4)
                .mapToObj(index -> new ReadableContent.Question((long) index + 1, "Pregunta " + index,
                        types.get(index), new BigDecimal("25.00"), payload, mapper.valueToTree("clave secreta")))
                .toList());
        when(drafts.open("student-1", attemptId)).thenReturn(attempt);
        when(contents.read(contentId)).thenReturn(content);
        when(drafts.present(eq(attempt), any())).thenReturn(Optional.empty());
        when(drafts.questionOrder(any(), any(), anyBoolean())).thenAnswer(call -> call.getArgument(1));
    }

    @Test
    void ci53SerializesAllFourTypesWithVersionsAndWithoutNestedCriterion() throws Exception {
        final JsonNode answer = mapper.readTree("{\"value\":[{\"criterio\":\"secreto\",\"id\":\"a\"}]}");
        when(drafts.present(eq(attempt), any())).thenReturn(Optional.of(new StudentContentResponse.Draft(
                List.of(new StudentContentResponse.Answer(1L, answer)), deadline.minusSeconds(10))));

        final StudentContentResponse response = reader.studentView("student-1", attemptId);
        final JsonNode serialized = mapper.readTree(mapper.writeValueAsString(response));
        assertNoCriterion(serialized);
        assertFalse(serialized.toString().contains("clave secreta"), "La clave no debe viajar al alumno");
        assertEquals(List.of(1L, 2L, 3L, 4L), response.questions().stream()
                .map(StudentContentResponse.Question::itemVersionId).sorted().toList());
        assertEquals(1L, response.draft().answers().getFirst().itemVersionId());
        assertEquals("a", serialized.at("/draft/answers/0/response/value/0/id").asText());
        assertTrue(content.questions().getFirst().payload().has("criterio"), "La fuente no debe modificarse");
        assertTrue(answer.at("/value/0").has("criterio"), "El borrador de origen no debe modificarse");
    }

    @Test
    @DisplayName("HU100 CA4: sin la opcion, el alumno ve el orden del profesor sin bloquear el intento")
    void withoutShuffleTheStudentSeesTheTeacherOrder() {
        final var view = reader.studentView("student-1", attemptId);
        assertEquals(List.of(1L, 2L, 3L, 4L), versionsOf(view));
        verify(drafts, never()).questionOrder(any(), any(), anyBoolean());
        assertEquals(List.of(1L, 2L, 3L, 4L), content.questions().stream()
                .map(ReadableContent.Question::itemVersionId).toList());
        assertNull(view.draft(), "Sin guardado previo no hay borrador");
    }

    @Test
    @DisplayName("HU100 CA2: el alumno ve las preguntas en el orden que guardo su intento")
    void theStudentSeesTheOrderOfTheAttempt() {
        when(contents.read(contentId)).thenReturn(new ReadableContent(contentId, "teacher-1", 100, QuizMode.STANDARD,
                content.questions(), PresentationMode.CLASSIC, NavigationMode.FREE, LevelKind.WALKWAY, null, true, true, List.of()));
        when(drafts.questionOrder(attempt, List.of(1L, 2L, 3L, 4L), true)).thenReturn(List.of(3L, 1L, 4L, 2L));
        assertEquals(List.of(3L, 1L, 4L, 2L), versionsOf(reader.studentView("student-1", attemptId)));
    }

    private static List<Long> versionsOf(final StudentContentResponse view) {
        return view.questions().stream().map(StudentContentResponse.Question::itemVersionId).toList();
    }

    /**
     * Deuda de HU15: el orden cargado de ORDERING y la derecha de MATCHING no llegan
     * tal cual al alumno; la mezcla es estable para el mismo alumno y no toca la fuente.
     */
    @Test
    void orderingItemsAndMatchingRightAreShuffledPerStudent() throws Exception {
        final List<String> letters = List.of("a", "b", "c", "d", "e", "f", "g", "h");
        final JsonNode ordering = mapper.valueToTree(java.util.Map.of("items", letters));
        final JsonNode matching = mapper.valueToTree(java.util.Map.of("left", letters, "right", letters));
        final ReadableContent listContent = new ReadableContent(contentId, "teacher-1", 100, QuizMode.STANDARD, List.of(
                new ReadableContent.Question(1L, "Ordenar", "ORDERING", new BigDecimal("50.00"), ordering, null),
                new ReadableContent.Question(2L, "Emparejar", "MATCHING", new BigDecimal("50.00"), matching, null)));
        when(contents.read(contentId)).thenReturn(listContent);

        final StudentContentResponse first = reader.studentView("student-1", attemptId);
        final JsonNode shuffledItems = payloadOf(first, 1L).path("items");
        final JsonNode shuffledRight = payloadOf(first, 2L).path("right");

        assertNotEquals(mapper.valueToTree(letters), shuffledItems, "El alumno no ve el orden cargado");
        assertNotEquals(mapper.valueToTree(letters), shuffledRight, "La derecha no queda alineada con la izquierda");
        assertEquals(mapper.valueToTree(letters), payloadOf(first, 2L).path("left"), "La izquierda no se mezcla");
        assertEquals(letters, java.util.stream.StreamSupport.stream(shuffledItems.spliterator(), false)
                .map(JsonNode::asText).sorted().toList(), "Son los mismos elementos");
        assertEquals(shuffledItems, payloadOf(reader.studentView("student-1", attemptId), 1L)
                .path("items"), "Recargar no cambia el orden");
        assertEquals(mapper.valueToTree(letters), ordering.path("items"), "La fuente no se modifica");
    }

    private static JsonNode payloadOf(final StudentContentResponse response, final long versionId) {
        return response.questions().stream().filter(question -> question.itemVersionId() == versionId)
                .findFirst().orElseThrow().payload();
    }

    @Test
    void teacherReceivesCriterionButNeverReadsStudentDrafts() throws Exception {
        final JsonNode response = mapper.readTree(mapper.writeValueAsString(reader.teacher("teacher-1", contentId)));
        assertTrue(response.at("/questions/0").has("criterion"));
        assertFalse(response.has("draft"));
        verifyNoInteractions(drafts);
    }

    @Test
    void anotherTeacherCannotReadTheContent() {
        org.mockito.Mockito.doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN, "contenido ajeno"))
                .when(access).requireReader(null, "teacher-2");
        assertThrows(ResponseStatusException.class, () -> reader.teacher("teacher-2", contentId));
        verifyNoInteractions(drafts);
    }

    @Test
    void anotherStudentsAttemptNeverReachesTheContent() {
        when(drafts.open("student-2", attemptId))
                .thenThrow(new ResponseStatusException(HttpStatus.FORBIDDEN, "el intento no pertenece al alumno"));
        assertThrows(ResponseStatusException.class, () -> reader.studentView("student-2", attemptId));
        verifyNoInteractions(contents);
    }

    @Test
    void anUnknownAttemptNeverReachesTheContent() {
        final UUID unknown = UUID.randomUUID();
        when(drafts.open("student-1", unknown)).thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "no existe el intento"));
        assertThrows(ResponseStatusException.class, () -> reader.studentView("student-1", unknown));
        verifyNoInteractions(contents);
    }

    @Test
    void thePresentationReceivesTheAttemptAndTheShownVersions() {
        reader.studentView("student-1", attemptId);
        verify(drafts).present(attempt, Set.of(1L, 2L, 3L, 4L));
    }

    @Test
    void optionalPayloadDoesNotPreventReadingAQuestion() {
        when(contents.read(contentId)).thenReturn(new ReadableContent(contentId, "teacher-1", 100, QuizMode.STANDARD, List.of(
                new ReadableContent.Question(1L, "Pregunta", "TRUE_FALSE", BigDecimal.TEN, null, null))));
        final var result = reader.studentView("student-1", attemptId);
        assertTrue(result.questions().getFirst().payload().isEmpty());
    }

    /**
     * HU13 - La rubrica de una abierta es la guia del profesor que corrige: el alumno ve
     * el enunciado y la consigna, nunca la rubrica ni el nombre del campo.
     */
    @Test
    @DisplayName("HU13 - La vista del alumno muestra la consigna de la abierta pero no su rubrica")
    void studentViewOfAnOpenAnswerShowsTheInstructionsButNotTheRubric() throws Exception {
        final JsonNode payload = mapper.readTree("{\"instructions\": \"Responde con un ejemplo propio\"}");
        final JsonNode criterion = mapper.readTree("{\"rubric\": \"RUBRICA-SECRETA-4903\"}");
        when(contents.read(contentId)).thenReturn(new ReadableContent(contentId, "teacher-1", 100, QuizMode.STANDARD, List.of(
                new ReadableContent.Question(1L, "Explica la inversion de dependencias", "OPEN_ANSWER",
                        new BigDecimal("100.00"), payload, criterion))));

        final StudentContentResponse response = reader.studentView("student-1", attemptId);
        final JsonNode serialized = mapper.readTree(mapper.writeValueAsString(response));

        assertNoCriterion(serialized);
        assertFalse(serialized.toString().contains("RUBRICA-SECRETA-4903"), "La rubrica no debe viajar al alumno");
        assertFalse(serialized.toString().contains("rubric"), "Ni siquiera el nombre del campo");
        assertEquals("Responde con un ejemplo propio", payloadOf(response, 1L).path("instructions").asText());
        assertEquals("OPEN_ANSWER", serialized.at("/questions/0/type").asText());
    }

    private static void assertNoCriterion(final JsonNode node) {
        assertFalse(node.has("criterio"), "Ningun nivel del JSON debe incluir criterio");
        assertFalse(node.has("criterion"), "Ningun nivel del JSON debe incluir criterion");
        node.forEach(StudentContentReaderTest::assertNoCriterion);
    }

    @Test
    @DisplayName("HU69 - multiple choice with multiple positive weights exposes multipleAnswers true without weights")
    void student_multipleChoiceWithMultiplePositiveWeights_exposesMultipleAnswersTrueWithoutWeights() throws Exception {
        final JsonNode payload = mapper.readTree("{\"options\": [\"op1\", \"op2\", \"op3\"]}");
        final JsonNode criterion = mapper.readTree("{\"weights\": [50, 50, -100]}");
        final ReadableContent mcContent = new ReadableContent(contentId, "teacher-1", 100, QuizMode.STANDARD, List.of(
                new ReadableContent.Question(1L, "Pregunta MC", "MULTIPLE_CHOICE", new BigDecimal("10.00"), payload, criterion)));
        when(contents.read(contentId)).thenReturn(mcContent);

        final StudentContentResponse response = reader.studentView("student-1", attemptId);
        final JsonNode studentPayload = response.questions().getFirst().payload();

        assertTrue(studentPayload.path("multiple_answers").asBoolean(), "multiple_answers debe ser true");
        assertFalse(studentPayload.has("weights"), "No debe exponer los pesos");
        assertFalse(studentPayload.has("criterion"), "No debe exponer criterion");
    }

    @Test
    @DisplayName("HU69 - multiple choice with single positive weight exposes multipleAnswers false")
    void student_multipleChoiceWithSinglePositiveWeight_exposesMultipleAnswersFalse() throws Exception {
        final JsonNode payload = mapper.readTree("{\"options\": [\"op1\", \"op2\"]}");
        final JsonNode criterion = mapper.readTree("{\"weights\": [100, 0]}");
        final ReadableContent mcContent = new ReadableContent(contentId, "teacher-1", 100, QuizMode.STANDARD, List.of(
                new ReadableContent.Question(1L, "Pregunta MC", "MULTIPLE_CHOICE", new BigDecimal("10.00"), payload, criterion)));
        when(contents.read(contentId)).thenReturn(mcContent);

        final StudentContentResponse response = reader.studentView("student-1", attemptId);
        final JsonNode studentPayload = response.questions().getFirst().payload();

        assertFalse(studentPayload.path("multiple_answers").asBoolean(), "multiple_answers debe ser false");
        assertFalse(studentPayload.has("weights"), "No debe exponer los pesos");
    }

    private JsonNode studentPayloadFor(final String criterionJson) throws Exception {
        final JsonNode payload = mapper.readTree("{\"options\": [\"op1\", \"op2\", \"op3\"]}");
        final ReadableContent mcContent = new ReadableContent(contentId, "teacher-1", 100, QuizMode.STANDARD, List.of(
                new ReadableContent.Question(1L, "Pregunta MC", "MULTIPLE_CHOICE", new BigDecimal("10.00"), payload,
                        mapper.readTree(criterionJson))));
        when(contents.read(contentId)).thenReturn(mcContent);
        return reader.studentView("student-1", attemptId).questions().getFirst().payload();
    }

    @Test
    @DisplayName("Scoring - todo o nada y parcial dejan marcar varias aunque no tengan pesos")
    void student_declaredModeWithoutWeights_exposesMultipleAnswersTrue() throws Exception {
        assertTrue(studentPayloadFor("{\"correct_index\": 0, \"correct_indexes\": [0, 2],"
                + " \"scoring\": {\"mode\": \"ALL_OR_NOTHING\"}}").path("multiple_answers").asBoolean());
        assertTrue(studentPayloadFor("{\"correct_index\": 0, \"correct_indexes\": [0],"
                + " \"scoring\": {\"mode\": \"PARTIAL_WRONG_CANCELS\"}}").path("multiple_answers").asBoolean());
    }

    @Test
    @DisplayName("Scoring - pesos declarados con una sola correcta igual dejan marcar varias, para que las que restan cuenten")
    void student_declaredWeightedWithOneRightOption_exposesMultipleAnswersTrue() throws Exception {
        assertTrue(studentPayloadFor("{\"weights\": [100, -50, 0],"
                + " \"scoring\": {\"mode\": \"WEIGHTED\"}}").path("multiple_answers").asBoolean());
    }

    @Test
    @DisplayName("Scoring - una correcta declarada se elige con una sola opcion, aunque traiga penalizacion")
    void student_declaredSingle_exposesMultipleAnswersFalse() throws Exception {
        assertFalse(studentPayloadFor("{\"correct_index\": 1,"
                + " \"scoring\": {\"mode\": \"SINGLE\", \"floor\": -100}}").path("multiple_answers").asBoolean());
    }

    @Test
    @DisplayName("HU38: la calculada muestra los valores del sorteo en el enunciado y en values, nunca la formula ni la definicion")
    void aCalculatedShowsTheDrawnValuesAndNeverTheFormula() throws Exception {
        final JsonNode payload = mapper.readTree("""
                {"formula": "b * h", "extra": "algo cargado de mas", "variables": [{"name": "b", "min": 1, "max": 10, "type": "INTEGER"},
                               {"name": "h", "min": 1, "max": 10, "type": "INTEGER"}]}
                """);
        final JsonNode criterion = mapper.readTree("{\"formula\": \"b * h\", \"tolerance\": 0}");
        when(contents.read(contentId)).thenReturn(new ReadableContent(contentId, "teacher-1", 100, QuizMode.STANDARD, List.of(
                new ReadableContent.Question(9L, "Area de base {b} y altura {h}", "CALCULATED",
                        new BigDecimal("100.00"), payload, criterion))));
        when(draws.drawOrGet(attemptId, 9L, ar.edu.utn.frc.tup.p4.models.ItemType.CALCULATED, payload, criterion))
                .thenReturn(new ar.edu.utn.frc.tup.p4.models.CalculatedDrawResult(attemptId, 9L,
                        java.util.Map.of("b", new BigDecimal("7"), "h", new BigDecimal("3")), null));

        final StudentContentResponse.Question question = reader.studentView("student-1", attemptId).questions().getFirst();
        final String serialized = mapper.writeValueAsString(question);

        assertEquals("Area de base 7 y altura 3", question.statement());
        assertEquals(7, question.payload().at("/values/b").asInt());
        assertEquals(3, question.payload().at("/values/h").asInt());
        assertEquals(1, question.payload().size(),
                "El alumno recibe solo los valores, aunque el payload guardado traiga campos de mas");
        assertFalse(question.payload().has("options"));
        assertFalse(serialized.contains("b * h"), "La formula es la clave y no viaja al alumno");
        assertTrue(payload.has("variables"), "La fuente no debe modificarse");
    }

    @Test
    @DisplayName("HU38: la opcion multiple calculada muestra las opciones guardadas, en su orden")
    void aCalculatedMultipleChoiceShowsTheSavedOptions() throws Exception {
        final JsonNode payload = mapper.readTree("""
                {"variables": [{"name": "x", "min": 1, "max": 10, "type": "INTEGER"}]}
                """);
        final JsonNode criterion = mapper.readTree("{\"formula\": \"x * 2\"}");
        when(contents.read(contentId)).thenReturn(new ReadableContent(contentId, "teacher-1", 100, QuizMode.STANDARD, List.of(
                new ReadableContent.Question(9L, "El doble de {x}", "CALCULATED_MULTIPLE_CHOICE",
                        new BigDecimal("100.00"), payload, criterion))));
        when(draws.drawOrGet(attemptId, 9L, ar.edu.utn.frc.tup.p4.models.ItemType.CALCULATED_MULTIPLE_CHOICE,
                payload, criterion)).thenReturn(new ar.edu.utn.frc.tup.p4.models.CalculatedDrawResult(attemptId, 9L,
                        java.util.Map.of("x", new BigDecimal("4")),
                        List.of(new BigDecimal("12"), new BigDecimal("8"), new BigDecimal("3"))));

        final JsonNode shown = reader.studentView("student-1", attemptId).questions().getFirst().payload();

        assertEquals("[12,8,3]", shown.path("options").toString());
        assertFalse(shown.has("correct_index"));
    }

    @Test
    @DisplayName("HU74 - student-view devuelve challenge_id del contenido del intento para pedir el mundo del arcade")
    void studentViewCarriesTheChallengeIdOfTheAttemptsContent() throws Exception {
        final UUID challengeId = UUID.fromString("3f2b8c4e-6a1d-4e7f-9b2a-1c5d8e9f0a12");
        when(contents.read(contentId)).thenReturn(new ReadableContent(contentId, "teacher-1", 100, QuizMode.STANDARD,
                content.questions(), PresentationMode.ARCADE, NavigationMode.FREE, LevelKind.WALKWAY, challengeId, false, true, List.of()));

        final StudentContentResponse response = reader.studentView("student-1", attemptId);
        final JsonNode serialized = mapper.readTree(mapper.writeValueAsString(response));

        assertEquals(challengeId, response.challengeId());
        assertEquals(challengeId.toString(), serialized.path("challenge_id").asText());
    }

    @Test
    @DisplayName("HU74 - student-view devuelve challenge_id null cuando el contenido no tiene desafio")
    void studentViewCarriesANullChallengeIdWhenTheContentHasNoChallenge() throws Exception {
        final StudentContentResponse response = reader.studentView("student-1", attemptId);
        final JsonNode serialized = mapper.readTree(mapper.writeValueAsString(response));

        assertNull(response.challengeId());
        assertTrue(serialized.has("challenge_id"), "El campo viaja aunque sea null");
        assertTrue(serialized.path("challenge_id").isNull());
    }

    @Test
    @DisplayName("HU38 review: un tipo de item desconocido no rompe la vista del alumno con 500")
    void anUnknownItemTypeDoesNotBreakStudentView() {
        final ReadableContent unknownContent = new ReadableContent(contentId, "teacher-1", 100, QuizMode.STANDARD, List.of(
                new ReadableContent.Question(99L, "Pregunta futura", "FUTURE_UNKNOWN_TYPE",
                        new BigDecimal("100.00"), mapper.createObjectNode(), mapper.createObjectNode())));
        when(contents.read(contentId)).thenReturn(unknownContent);

        final StudentContentResponse response = reader.studentView("student-1", attemptId);

        assertEquals(1, response.questions().size());
        assertEquals("FUTURE_UNKNOWN_TYPE", response.questions().getFirst().type());
    }
}
