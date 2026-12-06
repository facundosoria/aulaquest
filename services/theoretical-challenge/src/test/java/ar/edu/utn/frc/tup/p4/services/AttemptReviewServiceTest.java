package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.attempts.AttemptReviewBlank;
import ar.edu.utn.frc.tup.p4.dtos.attempts.AttemptReviewQuestion;
import ar.edu.utn.frc.tup.p4.dtos.attempts.AttemptReviewResponse;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentItemEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.IntegrityFlagEntity;
import ar.edu.utn.frc.tup.p4.entities.IntegrityFlagResolutionEntity;
import ar.edu.utn.frc.tup.p4.entities.ManualCorrectionEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.grading.impl.ClozeCorrector;
import ar.edu.utn.frc.tup.p4.grading.impl.ClozeCorrector.BlankScore;
import ar.edu.utn.frc.tup.p4.models.AttemptAccess;
import ar.edu.utn.frc.tup.p4.models.AttemptResultStatus;
import ar.edu.utn.frc.tup.p4.models.CalculatedDrawResult;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.models.IntegrityFlagCode;
import ar.edu.utn.frc.tup.p4.models.IntegrityResolutionAction;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.QuestionOutcome;
import ar.edu.utn.frc.tup.p4.repositories.AttemptDrawnItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.IntegrityFlagRepository;
import ar.edu.utn.frc.tup.p4.repositories.IntegrityFlagResolutionRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.MissingNode;
import tools.jackson.databind.node.NullNode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * HU107-CA1 - Tests unitarios de {@link AttemptReviewService} (HU74, tarea #8195).
 *
 * <p>Los colaboradores se mockean; el {@link JsonMapper} es el real. Cada test afirma lo que sale en la
 * revision (clave, puntaje, resultado por pregunta) y lo que no tiene que salir ni consultarse.</p>
 */
@ExtendWith(MockitoExtension.class)
class AttemptReviewServiceTest {

    /** El alumno que trae el gateway. */
    private static final String STUDENT = "student-1";

    /** El intento revisado. */
    private static final UUID ATTEMPT = UUID.fromString("00000000-0000-0000-0000-0000000000a1");

    /** El contenido del intento. */
    private static final UUID CONTENT_ID = UUID.fromString("00000000-0000-0000-0000-0000000000c1");

    /** La evaluacion de ese intento entregado. */
    private static final UUID EVALUATION = UUID.fromString("00000000-0000-0000-0000-0000000000e1");

    /** Lo que vale cada pregunta del contenido de prueba. */
    private static final BigDecimal POINTS = new BigDecimal("50.00");

    /** Intento y dueno. */
    @Mock
    private DraftReadPort drafts;

    /** Evaluaciones. */
    @Mock
    private EvaluationRepository evaluations;

    /** Contenidos. */
    @Mock
    private ContentRepository contents;

    /** Puntaje por pregunta. */
    @Mock
    private EvaluationItemRepository evaluationItems;

    /** Clave y respuestas de la correccion. */
    @Mock
    private GradingService grading;

    /** Puntaje por hueco. */
    @Mock
    private ClozeCorrector clozeCorrector;

    /** Sorteo de las calculadas. */
    @Mock
    private CalculatedDrawService calculatedDraws;

    /** Resultado de las formulas. */
    @Mock
    private FormulaEvaluator formulas;

    /** HU121: la devolucion del docente. */
    @Mock
    private ManualCorrectionRepository manualCorrections;

    /** O-6: regla unica de la autoridad de la nota. */
    @Mock
    private GradeRevisionService revisions;

    /** Alertas de integridad de la entrega: a que pregunta apunta cada anulacion. */
    @Mock
    private IntegrityFlagRepository integrityFlags;

    /** Asientos de anulacion (ANNUL_ITEM, ANNUL_ATTEMPT) de la entrega. */
    @Mock
    private IntegrityFlagResolutionRepository integrityResolutions;

    /** HU74: la liberacion de la correccion que decide el Motor. */
    @Mock
    private StudentCorrectionReleasePort releases;

    /** La decision del Motor para la liberacion NEVER: solo la nota. */
    private static final StudentCorrectionReleasePort.Decision NEVER =
            new StudentCorrectionReleasePort.Decision(StudentCorrectionReleasePort.CorrectionRelease.NEVER, false);

    /** El desafio del Motor del contenido. */
    private static final UUID CHALLENGE_ID = UUID.fromString("8f14e45f-ceea-467a-9a36-dedd4b3b7e11");

    /** Mapper real: lee las claves guardadas como texto. */
    private final JsonMapper mapper = JsonMapper.builder().build();

    /** Servicio bajo prueba. */
    private AttemptReviewService service;

    /** Las lecturas cortas, corridas en el momento. */
    private InlineReadOnlyTransactions reads;

    @BeforeEach
    void setUp() {
        // HU74: por defecto el Motor libera la correccion (ON_PASS aprobado), asi estos casos prueban la de siempre.
        lenient().when(releases.decision(any(), any(), any())).thenReturn(new StudentCorrectionReleasePort.Decision(
                StudentCorrectionReleasePort.CorrectionRelease.ON_PASS, true));
        reads = new InlineReadOnlyTransactions();
        service = new AttemptReviewService(drafts, evaluations, contents, evaluationItems, grading, clozeCorrector,
                calculatedDraws, formulas, mapper, manualCorrections, revisions,
                new QuestionDrawService(mock(AttemptDrawnItemRepository.class), contents),
                integrityFlags, integrityResolutions, new StudentCorrectionPolicy(releases, contents, reads), reads);
    }

    private static ItemVersionEntity version(final long id, final ItemType type, final String criterion) {
        final ItemVersionEntity version = new ItemVersionEntity();
        version.setId(id);
        version.setType(type);
        version.setStatement("Enunciado " + id);
        version.setCriterion(criterion);
        version.setPayload("{\"payload\":" + id + "}");
        return version;
    }

    /** Un contenido con una pregunta por version, con ids de fila 100, 101, ... y orden 1, 2, ... */
    private static ContentEntity contentOf(final ItemVersionEntity... versions) {
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, CONTENT_ID, "prof-1", Instant.parse("2026-09-01T00:00:00Z"));
        content.setGradeScale(10);
        content.setChallengeId(CHALLENGE_ID);
        for (int i = 0; i < versions.length; i++) {
            final ContentItemEntity item = content.addItem(versions[i], i + 1, POINTS);
            item.setId(100L + i);
        }
        return content;
    }

    private static EvaluationEntity evaluation(final String status, final BigDecimal grade) {
        return EvaluationEntity.builder()
                .id(EVALUATION)
                .deliveryId(ATTEMPT)
                .contentId(CONTENT_ID)
                .status(status)
                .grade(grade)
                .correction("IMMEDIATE")
                .answersSnapshot("[]")
                .build();
    }

    private void givenSubmitted(final EvaluationEntity evaluation, final ContentEntity content) {
        when(drafts.open(STUDENT, ATTEMPT)).thenReturn(new AttemptAccess(STUDENT, CONTENT_ID, ATTEMPT, null));
        when(evaluations.findByDeliveryId(ATTEMPT)).thenReturn(Optional.of(evaluation));
        when(contents.findById(CONTENT_ID)).thenReturn(Optional.of(content));
    }

    private void givenScores(final EvaluationEntity evaluation, final EvaluationItemEntity... scores) {
        when(evaluationItems.findByEvaluationId(evaluation.getId())).thenReturn(List.of(scores));
    }

    private JsonNode json(final String text) {
        return mapper.readTree(text);
    }

    @Test
    @DisplayName("HU74 NEVER: un GRADED muestra la nota, sin puntaje, resultado ni clave, y submitted_answers_visible false")
    void review_gradedAttemptWithoutCorrection_hidesScoresAndKeys() {
        when(releases.decision(TestOrganizations.PRIMARY, CHALLENGE_ID, ATTEMPT)).thenReturn(NEVER);
        final ItemVersionEntity mc = version(7L, ItemType.MULTIPLE_CHOICE, "{\"correct_index\":1}");
        final ContentEntity content = contentOf(mc);
        // HU74: el interruptor viejo ya no decide nada; prenderlo no cambia la respuesta.
        content.setShowCorrection(true);
        final EvaluationEntity graded = evaluation(EvaluationStatus.FINAL, new BigDecimal("80.00"));
        givenSubmitted(graded, content);
        final JsonNode given = json("{\"selected\":1}");
        when(grading.savedResponses("[]")).thenReturn(Map.of(7L, given));

        final AttemptReviewResponse review = service.review(STUDENT, ATTEMPT);

        assertThat(review.status()).isEqualTo(AttemptResultStatus.GRADED);
        assertThat(review.grade()).isEqualByComparingTo("80.00");
        assertThat(review.correctionVisible()).isFalse();
        assertThat(review.answersRevealed()).isFalse();
        final AttemptReviewQuestion question = review.questions().get(0);
        assertThat(question.answered()).isTrue();
        assertThat(question.studentResponse()).as("NEVER: solo la nota, tampoco la respuesta").isNull();
        assertThat(question.outcome()).isNull();
        assertThat(question.pointsObtained()).isNull();
        assertThat(question.pointsPossible()).isNull();
        assertThat(question.correctAnswer()).isNull();
        assertThat(question.gradingItemVersionId()).isNull();
        assertThat(question.gradingPayload()).isNull();
        assertThat(question.gradingResponse()).isNull();
        assertThat(question.blanks()).isNull();
        verify(grading, never()).keyedAnswer(any(), any(), any(), any());
        verify(evaluationItems, never()).findByEvaluationId(any());
    }

    /** Un asiento de anulacion de la alerta dada, como lo deja IntegrityResolutionService. */
    private static IntegrityFlagResolutionEntity annulment(final UUID flagId, final IntegrityResolutionAction action,
                                                           final String reason) {
        return IntegrityFlagResolutionEntity.builder()
                .id(UUID.randomUUID())
                .flagId(flagId)
                .evaluationId(EVALUATION)
                .action(action)
                .reason(reason)
                .actorId("prof-1")
                .resolvedAt(Instant.parse("2026-10-30T12:00:00Z"))
                .build();
    }

    /** Una alerta de integridad sobre la version dada, en la entrega de prueba. */
    private static IntegrityFlagEntity flagOn(final long versionId) {
        return new IntegrityFlagEntity(UUID.randomUUID(), ATTEMPT, EVALUATION, versionId,
                IntegrityFlagCode.EXTERNAL_PASTE, "{}", Instant.parse("2026-10-30T11:00:00Z"));
    }

    @Test
    @DisplayName("una pregunta anulada con ANNUL_ITEM sale annulled, sin motivo para el alumno; la otra no")
    void review_anItemAnnulledByIntegrity_saysSoWithoutItsReason() {
        final ContentEntity content = contentOf(version(7L, ItemType.MULTIPLE_CHOICE, "{\"correct_index\":1}"),
                version(8L, ItemType.MULTIPLE_CHOICE, "{\"correct_index\":0}"));
        final EvaluationEntity graded = evaluation(EvaluationStatus.FINAL, new BigDecimal("50.00"));
        givenSubmitted(graded, content);
        final IntegrityFlagEntity flag = flagOn(7L);
        when(integrityFlags.findByEvaluationIdOrderByCreatedAtAscIdAsc(EVALUATION))
                .thenReturn(List.of(flag));
        when(integrityResolutions.findVigentesByEvaluationIdAndActionIn(
                eq(EVALUATION), any())).thenReturn(List.of(annulment(flag.getId(),
                IntegrityResolutionAction.ANNUL_ITEM, "Copio de otro alumno")));

        final AttemptReviewResponse review = service.review(STUDENT, ATTEMPT);

        assertThat(review.annulled()).isFalse();
        assertThat(review.questions().get(0).annulled()).isTrue();
        assertThat(review.questions().get(0).annulmentReason()).isNull();
        assertThat(review.questions().get(1).annulled()).isFalse();
        assertThat(review.questions().get(1).annulmentReason()).isNull();
    }

    @Test
    @DisplayName("ANNUL_ATTEMPT marca el intento y cada pregunta, con el motivo del intento")
    void review_anAttemptAnnulledByIntegrity_marksTheAttemptAndEveryQuestion() {
        final ContentEntity content = contentOf(version(7L, ItemType.MULTIPLE_CHOICE, "{\"correct_index\":1}"),
                version(8L, ItemType.MULTIPLE_CHOICE, "{\"correct_index\":0}"));
        final EvaluationEntity graded = evaluation(EvaluationStatus.FINAL, BigDecimal.ZERO);
        givenSubmitted(graded, content);
        final IntegrityFlagEntity flag = flagOn(7L);
        when(integrityFlags.findByEvaluationIdOrderByCreatedAtAscIdAsc(EVALUATION))
                .thenReturn(List.of(flag));
        when(integrityResolutions.findVigentesByEvaluationIdAndActionIn(
                eq(EVALUATION), any())).thenReturn(List.of(annulment(flag.getId(),
                IntegrityResolutionAction.ANNUL_ATTEMPT, "Entrego con ayuda externa")));

        final AttemptReviewResponse review = service.review(STUDENT, ATTEMPT);

        assertThat(review.annulled()).isTrue();
        assertThat(review.questions()).allSatisfy(question -> {
            assertThat(question.annulled()).isTrue();
            assertThat(question.annulmentReason()).isNull();
        });
    }

    @Test
    @DisplayName("HU74: con la liberacion NEVER la anulacion no sale, como el puntaje")
    void review_withoutCorrection_hidesTheAnnulment() {
        when(releases.decision(TestOrganizations.PRIMARY, CHALLENGE_ID, ATTEMPT)).thenReturn(NEVER);
        final ContentEntity content = contentOf(version(7L, ItemType.MULTIPLE_CHOICE, "{\"correct_index\":1}"));
        final EvaluationEntity graded = evaluation(EvaluationStatus.FINAL, BigDecimal.ZERO);
        givenSubmitted(graded, content);
        final IntegrityFlagEntity flag = flagOn(7L);
        when(integrityFlags.findByEvaluationIdOrderByCreatedAtAscIdAsc(EVALUATION))
                .thenReturn(List.of(flag));
        when(integrityResolutions.findVigentesByEvaluationIdAndActionIn(
                eq(EVALUATION), any())).thenReturn(List.of(annulment(flag.getId(),
                IntegrityResolutionAction.ANNUL_ATTEMPT, "Entrego con ayuda externa")));

        final AttemptReviewResponse review = service.review(STUDENT, ATTEMPT);

        assertThat(review.annulled()).isFalse();
        assertThat(review.questions().get(0).annulled()).isFalse();
        assertThat(review.questions().get(0).annulmentReason()).isNull();
    }

    @Test
    @DisplayName("la vista del profesor ve la anulacion del intento y de cada pregunta, siempre")
    void reviewForTeacher_seesTheAnnulmentWithTheCorrectionOff() {
        final ContentEntity content = contentOf(version(7L, ItemType.MULTIPLE_CHOICE, "{\"correct_index\":1}"));
        content.setShowCorrection(false);
        final EvaluationEntity graded = evaluation(EvaluationStatus.FINAL, BigDecimal.ZERO);
        final IntegrityFlagEntity flag = flagOn(7L);
        when(integrityFlags.findByEvaluationIdOrderByCreatedAtAscIdAsc(EVALUATION))
                .thenReturn(List.of(flag));
        when(integrityResolutions.findVigentesByEvaluationIdAndActionIn(
                eq(EVALUATION), any())).thenReturn(List.of(annulment(flag.getId(),
                IntegrityResolutionAction.ANNUL_ATTEMPT, "Entrego con ayuda externa")));

        final AttemptReviewService.TeacherReview review = service.reviewForTeacher(content, graded);

        assertThat(review.annulled()).isTrue();
        assertThat(review.questions().get(0).annulled()).isTrue();
        assertThat(review.questions().get(0).annulmentReason()).isEqualTo("Entrego con ayuda externa");
    }

    @Test
    @DisplayName("una anulacion por pregunta sobrevive a la baja de su alerta: la pregunta sale annulled")
    void review_anItemAnnulledByAnFlagGivenUpAfterwards_stillSaysSo() {
        final ContentEntity content = contentOf(version(7L, ItemType.MULTIPLE_CHOICE, "{\"correct_index\":1}"),
                version(8L, ItemType.MULTIPLE_CHOICE, "{\"correct_index\":0}"));
        final EvaluationEntity graded = evaluation(EvaluationStatus.FINAL, new BigDecimal("50.00"));
        givenSubmitted(graded, content);
        final IntegrityFlagEntity flag = flagOn(7L);
        flag.markDeleted(Instant.parse("2026-10-31T09:00:00Z"));
        when(integrityFlags.findByEvaluationIdOrderByCreatedAtAscIdAsc(EVALUATION)).thenReturn(List.of(flag));
        when(integrityResolutions.findVigentesByEvaluationIdAndActionIn(
                eq(EVALUATION), any())).thenReturn(List.of(annulment(flag.getId(),
                IntegrityResolutionAction.ANNUL_ITEM, "Copio de otro alumno")));

        final AttemptReviewResponse review = service.review(STUDENT, ATTEMPT);

        assertThat(review.questions().get(0).annulled()).isTrue();
        assertThat(review.questions().get(0).annulmentReason()).isNull();
        assertThat(review.questions().get(1).annulled()).isFalse();
    }

    @Test
    @DisplayName("HU107-CA1 · HU74: sin evaluacion el intento no se entrego y la revision es un 409 sin ninguna clave")
    void review_withoutAnEvaluation_isConflict() {
        when(drafts.open(STUDENT, ATTEMPT)).thenReturn(new AttemptAccess(STUDENT, CONTENT_ID, ATTEMPT, null));
        when(evaluations.findByDeliveryId(ATTEMPT)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.review(STUDENT, ATTEMPT))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(ex.getReason()).isEqualTo("el intento todavia no se entrego");
                });
        verify(grading, never()).keyedAnswer(any(), any(), any(), any());
    }

    @ParameterizedTest(name = "liberacion {0}")
    @ValueSource(strings = {"ON_PASS", "AFTER_NODE_CLOSE", "UNAVAILABLE"})
    @DisplayName("HU74: un GRADED con la correccion retenida por el Motor trae la respuesta del alumno y nada mas")
    void review_gradedWithoutAVisiblePass_withholdsTheCorrection(final String release) {
        final StudentCorrectionReleasePort.Decision decision = "UNAVAILABLE".equals(release)
                ? StudentCorrectionReleasePort.Decision.WITHHELD
                : new StudentCorrectionReleasePort.Decision(
                        StudentCorrectionReleasePort.CorrectionRelease.valueOf(release), false);
        when(releases.decision(TestOrganizations.PRIMARY, CHALLENGE_ID, ATTEMPT)).thenReturn(decision);
        final ItemVersionEntity trueFalse = version(7L, ItemType.TRUE_FALSE, "{\"correct_value\":true}");
        final ContentEntity content = contentOf(trueFalse);
        final EvaluationEntity graded = evaluation(EvaluationStatus.FINAL, BigDecimal.ZERO);
        givenSubmitted(graded, content);
        final JsonNode given = json("{\"value\":false}");
        when(grading.savedResponses("[]")).thenReturn(Map.of(7L, given));

        final AttemptReviewResponse review = service.review(STUDENT, ATTEMPT);

        assertThat(review.grade()).isEqualByComparingTo("0");
        assertThat(review.correctionVisible()).isFalse();
        assertThat(review.answersRevealed()).isFalse();
        // Sin respuesta del Motor no se sabe si el profesor eligio solo la nota: las respuestas tampoco viajan.
        final boolean knownRelease = !"UNAVAILABLE".equals(release);
        assertThat(review.submittedAnswersVisible()).isEqualTo(knownRelease);
        assertThat(review.correctionRelease()).isEqualTo(knownRelease ? release : null);
        final AttemptReviewQuestion question = review.questions().get(0);
        assertThat(question.studentResponse()).isEqualTo(knownRelease ? given : null);
        assertThat(question.outcome()).as("INCORRECT en una verdadero/falso diria la clave").isNull();
        assertThat(question.pointsObtained()).isNull();
        assertThat(question.correctAnswer()).isNull();
        verify(grading, never()).keyedAnswer(any(), any(), any(), any());
        verify(evaluationItems, never()).findByEvaluationId(any());
    }

    @Test
    @DisplayName("HU74: un contenido sin desafio del Motor no puede confirmar el aprobado y oculta la correccion")
    void review_contentWithoutChallenge_withholdsWithoutAskingTheEngine() {
        final ContentEntity content = contentOf(version(7L, ItemType.TRUE_FALSE, "{\"correct_value\":true}"));
        content.setChallengeId(null);
        givenSubmitted(evaluation(EvaluationStatus.FINAL, BigDecimal.TEN), content);
        when(grading.savedResponses("[]")).thenReturn(Map.of());

        assertThat(service.review(STUDENT, ATTEMPT).correctionVisible()).isFalse();
        verify(releases, never()).decision(any(), any(), any());
    }

    @Test
    @DisplayName("HU74: la consulta al Motor corre fuera de la transaccion, entre dos lecturas cortas")
    void review_asksTheEngineOutsideTheTransaction() {
        final ContentEntity content = contentOf(version(7L, ItemType.TRUE_FALSE, "{\"correct_value\":true}"));
        givenSubmitted(evaluation(EvaluationStatus.FINAL, BigDecimal.TEN), content);
        when(grading.savedResponses("[]")).thenReturn(Map.of());
        final List<Boolean> insideTransaction = new java.util.ArrayList<>();
        when(releases.decision(TestOrganizations.PRIMARY, CHALLENGE_ID, ATTEMPT)).thenAnswer(invocation -> {
            insideTransaction.add(reads.active());
            return new StudentCorrectionReleasePort.Decision(
                    StudentCorrectionReleasePort.CorrectionRelease.ON_PASS, true);
        });

        service.review(STUDENT, ATTEMPT);

        assertThat(insideTransaction).containsExactly(false);
        assertThat(reads.executed()).isEqualTo(2);
    }

    @Test
    @DisplayName("HU74: un intento en correccion pide la liberacion solo para decidir si se ven las respuestas")
    void review_underReview_neverReleasesTheCorrection() {
        final ContentEntity content = contentOf(version(7L, ItemType.OPEN_ANSWER, null));
        givenSubmitted(evaluation(EvaluationStatus.PENDING, null), content);
        when(grading.savedResponses("[]")).thenReturn(Map.of());

        final AttemptReviewResponse review = service.review(STUDENT, ATTEMPT);

        assertThat(review.correctionVisible()).isFalse();
        verify(evaluationItems, never()).findByEvaluationId(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU74: si el contenido del intento no existe, los datos estan rotos y la revision falla")
    void review_whenTheContentIsMissing_failsInsteadOfGuessing() {
        when(drafts.open(STUDENT, ATTEMPT)).thenReturn(new AttemptAccess(STUDENT, CONTENT_ID, ATTEMPT, null));
        when(evaluations.findByDeliveryId(ATTEMPT)).thenReturn(Optional.of(evaluation("FINAL", BigDecimal.TEN)));
        when(contents.findById(CONTENT_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.review(STUDENT, ATTEMPT))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(ATTEMPT.toString());
    }

    @Test
    @DisplayName("HU107-CA1 · HU74: un intento corregido por completo (GRADED) revela la clave, la nota y el puntaje")
    void review_gradedAttempt_revealsTheKeyTheGradeAndThePoints() {
        final ItemVersionEntity mc = version(7L, ItemType.MULTIPLE_CHOICE, "{\"correct_index\":1}");
        final ContentEntity content = contentOf(mc);
        final EvaluationEntity graded = evaluation(EvaluationStatus.FINAL, new BigDecimal("80.00"));
        givenSubmitted(graded, content);
        givenScores(graded, new EvaluationItemEntity(graded.getId(), 100L, POINTS, POINTS));
        final JsonNode given = json("{\"selected\":1}");
        when(grading.savedResponses("[]")).thenReturn(Map.of(7L, given));
        final JsonNode criterion = json("{\"correct_index\":1}");
        when(grading.keyedAnswer(content, content.getItems().get(0), given, ATTEMPT))
                .thenReturn(Optional.of(new GradingService.KeyedAnswer(mc, criterion, given)));

        final AttemptReviewResponse review = service.review(STUDENT, ATTEMPT);

        assertThat(review.status()).isEqualTo(AttemptResultStatus.GRADED);
        assertThat(review.answersRevealed()).isTrue();
        assertThat(review.correctionVisible()).isTrue();
        assertThat(review.grade()).isEqualByComparingTo("80.00");
        assertThat(review.gradeScale()).isEqualTo(10);
        final AttemptReviewQuestion question = review.questions().get(0);
        assertThat(question.position()).isEqualTo(1);
        assertThat(question.itemVersionId()).isEqualTo(7L);
        assertThat(question.statement()).isEqualTo("Enunciado 7");
        assertThat(question.answered()).isTrue();
        assertThat(question.studentResponse()).isEqualTo(given);
        assertThat(question.outcome()).isEqualTo(QuestionOutcome.CORRECT);
        assertThat(question.pointsObtained()).isEqualByComparingTo("50.00");
        assertThat(question.correctAnswer()).isEqualTo(criterion);
        assertThat(question.gradingItemVersionId()).isEqualTo(7L);
        assertThat(question.gradingPayload()).isEqualTo(json("{\"payload\":7}"));
        assertThat(question.gradingResponse()).isEqualTo(given);
        assertThat(question.blanks()).isNull();
    }

    @Test
    @DisplayName("HU107-CA1 · HU74 · D19: una pregunta abierta nunca revela su criterio (rubrica, grading_instructions, rubric_ref ni criteria D24)")
    void review_anOpenAnswerQuestion_neverRevealsItsCriterion() {
        // D19: la rubrica del docente y su referencia viven en el criterion, igual que la rubrica: nunca al alumno.
        final ItemVersionEntity open = version(8L, ItemType.OPEN_ANSWER,
                "{\"rubric\":\"secreta\",\"grading_instructions\":\"evalua X\",\"rubric_ref\":{\"id\":\"r-1\",\"version\":2},"
                        + "\"criteria\":[{\"key\":\"c\",\"name\":\"Secreto\",\"description\":\"Secreta\",\"weight\":100}]}");
        final ContentEntity content = contentOf(open);
        final EvaluationEntity graded = evaluation(EvaluationStatus.FINAL, new BigDecimal("40.00"));
        givenSubmitted(graded, content);
        givenScores(graded, new EvaluationItemEntity(graded.getId(), 100L, POINTS, new BigDecimal("20.00")));
        when(grading.savedResponses("[]")).thenReturn(Map.of(8L, json("{\"text\":\"hola\"}")));

        final AttemptReviewQuestion question = service.review(STUDENT, ATTEMPT).questions().get(0);

        assertThat(question.correctAnswer()).isNull();
        assertThat(question.gradingItemVersionId()).isNull();
        assertThat(question.gradingPayload()).isNull();
        assertThat(question.outcome()).isEqualTo(QuestionOutcome.PARTIAL);
        verify(grading, never()).keyedAnswer(any(), any(), any(), any());
    }

    @Test
    @DisplayName("HU121-CA4: una abierta corregida aceptando la sugerencia muestra la devolucion del docente y ai_assisted")
    void review_aCorrectedOpenAnswer_showsTheTeacherFeedbackAndTheAiMark() {
        final ItemVersionEntity open = version(8L, ItemType.OPEN_ANSWER, "{\"rubric\":\"secreta\"}");
        final ContentEntity content = contentOf(open);
        final EvaluationEntity graded = evaluation(EvaluationStatus.FINAL, new BigDecimal("40.00"));
        givenSubmitted(graded, content);
        final EvaluationItemEntity score = new EvaluationItemEntity(graded.getId(), 100L, POINTS, new BigDecimal("20.00"));
        ReflectionTestUtils.setField(score, "id", 900L);
        givenScores(graded, score);
        when(grading.savedResponses("[]")).thenReturn(Map.of(8L, json("{\"text\":\"hola\"}")));
        final ManualCorrectionEntity entry = new ManualCorrectionEntity(UUID.randomUUID(), 900L, Instant.EPOCH);
        entry.recordFeedback("Bien planteado, falto un ejemplo", true);
        when(manualCorrections.findByEvaluationItemIdInAndDeletedAtIsNull(List.of(900L))).thenReturn(List.of(entry));

        final AttemptReviewQuestion question = service.review(STUDENT, ATTEMPT).questions().get(0);

        assertThat(question.teacherFeedback()).isEqualTo("Bien planteado, falto un ejemplo");
        assertThat(question.aiAssisted()).isTrue();
        assertThat(question.correctAnswer()).isNull();
    }

    @Test
    @DisplayName("HU121-CA5: una abierta que espera al profesor no muestra devolucion ni ai_assisted")
    void review_aPendingOpenAnswer_hasNoFeedback() {
        final ItemVersionEntity open = version(8L, ItemType.OPEN_ANSWER, null);
        final ContentEntity content = contentOf(open);
        final EvaluationEntity pending = evaluation(EvaluationStatus.PENDING, null);
        givenSubmitted(pending, content);
        when(grading.savedResponses("[]")).thenReturn(Map.of());

        final AttemptReviewQuestion question = service.review(STUDENT, ATTEMPT).questions().get(0);

        // HU74: sin nota final no hay correccion para el alumno, ni siquiera el estado PENDING de la pregunta.
        assertThat(question.outcome()).isNull();
        assertThat(question.teacherFeedback()).isNull();
        assertThat(question.aiAssisted()).isFalse();
        verify(manualCorrections, never()).findByEvaluationItemIdInAndDeletedAtIsNull(any());
    }

    @Test
    @DisplayName("HU74: con una pregunta esperando al profesor no hay puntaje parcial, ni clave, ni nota")
    void review_underReview_showsNoPartialPointsNorKeyNorGrade() {
        final ItemVersionEntity mc = version(7L, ItemType.MULTIPLE_CHOICE, "{\"correct_index\":1}");
        final ItemVersionEntity open = version(8L, ItemType.OPEN_ANSWER, null);
        final ContentEntity content = contentOf(mc, open);
        final EvaluationEntity pending = evaluation(EvaluationStatus.PENDING, null);
        givenSubmitted(pending, content);
        when(grading.savedResponses("[]")).thenReturn(Map.of());

        final AttemptReviewResponse review = service.review(STUDENT, ATTEMPT);

        assertThat(review.status()).isEqualTo(AttemptResultStatus.UNDER_REVIEW);
        assertThat(review.answersRevealed()).isFalse();
        assertThat(review.grade()).isNull();
        assertThat(review.correctionVisible()).isFalse();
        assertThat(review.submittedAnswersVisible()).isTrue();
        assertThat(review.questions()).allSatisfy(question -> {
            assertThat(question.outcome()).isNull();
            assertThat(question.pointsObtained()).isNull();
            assertThat(question.correctAnswer()).isNull();
            assertThat(question.answered()).isFalse();
            assertThat(question.studentResponse()).isNull();
        });
        verify(grading, never()).keyedAnswer(any(), any(), any(), any());
        verify(evaluationItems, never()).findByEvaluationId(any());
    }

    @Test
    @DisplayName("HU74 / CI-40: entregado sin respuestas no hay correccion: ni resultado ni puntaje por pregunta")
    void review_noAnswers_showsNoCorrection() {
        final ContentEntity content = contentOf(version(7L, ItemType.TRUE_FALSE, "{\"value\":true}"));
        final EvaluationEntity noAnswers = evaluation(EvaluationStatus.NO_ANSWERS, BigDecimal.ZERO);
        givenSubmitted(noAnswers, content);
        when(grading.savedResponses("[]")).thenReturn(Map.of());

        final AttemptReviewResponse review = service.review(STUDENT, ATTEMPT);

        assertThat(review.status()).isEqualTo(AttemptResultStatus.NO_ANSWERS);
        assertThat(review.grade()).isNull();
        assertThat(review.questions().get(0).outcome()).isNull();
        assertThat(review.questions().get(0).pointsPossible()).isNull();
        verify(evaluationItems, never()).findByEvaluationId(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU74: una respuesta ausente, nula o MissingNode cuenta como sin responder y se corrige como ausente")
    void review_absentNullOrMissingResponses_areUnanswered() {
        final ItemVersionEntity absent = version(1L, ItemType.TRUE_FALSE, null);
        final ItemVersionEntity nullNode = version(2L, ItemType.TRUE_FALSE, null);
        final ItemVersionEntity missing = version(3L, ItemType.TRUE_FALSE, null);
        final ContentEntity content = contentOf(absent, nullNode, missing);
        final EvaluationEntity graded = evaluation(EvaluationStatus.FINAL, BigDecimal.ZERO);
        givenSubmitted(graded, content);
        givenScores(graded);
        when(grading.savedResponses("[]")).thenReturn(Map.of(2L, NullNode.getInstance(), 3L, MissingNode.getInstance()));
        when(grading.keyedAnswer(any(), any(), any(), any())).thenReturn(Optional.empty());

        final List<AttemptReviewQuestion> questions = service.review(STUDENT, ATTEMPT).questions();

        assertThat(questions).extracting(AttemptReviewQuestion::answered).containsExactly(false, false, false);
        assertThat(questions).extracting(AttemptReviewQuestion::studentResponse).containsOnlyNulls();
        // Sin puntaje guardado, el posible es lo que vale la pregunta en el contenido y no hay nota obtenida.
        assertThat(questions).extracting(AttemptReviewQuestion::pointsPossible).containsOnly(POINTS);
        assertThat(questions).extracting(AttemptReviewQuestion::outcome).containsOnly(QuestionOutcome.PENDING);
        final ArgumentCaptor<JsonNode> given = ArgumentCaptor.forClass(JsonNode.class);
        verify(grading, times(3)).keyedAnswer(any(), any(), given.capture(), any());
        assertThat(given.getAllValues()).containsOnly(MissingNode.getInstance());
    }

    @Test
    @DisplayName("HU107-CA1 · HU74: sin clave resuelta (la pregunta cambio de tipo) sale el criterio guardado, o nada si no se lee")
    void review_whenTheKeyCannotBeResolved_fallsBackToTheStoredCriterion() {
        final ItemVersionEntity valid = version(1L, ItemType.TRUE_FALSE, "{\"value\":true}");
        final ItemVersionEntity noCriterion = version(2L, ItemType.TRUE_FALSE, null);
        final ItemVersionEntity broken = version(3L, ItemType.TRUE_FALSE, "{no es json");
        final ItemVersionEntity cloze = version(4L, ItemType.CLOZE, "{\"blanks\":[]}");
        final ContentEntity content = contentOf(valid, noCriterion, broken, cloze);
        final EvaluationEntity graded = evaluation(EvaluationStatus.FINAL, new BigDecimal("10.00"));
        givenSubmitted(graded, content);
        givenScores(graded);
        when(grading.savedResponses("[]")).thenReturn(Map.of());
        when(grading.keyedAnswer(any(), any(), any(), any())).thenReturn(Optional.empty());

        final List<AttemptReviewQuestion> questions = service.review(STUDENT, ATTEMPT).questions();

        assertThat(questions.get(0).correctAnswer()).isEqualTo(json("{\"value\":true}"));
        assertThat(questions.get(1).correctAnswer()).isNull();
        assertThat(questions.get(2).correctAnswer()).isNull();
        assertThat(questions.get(3).correctAnswer()).isEqualTo(json("{\"blanks\":[]}"));
        assertThat(questions).extracting(AttemptReviewQuestion::gradingItemVersionId).containsOnlyNulls();
        // Un CLOZE sin clave resuelta no inventa huecos.
        assertThat(questions.get(3).blanks()).isNull();
        verify(clozeCorrector, never()).scoreBlanks(any(), any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU74 / CI-68: los huecos de un CLOZE llevan sus puntos de la escala del criterio a la de la pregunta")
    void review_cloze_scalesTheBlankPointsToTheQuestion() {
        final ItemVersionEntity cloze = version(5L, ItemType.CLOZE, "{\"total_points\":10}");
        final ContentEntity content = contentOf(cloze);
        final EvaluationEntity graded = evaluation(EvaluationStatus.FINAL, new BigDecimal("50.00"));
        givenSubmitted(graded, content);
        givenScores(graded, new EvaluationItemEntity(graded.getId(), 100L, POINTS, new BigDecimal("37.50")));
        final JsonNode response = json("{\"blanks\":[]}");
        when(grading.savedResponses("[]")).thenReturn(Map.of(5L, response));
        final JsonNode criterion = json("{\"total_points\":10}");
        when(grading.keyedAnswer(any(), any(), any(), any()))
                .thenReturn(Optional.of(new GradingService.KeyedAnswer(cloze, criterion, response)));
        when(clozeCorrector.scoreBlanks(criterion, response)).thenReturn(List.of(
                new BlankScore(0, new BigDecimal("5"), new BigDecimal("5")),
                new BlankScore(1, new BigDecimal("5"), new BigDecimal("2.5")),
                new BlankScore(2, BigDecimal.ZERO, BigDecimal.ZERO)));

        final AttemptReviewQuestion question = service.review(STUDENT, ATTEMPT).questions().get(0);

        // total_points = 10 y la pregunta vale 50: cada punto del criterio vale 5.
        assertThat(question.outcome()).isEqualTo(QuestionOutcome.PARTIAL);
        assertThat(question.blanks()).extracting(AttemptReviewBlank::index).containsExactly(0, 1, 2);
        assertThat(question.blanks()).extracting(AttemptReviewBlank::correct).containsExactly(true, false, false);
        assertThat(question.blanks().get(0).points()).isEqualByComparingTo("25.00");
        assertThat(question.blanks().get(0).pointsPossible()).isEqualByComparingTo("25.00");
        assertThat(question.blanks().get(1).points()).isEqualByComparingTo("12.50");
        assertThat(question.blanks().get(1).pointsPossible()).isEqualByComparingTo("25.00");
        assertThat(question.blanks().get(2).points()).isEqualByComparingTo("0.00");
        assertThat(question.blanks().get(2).pointsPossible()).isEqualByComparingTo("0.00");
    }

    @ParameterizedTest(name = "[{index}] total_points={0}")
    @ValueSource(strings = {"{\"total_points\":0}", "{\"total_points\":-3}", "{\"total_points\":\"diez\"}", "{}"})
    @DisplayName("HU107-CA1 · HU74: un CLOZE sin total_points valido no reparte puntos: todos los huecos salen en 0.00")
    void review_clozeWithoutAUsableTotal_scalesEveryBlankToZero(final String criterionJson) {
        final ItemVersionEntity cloze = version(5L, ItemType.CLOZE, criterionJson);
        final ContentEntity content = contentOf(cloze);
        final EvaluationEntity graded = evaluation(EvaluationStatus.FINAL, new BigDecimal("50.00"));
        givenSubmitted(graded, content);
        givenScores(graded);
        final JsonNode response = json("{\"blanks\":[]}");
        final JsonNode criterion = json(criterionJson);
        when(grading.savedResponses("[]")).thenReturn(Map.of());
        when(grading.keyedAnswer(any(), any(), any(), any()))
                .thenReturn(Optional.of(new GradingService.KeyedAnswer(cloze, criterion, response)));
        when(clozeCorrector.scoreBlanks(criterion, response))
                .thenReturn(List.of(new BlankScore(0, new BigDecimal("5"), new BigDecimal("5"))));

        final List<AttemptReviewBlank> blanks = service.review(STUDENT, ATTEMPT).questions().get(0).blanks();

        assertThat(blanks).singleElement().satisfies(blank -> {
            assertThat(blank.correct()).isTrue();
            assertThat(blank.points()).isEqualByComparingTo("0.00");
            assertThat(blank.pointsPossible()).isEqualByComparingTo("0.00");
        });
    }

    @Test
    @DisplayName("HU107-CA1 · HU74 / HU38: una calculada muestra el enunciado con el sorteo del intento, o el original sin sorteo")
    void review_aCalculatedQuestion_showsTheStatementWithTheAttemptsDraw() {
        final ItemVersionEntity drawn = version(1L, ItemType.CALCULATED_SIMPLE, null);
        drawn.setStatement("Cuanto es {a} + {b}?");
        final ItemVersionEntity notDrawn = version(2L, ItemType.CALCULATED, null);
        notDrawn.setStatement("Cuanto es {a}?");
        final ContentEntity content = contentOf(drawn, notDrawn);
        final EvaluationEntity underReview = evaluation(EvaluationStatus.PENDING, null);
        givenSubmitted(underReview, content);
        when(grading.savedResponses("[]")).thenReturn(Map.of());
        when(calculatedDraws.find(ATTEMPT, 1L)).thenReturn(Optional.of(new CalculatedDrawResult(ATTEMPT, 1L,
                Map.of("a", new BigDecimal("2"), "b", new BigDecimal("3.5")), List.of())));
        when(calculatedDraws.find(ATTEMPT, 2L)).thenReturn(Optional.empty());

        final List<AttemptReviewQuestion> questions = service.review(STUDENT, ATTEMPT).questions();

        assertThat(questions.get(0).statement()).isEqualTo("Cuanto es 2 + 3.5?");
        assertThat(questions.get(1).statement()).isEqualTo("Cuanto es {a}?");
    }

    @Test
    @DisplayName("HU107-CA1 · HU74 / HU38: la clave de una calculada trae expected_value sin modificar el criterio original")
    void review_aCalculatedKey_addsTheExpectedValueToACopy() {
        final ItemVersionEntity calculated = version(1L, ItemType.CALCULATED, null);
        final ContentEntity content = contentOf(calculated);
        final EvaluationEntity graded = evaluation(EvaluationStatus.FINAL, new BigDecimal("50.00"));
        givenSubmitted(graded, content);
        givenScores(graded);
        when(grading.savedResponses("[]")).thenReturn(Map.of());
        when(calculatedDraws.find(ATTEMPT, 1L)).thenReturn(Optional.empty());
        final JsonNode criterion = json("{\"formula\":\"a+b\",\"values\":{\"a\":2,\"b\":3,\"nota\":\"x\"}}");
        when(grading.keyedAnswer(any(), any(), any(), any()))
                .thenReturn(Optional.of(new GradingService.KeyedAnswer(calculated, criterion, json("5"))));
        when(formulas.result(anyString(), anyMap())).thenReturn(new BigDecimal("5"));

        final JsonNode correct = service.review(STUDENT, ATTEMPT).questions().get(0).correctAnswer();

        assertThat(correct.path("expected_value").decimalValue()).isEqualByComparingTo("5");
        assertThat(correct.path("formula").stringValue()).isEqualTo("a+b");
        assertThat(criterion.has("expected_value")).isFalse();
        // Solo los valores numericos del sorteo entran a la formula.
        verify(formulas).result("a+b", Map.of("a", new BigDecimal("2"), "b", new BigDecimal("3")));
    }

    @Test
    @DisplayName("HU107-CA1 · HU74: si la formula no da un numero, la clave sale igual y sin expected_value")
    void review_aFormulaWithoutAResult_keepsTheKeyWithoutTheExpectedValue() {
        final ItemVersionEntity calculated = version(1L, ItemType.CALCULATED, null);
        final ContentEntity content = contentOf(calculated);
        final EvaluationEntity graded = evaluation(EvaluationStatus.FINAL, new BigDecimal("50.00"));
        givenSubmitted(graded, content);
        givenScores(graded);
        when(grading.savedResponses("[]")).thenReturn(Map.of());
        when(calculatedDraws.find(ATTEMPT, 1L)).thenReturn(Optional.empty());
        final JsonNode criterion = json("{\"formula\":\"1/0\",\"values\":{}}");
        when(grading.keyedAnswer(any(), any(), any(), any()))
                .thenReturn(Optional.of(new GradingService.KeyedAnswer(calculated, criterion, json("0"))));
        when(formulas.result(anyString(), anyMap())).thenThrow(new IllegalArgumentException("no es un numero"));

        final JsonNode correct = service.review(STUDENT, ATTEMPT).questions().get(0).correctAnswer();

        assertThat(correct).isEqualTo(criterion);
        assertThat(correct.has("expected_value")).isFalse();
    }

    @ParameterizedTest(name = "[{index}] criterio={0}")
    @ValueSource(strings = {"[1,2,3]", "{\"correct_index\":1}", "{\"formula\":7,\"values\":{}}",
            "{\"formula\":\"a+b\",\"values\":[1]}", "{\"formula\":\"a+b\"}"})
    @DisplayName("HU107-CA1 · HU74: una clave que no es una formula con valores sorteados sale tal cual, sin consultar la formula")
    void review_aKeyThatIsNotACalculatedOne_isReturnedUntouched(final String criterionJson) {
        final ItemVersionEntity mc = version(1L, ItemType.MULTIPLE_CHOICE, null);
        final ContentEntity content = contentOf(mc);
        final EvaluationEntity graded = evaluation(EvaluationStatus.FINAL, new BigDecimal("50.00"));
        givenSubmitted(graded, content);
        givenScores(graded);
        when(grading.savedResponses("[]")).thenReturn(Map.of());
        final JsonNode criterion = json(criterionJson);
        when(grading.keyedAnswer(any(), any(), any(), any()))
                .thenReturn(Optional.of(new GradingService.KeyedAnswer(mc, criterion, json("1"))));

        final JsonNode correct = service.review(STUDENT, ATTEMPT).questions().get(0).correctAnswer();

        assertThat(correct).isSameAs(criterion);
        verify(formulas, never()).result(any(), any());
    }

    @ParameterizedTest(name = "[{index}] estado={0} obtenido={1} posible={2} -> {3}")
    @CsvSource({
            "NO_ANSWERS,,50,INCORRECT",
            "NO_ANSWERS,50,50,INCORRECT",
            "GRADED,,50,PENDING",
            "GRADED,-5,50,PENALIZED",
            "GRADED,0,50,INCORRECT",
            "GRADED,25,50,PARTIAL",
            "GRADED,50,50,CORRECT",
            "GRADED,60,50,CORRECT"})
    @DisplayName("HU107-CA1 · HU74: el resultado de una pregunta sale del puntaje obtenido contra el posible")
    void outcomeOf_derivesFromTheObtainedAndPossiblePoints(final AttemptResultStatus status, final BigDecimal obtained,
                                                            final BigDecimal possible, final QuestionOutcome expected) {
        assertThat(AttemptReviewService.outcomeOf(status, obtained, possible)).isEqualTo(expected);
    }
}
