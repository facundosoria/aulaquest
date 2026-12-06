package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.contents.DraftSavedResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.SaveDraftRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.StudentContentResponse;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.AttemptAccess;
import ar.edu.utn.frc.tup.p4.models.NavigationMode;
import ar.edu.utn.frc.tup.p4.models.OnTimeLimit;
import ar.edu.utn.frc.tup.p4.models.QuizMode;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.security.OwnershipDeniedException;
import ar.edu.utn.frc.tup.p4.services.QuestionDrawService;
import ar.edu.utn.frc.tup.p4.services.WizardAttemptErrors;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * HU107-CA1 - Tests unitarios de {@link DraftService} (HU47, HU65, HU79, HU100, CI-53).
 *
 * <p>El mapper es el real; los repositorios y el formato de respuestas se mockean. Cada rama afirma el
 * status y el mensaje del error, y que un rechazo nunca llega a guardar el borrador.</p>
 */
@ExtendWith(MockitoExtension.class)
class DraftServiceTest {

    /** Instante fijo del reloj. */
    private static final Instant NOW = Instant.parse("2026-10-20T12:00:00Z");

    /** El alumno dueno. */
    private static final String STUDENT = "student-1";

    /** El intento. */
    private static final UUID ATTEMPT = UUID.fromString("00000000-0000-0000-0000-0000000000a1");

    /** El contenido del intento. */
    private static final UUID CONTENT = UUID.fromString("00000000-0000-0000-0000-0000000000c1");

    /** Intentos. */
    @Mock
    private DraftAttemptRepository drafts;

    /** Contenidos. */
    @Mock
    private ContentRepository contents;

    /** Evaluaciones. */
    @Mock
    private EvaluationRepository evaluations;

    /** Formato de las respuestas. */
    @Mock
    private DraftAnswers answers;

    /** Contexto de persistencia. */
    @Mock
    private EntityManager entityManager;

    /** El mapper real. */
    private final JsonMapper mapper = JsonMapper.builder().build();

    /** Servicio bajo prueba. */
    private DraftService service;

    @BeforeEach
    void setUp() {
        final Clock fixedClock = Clock.fixed(NOW, ZoneOffset.UTC);
        service = new DraftService(drafts, contents, mapper, fixedClock, answers,
                new AttemptWriteGuard(drafts, evaluations, entityManager, fixedClock),
                mock(QuestionDrawService.class));
    }

    private static DraftAttemptEntity draft(final String presented, final String savedAnswers) {
        return DraftAttemptEntity.builder().correctionDeadlineHours(72)
                .id(UUID.randomUUID())
                .deliveryId(ATTEMPT)
                .contentId(CONTENT)
                .studentId(STUDENT)
                .presentedVersions(presented)
                .answers(savedAnswers)
                .closed(false)
                .updatedAt(Instant.parse("2026-10-20T10:00:00Z"))
                .build();
    }

    private static AttemptAccess access() {
        return new AttemptAccess(STUDENT, CONTENT, ATTEMPT, null);
    }

    private void givenLocked(final DraftAttemptEntity draft) {
        when(drafts.lockByDeliveryId(ATTEMPT)).thenReturn(Optional.of(draft));
    }

    private void givenComposed(final Long... versions) {
        when(contents.findComposedVersionIds(CONTENT)).thenReturn(Set.of(versions));
    }

    private JsonNode json(final String text) {
        return mapper.readTree(text);
    }

    @Test
    @DisplayName("HU107-CA1 · HU47: abrir un intento inexistente responde 404 y uno ajeno 403")
    void open_unknownIsNotFoundAndForeignIsForbidden() {
        when(drafts.findByDeliveryId(ATTEMPT)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.open(STUDENT, ATTEMPT))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(ex.getReason()).isEqualTo("no existe el intento");
                });

        when(drafts.findByDeliveryId(ATTEMPT)).thenReturn(Optional.of(draft(null, null)));
        assertThatThrownBy(() -> service.open("otro-alumno", ATTEMPT))
                .isInstanceOfSatisfying(OwnershipDeniedException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(ex.getReason()).isEqualTo("el intento no pertenece al alumno");
                });
    }

    @Test
    @DisplayName("HU107-CA1 · HU102: abrir un intento propio devuelve su plazo y lo que hace el motor al vencer")
    void open_ownAttempt_returnsTheDeadlineAndTheAction() {
        final DraftAttemptEntity own = draft(null, null);
        own.setClosesAt(Instant.parse("2026-10-21T00:00:00Z"));
        own.setOnTimeLimit(OnTimeLimit.MARK_LATE);
        when(drafts.findByDeliveryId(ATTEMPT)).thenReturn(Optional.of(own));

        final AttemptAccess opened = service.open(STUDENT, ATTEMPT);

        assertThat(opened.studentId()).isEqualTo(STUDENT);
        assertThat(opened.contentId()).isEqualTo(CONTENT);
        assertThat(opened.closesAt()).isEqualTo(Instant.parse("2026-10-21T00:00:00Z"));
        assertThat(opened.onTimeLimit()).isEqualTo(OnTimeLimit.MARK_LATE);
    }

    @Test
    @DisplayName("HU107-CA1 · CI-53: si la composicion cambio durante la lectura, present responde 409 y no guarda")
    void present_whenTheCompositionChanged_isConflict() {
        final DraftAttemptEntity locked = draft(null, null);
        givenLocked(locked);
        givenComposed(1L, 2L);

        assertThatThrownBy(() -> service.present(access(), Set.of(1L)))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(ex.getReason()).isEqualTo("la composicion cambio durante la lectura");
                });
        assertThat(locked.getPresentedVersions()).isNull();
        verify(drafts, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU65: la primera lectura fija las versiones presentadas y, sin borrador, no hay respuestas")
    void present_theFirstReadFixesThePresentedVersions() {
        final DraftAttemptEntity locked = draft(null, null);
        givenLocked(locked);
        givenComposed(2L, 1L);

        assertThat(service.present(access(), Set.of(1L, 2L))).isEmpty();

        assertThat(mapper.readTree(locked.getPresentedVersions())).isEqualTo(json("[1,2]"));
        verify(drafts).saveAndFlush(locked);
    }

    @Test
    @DisplayName("H-06 - un guardado con una respuesta mal formada responde 400 y deja el borrador anterior sin tocar")
    void save_withABadShape_keepsThePreviousDraft() {
        final DraftAttemptEntity locked = draft("[1]", "[guardado]");
        givenLocked(locked);
        final SaveDraftRequest request = new SaveDraftRequest(List.of(
                new StudentContentResponse.Answer(1L, json("{\"value\":\"si\"}"))));
        when(answers.replaceAll(any(), any(), any())).thenThrow(new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "answers: value tiene que ser verdadero o falso (version 1)"));

        assertThatThrownBy(() -> service.save(STUDENT, ATTEMPT, request))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(ex.getReason()).isEqualTo("answers: value tiene que ser verdadero o falso (version 1)");
                });
        assertThat(locked.getAnswers()).isEqualTo("[guardado]");
        verify(drafts, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU65: las versiones ya presentadas no cambian: otro conjunto responde 409")
    void present_withOtherPresentedVersions_isConflict() {
        givenLocked(draft("[1,3]", null));
        givenComposed(1L, 2L);

        assertThatThrownBy(() -> service.present(access(), Set.of(1L, 2L)))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(ex.getReason()).isEqualTo("las versiones presentadas no pueden cambiar");
                });
        verify(drafts, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU47: releer un intento con borrador devuelve lo guardado y cuando, sin escribir")
    void present_withASavedDraft_returnsItWithoutWriting() {
        givenLocked(draft("[1,2]", "[guardado]"));
        givenComposed(1L, 2L);
        final JsonNode response = json("{\"value\":true}");
        when(answers.read("[guardado]")).thenReturn(List.of(new DraftAnswers.StoredAnswer(1L, response)));

        final Optional<StudentContentResponse.Draft> read = service.present(access(), Set.of(1L, 2L));

        assertThat(read).hasValueSatisfying(saved -> {
            assertThat(saved.answers()).singleElement().satisfies(answer -> {
                assertThat(answer.itemVersionId()).isEqualTo(1L);
                assertThat(answer.response()).isEqualTo(response);
            });
            assertThat(saved.savedAt()).isEqualTo(Instant.parse("2026-10-20T10:00:00Z"));
        });
        verify(drafts, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU47: guardar el borrador de un intento inexistente responde 404 y de uno ajeno 403")
    void save_unknownIsNotFoundAndForeignIsForbidden() {
        final SaveDraftRequest request = new SaveDraftRequest(List.of());
        when(drafts.lockByDeliveryId(ATTEMPT)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.save(STUDENT, ATTEMPT, request))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex ->
                        assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));

        givenLocked(draft("[1]", null));
        assertThatThrownBy(() -> service.save("otro-alumno", ATTEMPT, request))
                .isInstanceOfSatisfying(OwnershipDeniedException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(ex.getReason()).isEqualTo("el intento no pertenece al alumno");
                });
        verify(drafts, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU79-CA6: en el mago el borrador no se guarda por lote, solo lo escribe la confirmacion")
    void save_inAWizardAttempt_isRejected() {
        givenLocked(draft("[1]", null));
        when(contents.findQuizModeById(CONTENT)).thenReturn(Optional.of(QuizMode.WIZARD));

        assertThatThrownBy(() -> service.save(STUDENT, ATTEMPT, new SaveDraftRequest(List.of())))
                .isInstanceOfSatisfying(TheoryException.class, ex -> {
                    assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_ATTEMPT_SEQUENTIAL_ONLY);
                    assertThat(ex.getReason()).isEqualTo(WizardAttemptErrors.SEQUENTIAL_ONLY);
                });
        verify(drafts, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU65: no se guarda sobre un intento cuyas preguntas todavia no se leyeron")
    void save_beforeReadingTheQuestions_isConflict() {
        givenLocked(draft(null, null));

        assertThatThrownBy(() -> service.save(STUDENT, ATTEMPT, new SaveDraftRequest(List.of())))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(ex.getReason()).isEqualTo("primero hay que leer las preguntas del intento");
                });
        verify(drafts, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU47: un guardado reemplaza el borrador, devuelve la hora del reloj y guarda")
    void save_replacesTheDraftAtTheClockInstant() {
        final DraftAttemptEntity locked = draft("[1,2]", null);
        givenLocked(locked);
        givenComposed(1L, 2L, 3L);
        final SaveDraftRequest request = new SaveDraftRequest(List.of());
        when(answers.replaceAll(request, Set.of(1L, 2L), List.of())).thenReturn("[nuevo]");
        when(contents.findById(CONTENT)).thenReturn(Optional.of(new ContentEntity(TestOrganizations.PRIMARY, CONTENT, "prof", NOW)));

        final DraftSavedResponse saved = service.save(STUDENT, ATTEMPT, request);

        assertThat(saved.savedAt()).isEqualTo(NOW);
        assertThat(locked.getAnswers()).isEqualTo("[nuevo]");
        assertThat(locked.getUpdatedAt()).isEqualTo(NOW);
        verify(drafts).saveAndFlush(locked);
    }

    @Test
    @DisplayName("H-06 - el guardado le pasa a la validacion las respuestas ya guardadas, para no revalidar las que no cambian")
    void save_givesTheStoredAnswersToTheShapeValidation() {
        final DraftAttemptEntity locked = draft("[1]", "[viejo]");
        givenLocked(locked);
        givenComposed(1L);
        final SaveDraftRequest request = new SaveDraftRequest(List.of());
        final List<DraftAnswers.StoredAnswer> stored = List.of(new DraftAnswers.StoredAnswer(1L, json("{\"value\":true}")));
        when(answers.read("[viejo]")).thenReturn(stored);
        when(answers.replaceAll(request, Set.of(1L), stored)).thenReturn("[nuevo]");
        when(contents.findById(CONTENT)).thenReturn(Optional.of(new ContentEntity(TestOrganizations.PRIMARY, CONTENT, "prof", NOW)));

        service.save(STUDENT, ATTEMPT, request);

        assertThat(locked.getAnswers()).isEqualTo("[nuevo]");
    }

    @Test
    @DisplayName("HU107-CA1 · HU74: en un contenido de solo avanzar no se cambia ni se borra una respuesta ya dada")
    void save_inAForwardOnlyContent_keepsTheAnswersAlreadyGiven() {
        final DraftAttemptEntity locked = draft("[1]", "[viejo]");
        givenLocked(locked);
        givenComposed(1L);
        final SaveDraftRequest request = new SaveDraftRequest(List.of());
        when(answers.replaceAll(eq(request), eq(Set.of(1L)), any())).thenReturn("[nuevo]");
        final ContentEntity forwardOnly = new ContentEntity(TestOrganizations.PRIMARY, CONTENT, "prof", NOW);
        forwardOnly.setNavigation(NavigationMode.FORWARD_ONLY);
        when(contents.findById(CONTENT)).thenReturn(Optional.of(forwardOnly));
        when(answers.read("[viejo]")).thenReturn(List.of(new DraftAnswers.StoredAnswer(1L, json("{\"value\":true}"))));
        when(answers.read("[nuevo]")).thenReturn(List.of());

        assertThatThrownBy(() -> service.save(STUDENT, ATTEMPT, request))
                .isInstanceOfSatisfying(TheoryException.class, ex ->
                        assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_ATTEMPT_FORWARD_ONLY));
        assertThat(locked.getAnswers()).isEqualTo("[viejo]");
        verify(drafts, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU102: pasado el plazo del intento, el guardado responde 409 y no escribe")
    void save_afterTheDeadline_isRejected() {
        final DraftAttemptEntity locked = draft("[1]", null);
        locked.setClosesAt(Instant.parse("2026-10-20T11:00:00Z"));
        givenLocked(locked);
        givenComposed(1L);
        when(answers.replaceAll(any(), any(), any())).thenReturn("[nuevo]");
        when(contents.findById(CONTENT)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.save(STUDENT, ATTEMPT, new SaveDraftRequest(List.of())))
                .isInstanceOfSatisfying(TheoryException.class, ex ->
                        assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_ATTEMPT_DEADLINE_PASSED));
        verify(drafts, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU65: confirmar una respuesta antes de leer las preguntas responde 409 READ_FIRST")
    void appendAnswer_beforeReadingTheQuestions_isConflict() {
        givenLocked(draft(null, null));

        assertThatThrownBy(() -> service.appendAnswer(STUDENT, ATTEMPT, 1L, json("true")))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(ex.getReason()).isEqualTo("primero hay que leer las preguntas del intento");
                });
        verify(drafts, never()).saveAndFlush(any());
    }

    @ParameterizedTest(name = "[{index}] version={0}")
    @CsvSource(value = {"NIL", "9", "3"}, nullValues = "NIL")
    @DisplayName("HU107-CA1 · HU79: una version ausente, ajena o compuesta pero no presentada responde 400 UNKNOWN_VERSION")
    void appendAnswer_withAVersionThatCannotBeAnswered_isBadRequest(final Long version) {
        givenLocked(draft("[1,2]", null));
        // La 3 esta compuesta pero no se le presento al alumno; la 9 no es del contenido.
        lenient().when(contents.findComposedVersionIds(CONTENT)).thenReturn(Set.of(1L, 2L, 3L));

        assertThatThrownBy(() -> service.appendAnswer(STUDENT, ATTEMPT, version, json("true")))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(ex.getReason()).isEqualTo("item_version_id: version desconocida, ajena o no presentada");
                });
        verify(drafts, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU79: confirmar otra vez la misma respuesta devuelve lo mismo y no escribe")
    void appendAnswer_theSameAnswerAgain_isIdempotent() {
        givenLocked(draft("[1]", "[guardado]"));
        givenComposed(1L);
        final JsonNode normalized = json("{\"value\":true}");
        when(answers.normalize(1L, normalized, normalized)).thenReturn(normalized);
        when(answers.read("[guardado]")).thenReturn(List.of(new DraftAnswers.StoredAnswer(1L, normalized)));

        assertThat(service.appendAnswer(STUDENT, ATTEMPT, 1L, normalized)).isEqualTo(normalized);

        verify(drafts, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("H-06 · HU79: reconfirmar una respuesta guardada con una forma vieja le pasa la guardada a la validacion y es idempotente")
    void appendAnswer_givesThePreviousAnswerToTheShapeValidation() {
        givenLocked(draft("[1,2]", "[guardado]"));
        givenComposed(1L, 2L);
        final JsonNode historic = json("{\"answer\":\"x\",\"otra\":1}");
        when(answers.read("[guardado]")).thenReturn(List.of(new DraftAnswers.StoredAnswer(1L, historic)));
        when(answers.normalize(1L, historic, historic)).thenReturn(historic);

        assertThat(service.appendAnswer(STUDENT, ATTEMPT, 1L, historic)).isEqualTo(historic);

        verify(answers).normalize(1L, historic, historic);
        verify(answers, never()).normalize(any(), any());
        verify(drafts, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU79: otra respuesta a una pregunta ya confirmada se rechaza con 409 y la version")
    void appendAnswer_aDifferentAnswer_isLocked() {
        givenLocked(draft("[1]", "[guardado]"));
        givenComposed(1L);
        final JsonNode given = json("{\"value\":false}");
        when(answers.normalize(eq(1L), eq(given), any())).thenReturn(given);
        when(answers.read("[guardado]")).thenReturn(List.of(new DraftAnswers.StoredAnswer(1L, json("{\"value\":true}"))));

        assertThatThrownBy(() -> service.appendAnswer(STUDENT, ATTEMPT, 1L, given))
                .isInstanceOfSatisfying(TheoryException.class, ex -> {
                    assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_ATTEMPT_ANSWER_LOCKED);
                    assertThat(ex.params()).containsEntry("itemVersionId", 1L);
                });
        verify(drafts, never()).saveAndFlush(any());
    }

    @ParameterizedTest(name = "[{index}] cerrado={0} evaluacion={1}")
    @CsvSource({"true,false", "false,true"})
    @DisplayName("HU107-CA1 · HU65: una respuesta nueva sobre un intento cerrado, o con evaluacion, responde 409")
    void appendAnswer_onAClosedAttempt_isConflict(final boolean closed, final boolean hasEvaluation) {
        final DraftAttemptEntity locked = draft("[1]", null);
        locked.setClosed(closed);
        givenLocked(locked);
        givenComposed(1L);
        when(answers.normalize(any(), any(), any())).thenReturn(json("true"));
        when(answers.read(null)).thenReturn(List.of());
        if (!closed) {
            when(evaluations.existsByDeliveryId(ATTEMPT)).thenReturn(hasEvaluation);
        }

        assertThatThrownBy(() -> service.appendAnswer(STUDENT, ATTEMPT, 1L, json("true")))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(ex.getReason()).isEqualTo("la entrega ya fue cerrada");
                });
        verify(drafts, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU79: una respuesta nueva se agrega al borrador, con la hora del reloj, y se devuelve normalizada")
    void appendAnswer_aNewAnswer_isAppendedAndSaved() {
        final DraftAttemptEntity locked = draft("[1,2]", "[guardado]");
        givenLocked(locked);
        givenComposed(1L, 2L);
        final JsonNode normalized = json("{\"value\":true}");
        final DraftAnswers.StoredAnswer first = new DraftAnswers.StoredAnswer(1L, json("{\"value\":false}"));
        when(answers.normalize(2L, normalized, null)).thenReturn(normalized);
        when(answers.read("[guardado]")).thenReturn(List.of(first));
        when(evaluations.existsByDeliveryId(ATTEMPT)).thenReturn(false);
        when(answers.serialize(List.of(first, new DraftAnswers.StoredAnswer(2L, normalized)))).thenReturn("[dos]");

        assertThat(service.appendAnswer(STUDENT, ATTEMPT, 2L, normalized)).isEqualTo(normalized);

        assertThat(locked.getAnswers()).isEqualTo("[dos]");
        assertThat(locked.getUpdatedAt()).isEqualTo(NOW);
        verify(drafts).saveAndFlush(locked);
    }

    @Test
    @DisplayName("HU107-CA1 · HU100: sin orden aleatorio se devuelve el orden compuesto tal cual, sin bloquear ni guardar")
    void questionOrder_withoutShuffle_returnsTheComposedOrderUntouched() {
        final List<Long> composed = List.of(3L, 1L, 2L);

        assertThat(service.questionOrder(access(), composed, false)).isSameAs(composed);

        verify(drafts, never()).lockByDeliveryId(any());
        verify(drafts, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU100: el primer sorteo es una permutacion de lo compuesto y queda guardado")
    void questionOrder_theFirstDraw_isAPermutationAndIsStored() {
        final DraftAttemptEntity locked = draft("[1,2,3]", null);
        givenLocked(locked);

        final List<Long> drawn = service.questionOrder(access(), List.of(1L, 2L, 3L), true);

        assertThat(drawn).containsExactlyInAnyOrder(1L, 2L, 3L);
        assertThat(locked.getQuestionOrder()).isEqualTo(drawn.toString().replace(" ", ""));
        verify(drafts).saveAndFlush(locked);
    }

    @Test
    @DisplayName("HU107-CA1 · HU100: una segunda lectura devuelve el orden ya sorteado, sin sortear de nuevo")
    void questionOrder_aSavedOrder_isReturnedAsIs() {
        final DraftAttemptEntity locked = draft("[1,2,3]", null);
        locked.order("[3,1,2]");
        givenLocked(locked);

        assertThat(service.questionOrder(access(), List.of(1L, 2L, 3L), true)).containsExactly(3L, 1L, 2L);

        verify(drafts, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("HU107-CA1 · CI-53 / HU100: si la composicion cambio despues del sorteo, la lectura responde 409")
    void questionOrder_whenTheCompositionChangedAfterTheDraw_isConflict() {
        final DraftAttemptEntity locked = draft("[1,2,3]", null);
        locked.order("[3,1,2]");
        givenLocked(locked);

        assertThatThrownBy(() -> service.questionOrder(access(), List.of(1L, 2L, 4L), true))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(ex.getReason()).isEqualTo("la composicion cambio durante la lectura");
                });
        verify(drafts, never()).saveAndFlush(any());
    }
}
