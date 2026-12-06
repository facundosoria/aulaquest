package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.configs.ManualCorrectionDeadline;
import ar.edu.utn.frc.tup.p4.dtos.attempts.AttemptCorrectionResponse;
import ar.edu.utn.frc.tup.p4.dtos.attempts.AttemptResultItem;
import ar.edu.utn.frc.tup.p4.dtos.attempts.AttemptResultResponse;
import ar.edu.utn.frc.tup.p4.dtos.hu16.ClosureAcknowledgementResponse;
import ar.edu.utn.frc.tup.p4.dtos.hu16.ClosureDispatchRequest;
import ar.edu.utn.frc.tup.p4.dtos.hu16.ContentBindingDto;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentItemEntity;
import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.GradeRectificationEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.AttemptResultStatus;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.GradingResult;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.models.OnTimeLimit;
import ar.edu.utn.frc.tup.p4.models.QuizMode;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradeRectificationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link EvaluationService}.
 *
 * <p>All dependencies are mocked — no Spring context, no database.
 * Covers idempotency (HU16-CA2), closure with draft (HU16-CA1),
 * closure without draft (HU16-CA5), concurrency handling, and content verification.</p>
 */
@ExtendWith(MockitoExtension.class)
class EvaluationServiceTest {

    /** Mock evaluation repository. */
    @Mock
    private EvaluationRepository evaluationRepository;

    /** Mock draft attempt repository. */
    @Mock
    private DraftAttemptRepository draftAttemptRepository;

    /** Mock content repository. */
    @Mock
    private ContentRepository contentRepository;

    /** Mock transaction template. */
    @Mock
    private TransactionTemplate transactionTemplate;

    /** HU113: señales calculadas dentro de la transacción de cierre. */
    @Mock
    private IntegrityEvaluationJobs integrityEvaluationJobs;

    /** Mock grading service (HU32). */
    @Mock
    private GradingService gradingService;

    /** Mock de la bolsa de preguntas: las preguntas que se corrigen al cerrar. */
    @Mock
    private QuestionDrawService questionDraws;

    /** Mock per-item detail repository (HU32). */
    @Mock
    private EvaluationItemRepository evaluationItemRepository;

    /** Mock outbox writer (HU32). */
    @Mock
    private CorrectionEventWriter correctionEventWriter;

    /** Mock de la cola de correccion manual (HU36). */
    @Mock
    private ManualCorrectionService manualCorrectionService;

    /** HU54: los asientos de rectificacion que lee la respuesta. */
    @Mock
    private GradeRectificationRepository rectifications;

    /** O-6: regla unica de la autoridad de la nota. */
    @Mock
    private GradeRevisionService revisions;

    /** Reloj del cierre: fijo, en microsegundos como el de produccion. */
    @Mock
    private Clock clock;

    /** HU82: el plazo de correccion manual real, con los valores por defecto. */
    @Spy
    private ManualCorrectionDeadline correctionDeadline =
            new ManualCorrectionDeadline(Duration.ofHours(1), Duration.ofHours(12), 200);

    /** HU96: los plazos del profesor, con los valores por defecto. */
    @Spy
    private CorrectionHandoffSchedule handoffSchedule =
            new CorrectionHandoffSchedule(HandoffTestSettings.defaults());

    /** HU74: la regla de la correccion del alumno; por defecto la libera, el caso de siempre. */
    @Mock
    private StudentCorrectionPolicy correctionPolicy;

    /** HU74: las lecturas cortas de result y submit, corridas en el momento. */
    @Spy
    private ReadOnlyTransactions reads = new InlineReadOnlyTransactions();

    /** Service under test. */
    @InjectMocks
    private EvaluationService evaluationService;

    /**
     * Sets up transaction template mock to execute callbacks synchronously.
     */
    @BeforeEach
    void setUpTransactionTemplate() {
        lenient().when(clock.instant()).thenReturn(Instant.parse("2026-09-26T12:00:00.000001Z"));
        lenient().when(transactionTemplate.execute(any())).thenAnswer(invocation -> {
            final TransactionCallback<?> callback = invocation.getArgument(0);
            return callback.doInTransaction(mock(TransactionStatus.class));
        });
        final GradingResult defaultGrading = new GradingResult(new BigDecimal("75.00"),
                List.of(new GradingResult.ItemScore(7L, new BigDecimal("100.00"), new BigDecimal("75.00"))));
        lenient().when(questionDraws.questionsForClosure(any(), any()))
                .thenAnswer(invocation -> ((ContentEntity) invocation.getArgument(1)).getItems());
        lenient().when(gradingService.grade(any(), any(), any(), any())).thenReturn(defaultGrading);
        lenient().when(correctionPolicy.correctionVisibleForContent(any(), any(), any())).thenAnswer(invocation ->
                invocation.getArgument(0) == AttemptResultStatus.GRADED);
    }

    /**
     * HU16-CA2: when an evaluation already exists for the delivery ID,
     * the service returns it without saving anything new.
     */
    @Test
    void dispatch_whenEvaluationAlreadyExists_returnsExistingWithoutSaving() {
        final UUID deliveryId = UUID.randomUUID();
        final UUID existingEvalId = UUID.randomUUID();

        final EvaluationEntity existing = EvaluationEntity.builder()
                .id(existingEvalId)
                .deliveryId(deliveryId)
                .attemptNumber(1)
                .status(EvaluationStatus.FINAL)
                .correction("IMMEDIATE")
                .createdAt(Instant.now())
                .build();

        when(evaluationRepository.findByDeliveryId(deliveryId)).thenReturn(Optional.of(existing));

        final ClosureDispatchRequest request = buildRequest(deliveryId, UUID.randomUUID());
        final ClosureAcknowledgementResponse response = evaluationService.dispatch(request);

        assertThat(response.getEvaluationId()).isEqualTo(existingEvalId);
        verify(evaluationRepository, never()).saveAndFlush(any());
    }

    // ---------- HU62: pantalla de resultado (result) ----------

    /** Un borrador propio del alumno con el vencimiento pedido. */
    private static DraftAttemptEntity ownedDraft(final UUID attemptId, final String studentId, final Instant closesAt) {
        return DraftAttemptEntity.builder().correctionDeadlineHours(72)
                .id(UUID.randomUUID())
                .deliveryId(attemptId)
                .contentId(UUID.randomUUID())
                .studentId(studentId)
                .closesAt(closesAt)
                .closed(false)
                .build();
    }

    /** HU71: la escala del contenido del intento, sea cual sea el contenido. */
    private void givenGradeScale(final int scale) {
        when(contentRepository.findGradeScaleById(any())).thenReturn(Optional.of(scale));
    }

    /**
     * HU71: un borrador siempre tiene contenido (clave foranea). Si los datos estan rotos,
     * la lectura falla en vez de adivinar la escala en la que el alumno leeria la nota.
     */
    @Test
    void result_whenTheContentIsMissing_failsInsteadOfGuessingTheScale() {
        final UUID attemptId = UUID.randomUUID();
        when(draftAttemptRepository.findByDeliveryId(attemptId))
                .thenReturn(Optional.of(ownedDraft(attemptId, "student-1", Instant.parse("2026-09-26T13:00:00Z"))));
        when(contentRepository.findGradeScaleById(any())).thenReturn(Optional.empty());

        final IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> evaluationService.result("student-1", attemptId));
        assertThat(ex.getMessage()).contains(attemptId.toString());
    }

    /** HU71: la escala se busca por el contenido del intento, no por otro. */
    @Test
    void result_readsTheScaleOfTheAttemptsOwnContent() {
        final UUID attemptId = UUID.randomUUID();
        final DraftAttemptEntity draft = ownedDraft(attemptId, "student-1", Instant.parse("2026-09-26T13:00:00Z"));
        when(draftAttemptRepository.findByDeliveryId(attemptId)).thenReturn(Optional.of(draft));
        when(evaluationRepository.findByDeliveryId(attemptId)).thenReturn(Optional.empty());
        when(contentRepository.findGradeScaleById(draft.getContentId())).thenReturn(Optional.of(10));

        assertThat(evaluationService.result("student-1", attemptId).gradeScale()).isEqualTo(10);
    }

    @Test
    void result_openAttempt_isOpenWithoutGradeOrItems() {
        final UUID attemptId = UUID.randomUUID();
        final Instant future = Instant.parse("2026-09-26T13:00:00Z");
        when(draftAttemptRepository.findByDeliveryId(attemptId))
                .thenReturn(Optional.of(ownedDraft(attemptId, "student-1", future)));
        when(evaluationRepository.findByDeliveryId(attemptId)).thenReturn(Optional.empty());

        givenGradeScale(10);

        final AttemptResultResponse result = evaluationService.result("student-1", attemptId);

        assertThat(result.status()).isEqualTo(AttemptResultStatus.OPEN);
        assertThat(result.gradeScale()).isEqualTo(10);
        assertThat(result.submitted()).isFalse();
        assertThat(result.grade()).isNull();
        assertThat(result.items()).isEmpty();
    }

    @Test
    void result_deadlinePassedWithoutEvaluation_isDeadlinePassed() {
        final UUID attemptId = UUID.randomUUID();
        final Instant past = Instant.parse("2026-09-26T11:00:00Z");
        when(draftAttemptRepository.findByDeliveryId(attemptId))
                .thenReturn(Optional.of(ownedDraft(attemptId, "student-1", past)));
        when(evaluationRepository.findByDeliveryId(attemptId)).thenReturn(Optional.empty());

        givenGradeScale(100);

        final AttemptResultResponse result = evaluationService.result("student-1", attemptId);

        assertThat(result.status()).isEqualTo(AttemptResultStatus.DEADLINE_PASSED);
        assertThat(result.gradeScale()).isEqualTo(100);
        assertThat(result.submitted()).isFalse();
    }

    @Test
    void result_gradedImmediate_isGradedWithNoteAndDetail() {
        final UUID attemptId = UUID.randomUUID();
        final UUID evaluationId = UUID.randomUUID();
        when(draftAttemptRepository.findByDeliveryId(attemptId))
                .thenReturn(Optional.of(ownedDraft(attemptId, "student-1", Instant.parse("2026-09-26T11:00:00Z"))));
        final EvaluationEntity evaluation = EvaluationEntity.builder()
                .id(evaluationId).deliveryId(attemptId).status(EvaluationStatus.FINAL)
                .correction("IMMEDIATE").grade(new BigDecimal("75.00")).closedAt(Instant.now()).build();
        when(evaluationRepository.findByDeliveryId(attemptId)).thenReturn(Optional.of(evaluation));
        when(evaluationItemRepository.findResultItems(evaluationId)).thenReturn(List.of(
                new AttemptResultItem(11L, new BigDecimal("75.00"), new BigDecimal("100.00"))));

        givenGradeScale(10);

        final AttemptResultResponse result = evaluationService.result("student-1", attemptId);

        assertThat(result.status()).isEqualTo(AttemptResultStatus.GRADED);
        assertThat(result.gradeScale()).isEqualTo(10);
        assertThat(result.submitted()).isTrue();
        assertThat(result.grade()).isEqualByComparingTo("75.00");
        assertThat(result.items()).singleElement()
                .extracting(AttemptResultItem::itemVersionId).isEqualTo(11L);
    }

    @Test
    @DisplayName("HU74 - result consulta al Motor fuera de la transaccion y con la correccion retenida no trae items")
    void result_asksTheEngineOutsideTheTransaction() {
        final UUID attemptId = UUID.randomUUID();
        when(draftAttemptRepository.findByDeliveryId(attemptId))
                .thenReturn(Optional.of(ownedDraft(attemptId, "student-1", Instant.parse("2026-09-26T11:00:00Z"))));
        final EvaluationEntity evaluation = EvaluationEntity.builder()
                .id(UUID.randomUUID()).deliveryId(attemptId).status(EvaluationStatus.FINAL)
                .correction("IMMEDIATE").grade(new BigDecimal("40.00")).closedAt(Instant.now()).build();
        when(evaluationRepository.findByDeliveryId(attemptId)).thenReturn(Optional.of(evaluation));
        givenGradeScale(100);
        final InlineReadOnlyTransactions inline = (InlineReadOnlyTransactions) reads;
        final List<Boolean> insideTransaction = new java.util.ArrayList<>();
        when(correctionPolicy.correctionVisibleForContent(any(), any(), any())).thenAnswer(invocation -> {
            insideTransaction.add(inline.active());
            return false;
        });

        final AttemptResultResponse result = evaluationService.result("student-1", attemptId);

        assertThat(insideTransaction).containsExactly(false);
        assertThat(result.grade()).isEqualByComparingTo("40.00");
        assertThat(result.items()).isEmpty();
        verify(evaluationItemRepository, never()).findResultItems(any());
    }

    @Test
    @DisplayName("HU74 - un diferido sin nota se ve UNDER_REVIEW y sin detalle: la correccion espera el aprobado")
    void result_deferredWithoutGrade_isUnderReviewWithoutDetail() {
        final UUID attemptId = UUID.randomUUID();
        when(draftAttemptRepository.findByDeliveryId(attemptId))
                .thenReturn(Optional.of(ownedDraft(attemptId, "student-1", Instant.parse("2026-09-26T11:00:00Z"))));
        final EvaluationEntity evaluation = EvaluationEntity.builder()
                .id(UUID.randomUUID()).deliveryId(attemptId).status(EvaluationStatus.FINAL)
                .correction("DEFERRED").grade(null).closedAt(Instant.now()).build();
        when(evaluationRepository.findByDeliveryId(attemptId)).thenReturn(Optional.of(evaluation));

        givenGradeScale(100);

        final AttemptResultResponse result = evaluationService.result("student-1", attemptId);

        assertThat(result.status()).isEqualTo(AttemptResultStatus.UNDER_REVIEW);
        assertThat(result.gradeScale()).isEqualTo(100);
        assertThat(result.grade()).isNull();
        assertThat(result.items()).isEmpty();
        verify(evaluationItemRepository, never()).findResultItems(any());
    }

    @Test
    @DisplayName("HU82 CA5 - una correccion vencida se ve como CORRECTION_EXPIRED, sin nota ni detalle")
    void result_expiredCorrection_isCorrectionExpiredWithoutGrade() {
        final UUID attemptId = UUID.randomUUID();
        when(draftAttemptRepository.findByDeliveryId(attemptId))
                .thenReturn(Optional.of(ownedDraft(attemptId, "student-1", null)));
        final EvaluationEntity evaluation = EvaluationEntity.builder()
                .id(UUID.randomUUID()).deliveryId(attemptId).status(EvaluationStatus.EXPIRED)
                .correction("DEFERRED").closedAt(Instant.now()).build();
        when(evaluationRepository.findByDeliveryId(attemptId)).thenReturn(Optional.of(evaluation));
        givenGradeScale(100);

        final AttemptResultResponse result = evaluationService.result("student-1", attemptId);

        assertThat(result.status()).isEqualTo(AttemptResultStatus.CORRECTION_EXPIRED);
        assertThat(result.grade()).isNull();
        assertThat(result.items()).isEmpty();
        verify(evaluationItemRepository, never()).findResultItems(any());
    }

    @Test
    @DisplayName("HU82 CA5 escenario 5 - una nota que el motor no tomo se ve como vencida, igual que en el motor")
    void result_gradeNotTakenByTheEngine_isCorrectionExpired() {
        final UUID attemptId = UUID.randomUUID();
        when(draftAttemptRepository.findByDeliveryId(attemptId))
                .thenReturn(Optional.of(ownedDraft(attemptId, "student-1", null)));
        final EvaluationEntity evaluation = EvaluationEntity.builder()
                .id(UUID.randomUUID()).deliveryId(attemptId).status(EvaluationStatus.FINAL)
                .correction("DEFERRED").grade(new BigDecimal("85.00")).closedAt(Instant.now())
                .engineExpiredAt(Instant.now()).build();
        when(evaluationRepository.findByDeliveryId(attemptId)).thenReturn(Optional.of(evaluation));
        givenGradeScale(100);

        final AttemptResultResponse result = evaluationService.result("student-1", attemptId);

        assertThat(result.status()).isEqualTo(AttemptResultStatus.CORRECTION_EXPIRED);
        assertThat(result.grade()).isNull();
    }

    @Test
    @DisplayName("HU82 CA9 - el respaldo del motor da 404 para una correccion vencida")
    void correction_expired_isNotFound() {
        final UUID attemptId = UUID.randomUUID();
        when(evaluationRepository.findByDeliveryId(attemptId)).thenReturn(Optional.of(EvaluationEntity.builder()
                .deliveryId(attemptId).status(EvaluationStatus.EXPIRED).grade(new BigDecimal("40.00")).build()));

        assertThatThrownBy(() -> evaluationService.correction(attemptId))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    @DisplayName("HU82 + HU54 - una nota final que llego despues del vencimiento del motor no se ofrece ni se rectifica")
    void correction_finalAfterEngineExpired_isNotFound() {
        final UUID attemptId = UUID.randomUUID();
        when(evaluationRepository.findByDeliveryId(attemptId)).thenReturn(Optional.of(EvaluationEntity.builder()
                .deliveryId(attemptId).status(EvaluationStatus.FINAL).grade(new BigDecimal("70.00"))
                .engineExpiredAt(Instant.now()).build()));

        assertThatThrownBy(() -> evaluationService.correction(attemptId))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    @DisplayName("HU54 - la respuesta busca el asiento de la revision que leyo, no el de otra")
    void correction_readsTheRectificationOfItsOwnRevision() {
        final UUID attemptId = UUID.randomUUID();
        final UUID evaluationId = UUID.randomUUID();
        final UUID auditOfRevisionTwo = UUID.randomUUID();
        when(evaluationRepository.findByDeliveryId(attemptId)).thenReturn(Optional.of(EvaluationEntity.builder()
                .id(evaluationId).deliveryId(attemptId).status(EvaluationStatus.FINAL)
                .grade(new BigDecimal("80.50")).gradeRevision(2).build()));
        when(rectifications.findByEvaluationIdAndGradeRevision(evaluationId, 2)).thenReturn(Optional.of(
                GradeRectificationEntity.builder().id(auditOfRevisionTwo).gradeRevision(2)
                        .reason("Se contemplo el punto 3").actorId("42").rectifiedAt(Instant.now()).build()));

        final AttemptCorrectionResponse response = evaluationService.correction(attemptId);

        assertThat(response.gradeRevision()).isEqualTo(2);
        assertThat(response.auditId()).isEqualTo(auditOfRevisionTwo);
        assertThat(response.reason()).isEqualTo("Se contemplo el punto 3");
        verify(rectifications).findByEvaluationIdAndGradeRevision(evaluationId, 2);
        verify(rectifications, never()).findByEvaluationIdAndGradeRevision(evaluationId, 3);
    }

    @Test
    @DisplayName("HU82 CA9 escenario 7 - una nota final sigue saliendo COMPLETED aunque se haya perdido el evento")
    void correction_final_isCompleted() {
        final UUID attemptId = UUID.randomUUID();
        when(evaluationRepository.findByDeliveryId(attemptId)).thenReturn(Optional.of(EvaluationEntity.builder()
                .deliveryId(attemptId).status(EvaluationStatus.FINAL).grade(new BigDecimal("70.00")).build()));

        assertThat(evaluationService.correction(attemptId).quality()).isEqualByComparingTo("70.00");
        assertThat(evaluationService.correction(attemptId).status()).isEqualTo("COMPLETED");
    }

    @Test
    @DisplayName("HU82 / CI-40 - el acuse del despacho de una correccion vencida sigue siendo FINAL")
    void dispatch_whenTheCorrectionExpired_acknowledgesFinal() {
        final UUID deliveryId = UUID.randomUUID();
        when(evaluationRepository.findByDeliveryId(deliveryId)).thenReturn(Optional.of(EvaluationEntity.builder()
                .id(UUID.randomUUID()).deliveryId(deliveryId).status(EvaluationStatus.EXPIRED)
                .correction("DEFERRED").build()));

        final ClosureAcknowledgementResponse response = evaluationService.dispatch(buildRequest(deliveryId, UUID.randomUUID()));

        assertThat(response.getStatus()).isEqualTo(EvaluationStatus.FINAL);
    }

    @Test
    void result_submittedWithoutAnswers_isNoAnswers() {
        final UUID attemptId = UUID.randomUUID();
        when(draftAttemptRepository.findByDeliveryId(attemptId))
                .thenReturn(Optional.of(ownedDraft(attemptId, "student-1", Instant.parse("2026-09-26T11:00:00Z"))));
        // El cierre sin respuestas guarda nota 0 (la que recibe el motor); no se le muestra al alumno.
        final EvaluationEntity evaluation = EvaluationEntity.builder()
                .id(UUID.randomUUID()).deliveryId(attemptId).status(EvaluationStatus.NO_ANSWERS)
                .correction("IMMEDIATE").grade(new BigDecimal("0.00")).closedAt(Instant.now()).build();
        when(evaluationRepository.findByDeliveryId(attemptId)).thenReturn(Optional.of(evaluation));

        givenGradeScale(10);

        final AttemptResultResponse result = evaluationService.result("student-1", attemptId);

        assertThat(result.status()).isEqualTo(AttemptResultStatus.NO_ANSWERS);
        assertThat(result.gradeScale()).isEqualTo(10);
        assertThat(result.grade()).isNull();
        assertThat(result.items()).isEmpty();
    }

    @Test
    void result_ofAnotherStudent_isForbidden() {
        final UUID attemptId = UUID.randomUUID();
        when(draftAttemptRepository.findByDeliveryId(attemptId))
                .thenReturn(Optional.of(ownedDraft(attemptId, "student-1", Instant.parse("2026-09-26T13:00:00Z"))));

        final ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> evaluationService.result("student-2", attemptId));
        assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        // HU71: primero se controla el dueno; con el intento de otro alumno ni se lee la escala.
        verify(contentRepository, never()).findGradeScaleById(any());
    }

    @Test
    void result_ofUnknownAttempt_isNotFound() {
        final UUID attemptId = UUID.randomUUID();
        when(draftAttemptRepository.findByDeliveryId(attemptId)).thenReturn(Optional.empty());

        final ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> evaluationService.result("student-1", attemptId));
        assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    /**
     * Rejects dispatch when the contentBinding does not match any known content.
     */
    @Test
    void dispatch_whenContentNotFound_throwsNotFoundException() {
        final UUID deliveryId = UUID.randomUUID();
        final UUID contentId = UUID.randomUUID();

        when(evaluationRepository.findByDeliveryId(deliveryId)).thenReturn(Optional.empty());
        when(contentRepository.lockForGrading(contentId)).thenReturn(Optional.empty());

        final ClosureDispatchRequest request = buildRequest(deliveryId, contentId);

        assertThrows(ResponseStatusException.class, () -> evaluationService.dispatch(request));
    }

    /**
     * Rejects dispatch with 422 if draft belongs to a different content than the binding.
     */
    @Test
    void dispatch_whenDraftContentIdMismatches_throwsUnprocessableEntity() {
        final UUID deliveryId = UUID.randomUUID();
        final UUID contentId = UUID.randomUUID();
        final UUID otherContentId = UUID.randomUUID();

        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, contentId, "prof-1", Instant.now());
        content.setCorrection(CorrectionMode.IMMEDIATE);

        final DraftAttemptEntity draft = DraftAttemptEntity.builder().correctionDeadlineHours(72)
                .id(UUID.randomUUID())
                .deliveryId(deliveryId)
                .contentId(otherContentId)
                .answers("[]")
                .closed(false)
                .build();

        when(evaluationRepository.findByDeliveryId(deliveryId)).thenReturn(Optional.empty());
        when(contentRepository.lockForGrading(contentId)).thenReturn(Optional.of(content));
        when(draftAttemptRepository.lockByDeliveryId(deliveryId)).thenReturn(Optional.of(draft));

        final ClosureDispatchRequest request = buildRequest(deliveryId, contentId);

        assertThrows(ResponseStatusException.class, () -> evaluationService.dispatch(request));
    }

    /**
     * HU16-CA1: when a draft exists, the closure creates an evaluation with
     * FINAL status, snapshots the draft answers, and marks the draft closed.
     */
    @Test
    void dispatch_withDraft_createsEvaluationAndClosesDraft() {
        final UUID deliveryId = UUID.randomUUID();
        final UUID contentId = UUID.randomUUID();
        final String answers = "[{\"question\":1,\"answer\":\"A\"}]";

        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, contentId, "prof-1", Instant.now());
        content.setCorrection(CorrectionMode.IMMEDIATE);

        final DraftAttemptEntity draft = DraftAttemptEntity.builder().correctionDeadlineHours(72)
                .id(UUID.randomUUID())
                .deliveryId(deliveryId)
                .contentId(contentId)
                .answers(answers)
                .closed(false)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();

        when(evaluationRepository.findByDeliveryId(deliveryId)).thenReturn(Optional.empty());
        when(contentRepository.lockForGrading(contentId)).thenReturn(Optional.of(content));
        when(draftAttemptRepository.lockByDeliveryId(deliveryId)).thenReturn(Optional.of(draft));

        final EvaluationEntity saved = EvaluationEntity.builder()
                .id(UUID.randomUUID())
                .deliveryId(deliveryId)
                .attemptNumber(1)
                .status(EvaluationStatus.FINAL)
                .correction("IMMEDIATE")
                .createdAt(Instant.now())
                .build();
        when(evaluationRepository.saveAndFlush(any())).thenReturn(saved);

        final ClosureDispatchRequest request = buildRequest(deliveryId, contentId);
        final ClosureAcknowledgementResponse response = evaluationService.dispatch(request);

        assertThat(response.getStatus()).isEqualTo(EvaluationStatus.FINAL);
        assertThat(response.getCorrection()).isEqualTo("IMMEDIATE");

        // Verify draft was marked as closed.
        assertThat(draft.isClosed()).isTrue();

        // Verify the saved entity has the answer snapshot and attempt number.
        final ArgumentCaptor<EvaluationEntity> captor =
                ArgumentCaptor.forClass(EvaluationEntity.class);
        verify(evaluationRepository).saveAndFlush(captor.capture());
        assertThat(captor.getValue().getAnswersSnapshot()).isEqualTo(answers);
        assertThat(captor.getValue().getAttemptNumber()).isEqualTo(1);
    }

    /**
     * HU16-CA5: when no draft exists, the closure still succeeds with NO_ANSWERS
     * status. The queue receives it and discards it because it is not PENDING: that rule
     * is tested in ManualCorrectionServiceTest (HU16-CA5 / HU36-CA1).
     */
    @Test
    void dispatch_withoutDraft_createsEmptyEvaluationNotQueued() {
        final UUID deliveryId = UUID.randomUUID();
        final UUID contentId = UUID.randomUUID();

        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, contentId, "prof-1", Instant.now());
        content.setCorrection(CorrectionMode.DEFERRED);

        when(evaluationRepository.findByDeliveryId(deliveryId)).thenReturn(Optional.empty());
        when(contentRepository.lockForGrading(contentId)).thenReturn(Optional.of(content));
        when(draftAttemptRepository.lockByDeliveryId(deliveryId)).thenReturn(Optional.empty());

        final EvaluationEntity saved = EvaluationEntity.builder()
                .id(UUID.randomUUID())
                .deliveryId(deliveryId)
                .attemptNumber(2)
                .status(EvaluationStatus.NO_ANSWERS)
                .correction("DEFERRED")
                .createdAt(Instant.now())
                .build();
        when(evaluationRepository.saveAndFlush(any())).thenReturn(saved);

        final ClosureDispatchRequest request = new ClosureDispatchRequest(
                deliveryId, 2, new ContentBindingDto(contentId, 1));
        final ClosureAcknowledgementResponse response = evaluationService.dispatch(request);

        assertThat(response.getStatus()).isEqualTo(EvaluationStatus.NO_ANSWERS);
        assertThat(response.getCorrection()).isEqualTo("DEFERRED");

        final ArgumentCaptor<EvaluationEntity> captor =
                ArgumentCaptor.forClass(EvaluationEntity.class);
        verify(evaluationRepository).saveAndFlush(captor.capture());
        verify(manualCorrectionService).enqueue(captor.getValue());
        assertThat(captor.getValue().getAnswersSnapshot()).isNull();
        assertThat(captor.getValue().getAttemptNumber()).isEqualTo(2);
    }

    /**
     * HU16-CA2: when a concurrent insert collision occurs (DataIntegrityViolationException),
     * the service catches it, re-reads the winning evaluation by deliveryId, and returns it.
     */
    @Test
    void dispatch_whenConcurrentCollisionOccurs_reReadsAndReturnsWinner() {
        final UUID deliveryId = UUID.randomUUID();
        final UUID contentId = UUID.randomUUID();

        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, contentId, "prof-1", Instant.now());
        content.setCorrection(CorrectionMode.IMMEDIATE);

        final EvaluationEntity winningEval = EvaluationEntity.builder()
                .id(UUID.randomUUID())
                .deliveryId(deliveryId)
                .attemptNumber(1)
                .status(EvaluationStatus.FINAL)
                .correction("IMMEDIATE")
                .createdAt(Instant.now())
                .build();

        // 1st call (pre-check): empty
        // 2nd call (inside doDispatch): empty
        // 3rd call (in catch block after unique collision): returns winning record
        when(evaluationRepository.findByDeliveryId(deliveryId))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(winningEval));

        when(contentRepository.lockForGrading(contentId)).thenReturn(Optional.of(content));
        when(draftAttemptRepository.lockByDeliveryId(deliveryId)).thenReturn(Optional.empty());

        when(evaluationRepository.saveAndFlush(any()))
                .thenThrow(new DataIntegrityViolationException("duplicate key"));

        final ClosureDispatchRequest request = buildRequest(deliveryId, contentId);
        final ClosureAcknowledgementResponse response = evaluationService.dispatch(request);

        assertThat(response.getEvaluationId()).isEqualTo(winningEval.getId());
        assertThat(response.getStatus()).isEqualTo(EvaluationStatus.FINAL);
        assertThat(response.getCorrection()).isEqualTo("IMMEDIATE");
    }

    /**
     * Builds a minimal {@link ClosureDispatchRequest} for testing.
     *
     * @param deliveryId the delivery UUID to use
     * @param contentId  the content UUID to use
     * @return the request instance
     */
    private ClosureDispatchRequest buildRequest(final UUID deliveryId, final UUID contentId) {
        final ContentBindingDto binding = new ContentBindingDto(contentId, 1);
        return new ClosureDispatchRequest(deliveryId, 1, binding);
    }

    /**
     * HU32-CA5/CA7: an IMMEDIATE closure with answers is graded before saving, and the
     * per-item detail and the CHALLENGE_CORRECTED row are written after it.
     */
    @Test
    void dispatch_immediateWithAnswers_gradesAndRecordsDetailAndEvent() {
        final UUID deliveryId = UUID.randomUUID();
        final UUID contentId = UUID.randomUUID();
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, contentId, "prof-1", Instant.now());
        content.setCorrection(CorrectionMode.IMMEDIATE);
        stubClosure(deliveryId, content, "[{\"item_version_id\":1,\"response\":{\"value\":true}}]");

        evaluationService.dispatch(buildRequest(deliveryId, contentId));

        final ArgumentCaptor<EvaluationEntity> captor = ArgumentCaptor.forClass(EvaluationEntity.class);
        verify(evaluationRepository).saveAndFlush(captor.capture());
        assertThat(captor.getValue().getGrade()).isEqualByComparingTo("75.00");
        @SuppressWarnings("unchecked")
        final ArgumentCaptor<List<EvaluationItemEntity>> items = ArgumentCaptor.forClass(List.class);
        verify(evaluationItemRepository).saveAll(items.capture());
        assertThat(items.getValue()).singleElement()
                .satisfies(item -> assertThat(item.getPointsObtained()).isEqualByComparingTo("75.00"));
        verify(correctionEventWriter).write(captor.getValue());
    }

    /**
     * HU33: una entrega diferida guarda detalle parcial, sin nota ni evento.
     */
    @Test
    void dispatch_deferredWithAnswers_isPartiallyGraded() {
        final UUID deliveryId = UUID.randomUUID();
        final UUID contentId = UUID.randomUUID();
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, contentId, "prof-1", Instant.now());
        content.setCorrection(CorrectionMode.DEFERRED);
        stubClosure(deliveryId, content, "[{\"item_version_id\":1,\"response\":{\"value\":true}}]");
        when(gradingService.grade(any(), any(), any(), any())).thenReturn(new GradingResult(null,
                List.of(new GradingResult.ItemScore(1L, new BigDecimal("100.00"), null))));

        evaluationService.dispatch(buildRequest(deliveryId, contentId));

        final ArgumentCaptor<EvaluationEntity> captor = ArgumentCaptor.forClass(EvaluationEntity.class);
        verify(evaluationRepository).saveAndFlush(captor.capture());
        assertThat(captor.getValue().getGrade()).isNull();
        assertThat(captor.getValue().getStatus()).isEqualTo("PENDING");
        verify(gradingService).grade(any(), any(), any(), any());
        verify(evaluationItemRepository).saveAll(anyList());
        verify(correctionEventWriter, never()).write(any());
        // HU36-CA1: lo que queda sin nota entra a la cola del profesor.
        verify(manualCorrectionService).enqueue(captor.getValue());
    }

    /**
     * Bolsa de preguntas: el intento que no recibio la abierta se corrige entero al cerrar. Cierra FINAL, con
     * nota y CHALLENGE_CORRECTED, sin correctionDueAt, aunque el contenido tenga una abierta.
     */
    @Test
    @DisplayName("Bolsa: un intento que no recibio la abierta cierra FINAL con nota, sin correccion pendiente")
    void dispatch_pooledAttemptWithoutTheOpenQuestion_isFinalGradedAndNotPending() {
        final UUID deliveryId = UUID.randomUUID();
        final UUID contentId = UUID.randomUUID();
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, contentId, "prof-1", Instant.now());
        content.setCorrection(CorrectionMode.DEFERRED);
        final ContentItemEntity objective = itemOf(content, ItemType.TRUE_FALSE, "100.00");
        itemOf(content, ItemType.OPEN_ANSWER, "30.00");
        stubClosure(deliveryId, content, ANSWERS);
        when(questionDraws.questionsIfDrawn(deliveryId, content)).thenReturn(Optional.of(List.of(objective)));
        when(questionDraws.questionsForClosure(deliveryId, content)).thenReturn(List.of(objective));

        final ClosureAcknowledgementResponse response = evaluationService.dispatch(buildRequest(deliveryId, contentId));

        assertThat(response.getStatus()).isEqualTo(EvaluationStatus.FINAL);
        assertThat(response.getCorrection()).isEqualTo("IMMEDIATE");
        final EvaluationEntity saved = savedEvaluation();
        assertThat(saved.getStatus()).isEqualTo(EvaluationStatus.FINAL);
        assertThat(saved.getCorrection()).isEqualTo("IMMEDIATE");
        assertThat(saved.getGrade()).isEqualByComparingTo("75.00");
        assertThat(saved.getCorrectionDueAt()).isNull();
        verify(correctionEventWriter).write(saved);
    }

    /**
     * Bolsa de preguntas: el intento que recibio la abierta queda PENDING, como antes, con su plazo de HU82 y sin
     * nota ni CHALLENGE_CORRECTED hasta que corrija el profesor.
     */
    @Test
    @DisplayName("Bolsa: un intento que recibio la abierta queda PENDING con plazo y sin nota")
    void dispatch_pooledAttemptWithTheOpenQuestion_isPendingWithDeadline() {
        final UUID deliveryId = UUID.randomUUID();
        final UUID contentId = UUID.randomUUID();
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, contentId, "prof-1", Instant.now());
        content.setCorrection(CorrectionMode.DEFERRED);
        final ContentItemEntity objective = itemOf(content, ItemType.TRUE_FALSE, "70.00");
        final ContentItemEntity open = itemOf(content, ItemType.OPEN_ANSWER, "30.00");
        stubClosure(deliveryId, content, ANSWERS);
        when(questionDraws.questionsIfDrawn(deliveryId, content)).thenReturn(Optional.of(List.of(objective, open)));
        when(questionDraws.questionsForClosure(deliveryId, content)).thenReturn(List.of(objective, open));
        when(gradingService.grade(any(), any(), any(), any())).thenReturn(new GradingResult(null,
                List.of(new GradingResult.ItemScore(1L, new BigDecimal("70.00"), new BigDecimal("70.00")),
                        new GradingResult.ItemScore(2L, new BigDecimal("30.00"), null))));

        final ClosureAcknowledgementResponse response = evaluationService.dispatch(buildRequest(deliveryId, contentId));

        assertThat(response.getStatus()).isEqualTo(EvaluationStatus.FINAL);
        assertThat(response.getCorrection()).isEqualTo("DEFERRED");
        final EvaluationEntity saved = savedEvaluation();
        assertThat(saved.getStatus()).isEqualTo(EvaluationStatus.PENDING);
        assertThat(saved.getCorrection()).isEqualTo("DEFERRED");
        assertThat(saved.getGrade()).isNull();
        assertThat(saved.getCorrectionDueAt()).isNotNull();
        verify(manualCorrectionService).enqueue(saved);
        verify(correctionEventWriter, never()).write(any());
    }

    /**
     * Bolsa de preguntas: una entrega del alumno sin respuestas vence con SUBMIT y cuenta cero, tenga o no la
     * abierta. Si la recibio, no queda pendiente: no hay nada que corregir.
     */
    @Test
    @DisplayName("Bolsa: expire con SUBMIT y sin respuestas da cero, sin correccion pendiente, aunque recibio la abierta")
    void expire_withSubmitAndNoAnswersInAPool_isZeroWithoutPendingCorrection() {
        final UUID attemptId = UUID.randomUUID();
        final UUID contentId = UUID.randomUUID();
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, contentId, "prof-1", Instant.now());
        content.setCorrection(CorrectionMode.DEFERRED);
        final ContentItemEntity objective = itemOf(content, ItemType.TRUE_FALSE, "70.00");
        final ContentItemEntity open = itemOf(content, ItemType.OPEN_ANSWER, "30.00");
        final DraftAttemptEntity draft = draftOf(attemptId, contentId, "[]",
                Instant.parse("2026-09-26T11:58:00Z"), OnTimeLimit.SUBMIT);
        when(draftAttemptRepository.findByDeliveryId(attemptId)).thenReturn(Optional.of(draft));
        when(draftAttemptRepository.lockByDeliveryId(attemptId)).thenReturn(Optional.of(draft));
        when(evaluationRepository.findByDeliveryId(attemptId)).thenReturn(Optional.empty());
        when(contentRepository.lockForGrading(contentId)).thenReturn(Optional.of(content));
        when(questionDraws.questionsIfDrawn(attemptId, content)).thenReturn(Optional.of(List.of(objective, open)));

        final boolean closed = evaluationService.expire(attemptId, null, Instant.parse("2026-09-26T11:59:00Z"));

        assertThat(closed).isTrue();
        final EvaluationEntity saved = savedEvaluation();
        assertThat(saved.getStatus()).isEqualTo(EvaluationStatus.NO_ANSWERS);
        assertThat(saved.getGrade()).isEqualByComparingTo("0.00");
        assertThat(saved.getCorrectionDueAt()).isNull();
        verify(gradingService, never()).grade(any(), any(), any(), any());
        verify(manualCorrectionService).enqueue(saved);
    }

    /**
     * Crea un item del contenido con una version de ese tipo, como lo recibe un intento.
     *
     * @param content el contenido al que se agrega
     * @param type    el tipo de la pregunta
     * @param points  el puntaje de la pregunta
     * @return el item agregado
     */
    private static ContentItemEntity itemOf(final ContentEntity content, final ItemType type, final String points) {
        final ItemVersionEntity version = new ItemVersionEntity();
        version.setType(type);
        return content.addItem(version, content.getItems().size() + 1, new BigDecimal(points));
    }

    /**
     * HU41-CA3 / BDD 4 (#3093): si la correccion falla porque una pregunta no tiene
     * {@code Corrector}, el cierre propaga el error y no guarda la evaluacion, ni el
     * detalle por pregunta, ni el evento: ninguna pregunta queda marcada como corregida.
     * Que la transaccion real ademas deshaga el cierre del borrador lo prueba, contra
     * Postgres, {@code GradingOnClosurePostgresTest} (CA7 de HU32).
     */
    @Test
    void dispatch_ca3GradingFailureForAnUnregisteredTypeSavesNothing() {
        final UUID deliveryId = UUID.randomUUID();
        final UUID contentId = UUID.randomUUID();
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, contentId, "prof-1", Instant.now());
        content.setCorrection(CorrectionMode.IMMEDIATE);
        stubClosure(deliveryId, content, "[{\"item_version_id\":1,\"response\":{\"value\":true}}]");
        when(gradingService.grade(any(), any(), any(), any())).thenThrow(new ResponseStatusException(
                HttpStatus.INTERNAL_SERVER_ERROR, "No hay un Corrector registrado para el tipo SHORT_ANSWER"));

        final ClosureDispatchRequest request = buildRequest(deliveryId, contentId);
        final ResponseStatusException thrown = assertThrows(ResponseStatusException.class,
                () -> evaluationService.dispatch(request));

        assertThat(thrown.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(thrown.getReason()).contains("SHORT_ANSWER");
        verify(evaluationRepository, never()).saveAndFlush(any());
        verify(evaluationItemRepository, never()).saveAll(anyList());
        verify(correctionEventWriter, never()).write(any());
    }

    private void stubClosure(final UUID deliveryId, final ContentEntity content, final String answers) {
        final DraftAttemptEntity draft = DraftAttemptEntity.builder().correctionDeadlineHours(72)
                .id(UUID.randomUUID())
                .deliveryId(deliveryId)
                .contentId(content.getId())
                .answers(answers)
                .closed(false)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();
        when(evaluationRepository.findByDeliveryId(deliveryId)).thenReturn(Optional.empty());
        when(contentRepository.lockForGrading(content.getId())).thenReturn(Optional.of(content));
        when(draftAttemptRepository.lockByDeliveryId(deliveryId)).thenReturn(Optional.of(draft));
    }

    // ---------- HU107 · lote D: submit, vencimiento y avisos del motor ----------

    /** Respuestas guardadas de una pregunta, para los borradores que si tienen respuestas. */
    private static final String ANSWERS = "[{\"item_version_id\":1,\"response\":{\"value\":true}}]";

    /** El instante del reloj fijo del test. */
    private static final Instant NOW = Instant.parse("2026-09-26T12:00:00.000001Z");

    /** Un borrador del intento con el contenido, las respuestas, el plazo y la accion al vencer pedidos. */
    private static DraftAttemptEntity draftOf(final UUID attemptId, final UUID contentId, final String answers,
                                              final Instant closesAt, final OnTimeLimit onTimeLimit) {
        return DraftAttemptEntity.builder().correctionDeadlineHours(72)
                .id(UUID.randomUUID())
                .deliveryId(attemptId)
                .contentId(contentId)
                .studentId("student-1")
                .answers(answers)
                .closesAt(closesAt)
                .onTimeLimit(onTimeLimit)
                .closed(false)
                .build();
    }

    /** Una evaluacion ya entregada, con el estado pedido. */
    private static EvaluationEntity delivered(final UUID attemptId, final String status) {
        return EvaluationEntity.builder()
                .id(UUID.randomUUID())
                .deliveryId(attemptId)
                .contentId(UUID.randomUUID())
                .status(status)
                .correction("DEFERRED")
                .createdAt(Instant.parse("2026-09-26T10:00:00Z"))
                .closedAt(Instant.parse("2026-09-26T10:00:00Z"))
                .build();
    }

    /** Deja listo el cierre de un vencimiento: el intento, el contenido y ninguna entrega previa. */
    private void stubExpiry(final UUID attemptId, final DraftAttemptEntity draft) {
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, draft.getContentId(), "prof-1",
                Instant.parse("2026-09-01T00:00:00Z"));
        content.setCorrection(CorrectionMode.IMMEDIATE);
        when(draftAttemptRepository.findByDeliveryId(attemptId)).thenReturn(Optional.of(draft));
        when(draftAttemptRepository.lockByDeliveryId(attemptId)).thenReturn(Optional.of(draft));
        when(evaluationRepository.findByDeliveryId(attemptId)).thenReturn(Optional.empty());
        when(contentRepository.lockForGrading(content.getId())).thenReturn(Optional.of(content));
    }

    private EvaluationEntity savedEvaluation() {
        final ArgumentCaptor<EvaluationEntity> captor = ArgumentCaptor.forClass(EvaluationEntity.class);
        verify(evaluationRepository).saveAndFlush(captor.capture());
        return captor.getValue();
    }

    @Test
    @DisplayName("HU107-CA1 · HU65: si otra entrega gana la carrera, submit devuelve la nota del ganador")
    void submit_whenAConcurrentSubmitWins_returnsTheWinnersResult() {
        final UUID attemptId = UUID.randomUUID();
        final DraftAttemptEntity draft = draftOf(attemptId, UUID.randomUUID(), ANSWERS, null, null);
        final EvaluationEntity winner = delivered(attemptId, EvaluationStatus.FINAL);
        winner.setCorrection("IMMEDIATE");
        winner.setGrade(new BigDecimal("80.00"));
        when(draftAttemptRepository.findByDeliveryId(attemptId)).thenReturn(Optional.of(draft));
        givenGradeScale(10);
        when(evaluationRepository.findByDeliveryId(attemptId)).thenReturn(Optional.empty())
                .thenReturn(Optional.of(winner));
        doThrow(new DataIntegrityViolationException("duplicate key")).when(transactionTemplate).execute(any());

        final AttemptResultResponse result = evaluationService.submit("student-1", attemptId);

        assertThat(result.status()).isEqualTo(AttemptResultStatus.GRADED);
        assertThat(result.submitted()).isTrue();
        assertThat(result.grade()).isEqualByComparingTo("80.00");
        assertThat(result.gradeScale()).isEqualTo(10);
        verify(evaluationRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU65: si la carrera no deja ganador, submit propaga la violacion original")
    void submit_whenTheCollisionLeavesNoWinner_rethrowsTheViolation() {
        final UUID attemptId = UUID.randomUUID();
        final DraftAttemptEntity draft = draftOf(attemptId, UUID.randomUUID(), ANSWERS, null, null);
        final DataIntegrityViolationException collision = new DataIntegrityViolationException("duplicate key");
        when(draftAttemptRepository.findByDeliveryId(attemptId)).thenReturn(Optional.of(draft));
        givenGradeScale(100);
        when(evaluationRepository.findByDeliveryId(attemptId)).thenReturn(Optional.empty());
        doThrow(collision).when(transactionTemplate).execute(any());

        assertThatThrownBy(() -> evaluationService.submit("student-1", attemptId)).isSameAs(collision);
    }

    @Test
    @DisplayName("HU107-CA1 · HU79-CA6: el cuestionario del mago no se entrega, se cierra con la ultima confirmacion")
    void submit_aWizardAttempt_isRejectedWithoutClosing() {
        final UUID attemptId = UUID.randomUUID();
        final DraftAttemptEntity draft = draftOf(attemptId, UUID.randomUUID(), ANSWERS, null, null);
        when(draftAttemptRepository.findByDeliveryId(attemptId)).thenReturn(Optional.of(draft));
        when(contentRepository.findQuizModeById(draft.getContentId())).thenReturn(Optional.of(QuizMode.WIZARD));

        assertThatThrownBy(() -> evaluationService.submit("student-1", attemptId))
                .isInstanceOfSatisfying(TheoryException.class, ex -> {
                    assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_ATTEMPT_SEQUENTIAL_ONLY);
                    assertThat(ex.getReason()).isEqualTo(WizardAttemptErrors.SEQUENTIAL_ONLY);
                });
        verify(transactionTemplate, never()).execute(any());
        verify(evaluationRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU102: con el plazo vencido y SUBMIT el alumno no entrega, lo entrega el motor")
    void submit_afterTheDeadlineWithSubmit_isRejectedWithDeadlinePassed() {
        final UUID attemptId = UUID.randomUUID();
        final DraftAttemptEntity draft = draftOf(attemptId, UUID.randomUUID(), ANSWERS,
                Instant.parse("2026-09-26T11:00:00Z"), OnTimeLimit.SUBMIT);
        when(draftAttemptRepository.findByDeliveryId(attemptId)).thenReturn(Optional.of(draft));
        when(draftAttemptRepository.lockByDeliveryId(attemptId)).thenReturn(Optional.of(draft));
        when(contentRepository.lockForGrading(draft.getContentId())).thenReturn(Optional.of(
                new ContentEntity(TestOrganizations.PRIMARY, draft.getContentId(), "prof-1", Instant.parse("2026-09-26T10:00:00Z"))));
        givenGradeScale(100);
        when(evaluationRepository.findByDeliveryId(attemptId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> evaluationService.submit("student-1", attemptId))
                .isInstanceOfSatisfying(TheoryException.class, ex -> {
                    assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_ATTEMPT_DEADLINE_PASSED);
                    assertThat(ex.getReason()).isEqualTo(AttemptDeadline.PASSED);
                });
        verify(evaluationRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU102: si el motor ya cerro el intento sin entrega (CLOSE), no hay entrega posible")
    void submit_afterTheEngineClosedTheAttempt_isRejectedWithClosedByEngine() {
        final UUID attemptId = UUID.randomUUID();
        final DraftAttemptEntity draft = draftOf(attemptId, UUID.randomUUID(), ANSWERS, null, OnTimeLimit.CLOSE);
        draft.setEngineClosedAt(Instant.parse("2026-09-26T11:30:00Z"));
        when(draftAttemptRepository.findByDeliveryId(attemptId)).thenReturn(Optional.of(draft));
        when(draftAttemptRepository.lockByDeliveryId(attemptId)).thenReturn(Optional.of(draft));
        when(contentRepository.lockForGrading(draft.getContentId())).thenReturn(Optional.of(
                new ContentEntity(TestOrganizations.PRIMARY, draft.getContentId(), "prof-1", Instant.parse("2026-09-26T10:00:00Z"))));
        givenGradeScale(100);
        when(evaluationRepository.findByDeliveryId(attemptId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> evaluationService.submit("student-1", attemptId))
                .isInstanceOfSatisfying(TheoryException.class, ex -> {
                    assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_ATTEMPT_DEADLINE_PASSED);
                    assertThat(ex.getReason()).isEqualTo(AttemptDeadline.CLOSED_BY_ENGINE);
                });
        verify(evaluationRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU102: si el intento ya no se puede bloquear, submit no rechaza por plazo y devuelve el cierre")
    void submit_whenTheLockFindsNoAttempt_doesNotRejectByDeadline() {
        final UUID attemptId = UUID.randomUUID();
        // El plazo ya paso con SUBMIT: si se evaluara, seria un 409. Con el bloqueo vacio no se evalua.
        final DraftAttemptEntity draft = draftOf(attemptId, UUID.randomUUID(), ANSWERS,
                Instant.parse("2026-09-26T11:00:00Z"), OnTimeLimit.SUBMIT);
        final EvaluationEntity closure = delivered(attemptId, EvaluationStatus.PENDING);
        when(draftAttemptRepository.findByDeliveryId(attemptId)).thenReturn(Optional.of(draft));
        when(draftAttemptRepository.lockByDeliveryId(attemptId)).thenReturn(Optional.empty());
        givenGradeScale(100);
        when(evaluationRepository.findByDeliveryId(attemptId)).thenReturn(Optional.empty())
                .thenReturn(Optional.of(closure));
        when(contentRepository.lockForGrading(draft.getContentId()))
                .thenReturn(Optional.of(new ContentEntity(TestOrganizations.PRIMARY, draft.getContentId(), "prof-1", Instant.now())));

        final AttemptResultResponse result = evaluationService.submit("student-1", attemptId);

        assertThat(result.status()).isEqualTo(AttemptResultStatus.UNDER_REVIEW);
        verify(evaluationRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU102: si otro cierre gano mientras se esperaba el bloqueo, submit no rechaza por plazo")
    void submit_whenAnotherClosureAlreadyExists_doesNotRejectByDeadline() {
        final UUID attemptId = UUID.randomUUID();
        final DraftAttemptEntity draft = draftOf(attemptId, UUID.randomUUID(), ANSWERS,
                Instant.parse("2026-09-26T11:00:00Z"), OnTimeLimit.SUBMIT);
        final EvaluationEntity closure = delivered(attemptId, EvaluationStatus.PENDING);
        when(draftAttemptRepository.findByDeliveryId(attemptId)).thenReturn(Optional.of(draft));
        when(draftAttemptRepository.lockByDeliveryId(attemptId)).thenReturn(Optional.of(draft));
        givenGradeScale(100);
        when(evaluationRepository.findByDeliveryId(attemptId)).thenReturn(Optional.empty())
                .thenReturn(Optional.of(closure));
        when(contentRepository.lockForGrading(draft.getContentId()))
                .thenReturn(Optional.of(new ContentEntity(TestOrganizations.PRIMARY, draft.getContentId(), "prof-1", Instant.now())));

        final AttemptResultResponse result = evaluationService.submit("student-1", attemptId);

        assertThat(result.status()).isEqualTo(AttemptResultStatus.UNDER_REVIEW);
        verify(evaluationRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("HU113 CA3 y HU102: SUBMIT evalúa señales y conserva la hora del motor")
    void expire_withSubmitAndADifferentExpiredAt_closesWithTheEnginesInstantInMicros() {
        final UUID attemptId = UUID.randomUUID();
        final DraftAttemptEntity draft = draftOf(attemptId, UUID.randomUUID(), ANSWERS,
                Instant.parse("2026-09-26T11:58:00Z"), OnTimeLimit.SUBMIT);
        stubExpiry(attemptId, draft);

        final boolean closed = evaluationService.expire(attemptId, null, Instant.parse("2026-09-26T11:59:00.123456789Z"));

        assertThat(closed).isTrue();
        final EvaluationEntity saved = savedEvaluation();
        assertThat(saved.getClosedAt()).isEqualTo(Instant.parse("2026-09-26T11:59:00.123456Z"));
        assertThat(saved.getStatus()).isEqualTo(EvaluationStatus.FINAL);
        verify(integrityEvaluationJobs).enqueue(attemptId, saved.getId(), TestOrganizations.PRIMARY);
        verify(correctionEventWriter, never()).writeAttemptFinalized(any());
        verify(correctionEventWriter).write(saved);
    }

    @Test
    @DisplayName("HU107-CA1 · HU102: si expired_at coincide con el plazo de la apertura, la entrega vale esa hora")
    void expire_withSubmitAndTheSameExpiredAtAsTheDeadline_closesAtThatInstant() {
        final UUID attemptId = UUID.randomUUID();
        final Instant deadline = Instant.parse("2026-09-26T11:59:00.123456Z");
        stubExpiry(attemptId, draftOf(attemptId, UUID.randomUUID(), ANSWERS, deadline, OnTimeLimit.SUBMIT));

        assertThat(evaluationService.expire(attemptId, OnTimeLimit.SUBMIT, deadline)).isTrue();

        assertThat(savedEvaluation().getClosedAt()).isEqualTo(deadline);
    }

    @Test
    @DisplayName("HU107-CA1 · HU102: si la apertura no trajo plazo, la entrega vale el expired_at del motor")
    void expire_withSubmitAndNoDeadlineOnTheDraft_closesAtTheEventsInstant() {
        final UUID attemptId = UUID.randomUUID();
        stubExpiry(attemptId, draftOf(attemptId, UUID.randomUUID(), ANSWERS, null, OnTimeLimit.SUBMIT));

        assertThat(evaluationService.expire(attemptId, null, Instant.parse("2026-09-26T11:59:00Z"))).isTrue();

        assertThat(savedEvaluation().getClosedAt()).isEqualTo(Instant.parse("2026-09-26T11:59:00Z"));
    }

    @Test
    @DisplayName("HU107-CA1 · HU102: sin expired_at, la entrega del motor vale el plazo de la apertura")
    void expire_withSubmitAndNoExpiredAt_closesAtTheOpeningDeadline() {
        final UUID attemptId = UUID.randomUUID();
        final Instant deadline = Instant.parse("2026-09-26T11:50:00Z");
        stubExpiry(attemptId, draftOf(attemptId, UUID.randomUUID(), ANSWERS, deadline, OnTimeLimit.SUBMIT));

        assertThat(evaluationService.expire(attemptId)).isTrue();

        assertThat(savedEvaluation().getClosedAt()).isEqualTo(deadline);
    }

    @Test
    @DisplayName("HU107-CA1 · HU66: un evento sin accion cierra como una entrega y anuncia ATTEMPT_FINALIZED")
    void expire_withoutAnyAction_closesLikeASubmissionAndAnnounces() {
        final UUID attemptId = UUID.randomUUID();
        stubExpiry(attemptId, draftOf(attemptId, UUID.randomUUID(), ANSWERS, null, null));

        assertThat(evaluationService.expire(attemptId)).isTrue();

        final EvaluationEntity saved = savedEvaluation();
        assertThat(saved.getClosedAt()).isEqualTo(NOW);
        verify(correctionEventWriter).writeAttemptFinalized(saved);
    }

    @Test
    @DisplayName("HU107-CA1 · HU66: si el alumno entrega mientras vence el intento, expire devuelve false sin propagar")
    void expire_whenTheAttemptIsSubmittedMeanwhile_returnsFalse() {
        final UUID attemptId = UUID.randomUUID();
        when(draftAttemptRepository.findByDeliveryId(attemptId)).thenReturn(Optional.of(
                draftOf(attemptId, UUID.randomUUID(), ANSWERS, null, OnTimeLimit.SUBMIT)));
        when(evaluationRepository.findByDeliveryId(attemptId)).thenReturn(Optional.empty(),
                Optional.of(delivered(attemptId, EvaluationStatus.FINAL)));
        doThrow(new DataIntegrityViolationException("duplicate key")).when(transactionTemplate).execute(any());

        assertThat(evaluationService.expire(attemptId, null, null)).isFalse();

        verify(evaluationRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("HU66: si la violacion no deja una entrega ganadora, expire la propaga para que Kafka reintente")
    void expire_whenTheViolationLeavesNoWinner_rethrowsIt() {
        final UUID attemptId = UUID.randomUUID();
        final DataIntegrityViolationException violation = new DataIntegrityViolationException("not-null");
        when(draftAttemptRepository.findByDeliveryId(attemptId)).thenReturn(Optional.of(
                draftOf(attemptId, UUID.randomUUID(), ANSWERS, null, OnTimeLimit.SUBMIT)));
        when(evaluationRepository.findByDeliveryId(attemptId)).thenReturn(Optional.empty());
        doThrow(violation).when(transactionTemplate).execute(any());

        assertThatThrownBy(() -> evaluationService.expire(attemptId, null, null)).isSameAs(violation);
    }

    @Test
    @DisplayName("HU107-CA1 · HU66: el vencimiento de un intento desconocido o ya entregado se ignora")
    void expire_forAnUnknownOrDeliveredAttempt_isIgnored() {
        final UUID unknown = UUID.randomUUID();
        final UUID submitted = UUID.randomUUID();
        when(draftAttemptRepository.findByDeliveryId(unknown)).thenReturn(Optional.empty());
        when(draftAttemptRepository.findByDeliveryId(submitted)).thenReturn(Optional.of(
                draftOf(submitted, UUID.randomUUID(), ANSWERS, null, OnTimeLimit.SUBMIT)));
        when(evaluationRepository.findByDeliveryId(submitted))
                .thenReturn(Optional.of(delivered(submitted, EvaluationStatus.FINAL)));

        assertThat(evaluationService.expire(unknown)).isFalse();
        assertThat(evaluationService.expire(submitted)).isFalse();

        verify(transactionTemplate, never()).execute(any());
        verify(evaluationRepository, never()).saveAndFlush(any());
    }

    @ParameterizedTest(name = "[{index}] evento={0} apertura={1}")
    @CsvSource({"MARK_LATE,", "CLOSE,", ",MARK_LATE", ",CLOSE"})
    @DisplayName("HU107-CA1 · HU102: con MARK_LATE o CLOSE el vencimiento no cierra el intento")
    void expire_withMarkLateOrClose_doesNotCloseTheAttempt(final OnTimeLimit fromEvent, final OnTimeLimit onOpening) {
        final UUID attemptId = UUID.randomUUID();
        when(draftAttemptRepository.findByDeliveryId(attemptId)).thenReturn(Optional.of(
                draftOf(attemptId, UUID.randomUUID(), ANSWERS, null, onOpening)));
        when(evaluationRepository.findByDeliveryId(attemptId)).thenReturn(Optional.empty());

        assertThat(evaluationService.expire(attemptId, fromEvent, null)).isFalse();

        verify(transactionTemplate, never()).execute(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU82: el aviso del motor sobre un intento sin entrega se ignora")
    void expireCorrectionByEngine_withoutADelivery_isIgnored() {
        final UUID attemptId = UUID.randomUUID();
        when(evaluationRepository.findByDeliveryId(attemptId)).thenReturn(Optional.empty());

        assertThat(evaluationService.expireCorrectionByEngine(attemptId)).isFalse();

        verify(evaluationRepository, never()).lockById(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU82: si la evaluacion ya no esta al bloquearla, el aviso no cambia nada")
    void expireCorrectionByEngine_whenTheLockFindsNothing_returnsFalse() {
        final UUID attemptId = UUID.randomUUID();
        final EvaluationEntity evaluation = delivered(attemptId, EvaluationStatus.PENDING);
        when(evaluationRepository.findByDeliveryId(attemptId)).thenReturn(Optional.of(evaluation));
        when(evaluationRepository.lockById(evaluation.getId())).thenReturn(Optional.empty());

        assertThat(evaluationService.expireCorrectionByEngine(attemptId)).isFalse();

        assertThat(evaluation.getEngineExpiredAt()).isNull();
    }

    @Test
    @DisplayName("HU107-CA1 · HU82: un segundo aviso del motor no pisa el primero")
    void expireCorrectionByEngine_whenAlreadyMarked_keepsTheFirstInstant() {
        final UUID attemptId = UUID.randomUUID();
        final Instant first = Instant.parse("2026-09-26T09:00:00Z");
        final EvaluationEntity evaluation = delivered(attemptId, EvaluationStatus.EXPIRED);
        evaluation.setEngineExpiredAt(first);
        when(evaluationRepository.findByDeliveryId(attemptId)).thenReturn(Optional.of(evaluation));
        when(evaluationRepository.lockById(evaluation.getId())).thenReturn(Optional.of(evaluation));

        assertThat(evaluationService.expireCorrectionByEngine(attemptId)).isFalse();

        assertThat(evaluation.getEngineExpiredAt()).isEqualTo(first);
    }

    @Test
    @DisplayName("HU107-CA1 · HU82 / CI-40: una entrega sin respuestas (NO_ANSWERS) no tiene correccion que vencer")
    void expireCorrectionByEngine_forNoAnswers_changesNothing() {
        final UUID attemptId = UUID.randomUUID();
        final EvaluationEntity evaluation = delivered(attemptId, EvaluationStatus.NO_ANSWERS);
        when(evaluationRepository.findByDeliveryId(attemptId)).thenReturn(Optional.of(evaluation));
        when(evaluationRepository.lockById(evaluation.getId())).thenReturn(Optional.of(evaluation));

        assertThat(evaluationService.expireCorrectionByEngine(attemptId)).isFalse();

        assertThat(evaluation.getEngineExpiredAt()).isNull();
        assertThat(evaluation.getStatus()).isEqualTo(EvaluationStatus.NO_ANSWERS);
    }

    @ParameterizedTest(name = "[{index}] {0} pasa a {1}")
    @CsvSource({"PENDING,EXPIRED", "FINAL,FINAL", "EXPIRED,EXPIRED"})
    @DisplayName("HU107-CA1 · HU82: el aviso del motor marca engine_expired_at; solo una correccion pendiente vence")
    void expireCorrectionByEngine_marksTheInstantAndOnlyExpiresAPendingCorrection(final String before,
                                                                                    final String after) {
        final UUID attemptId = UUID.randomUUID();
        final EvaluationEntity evaluation = delivered(attemptId, before);
        when(evaluationRepository.findByDeliveryId(attemptId)).thenReturn(Optional.of(evaluation));
        when(evaluationRepository.lockById(evaluation.getId())).thenReturn(Optional.of(evaluation));

        assertThat(evaluationService.expireCorrectionByEngine(attemptId)).isTrue();

        assertThat(evaluation.getEngineExpiredAt()).isEqualTo(NOW);
        assertThat(evaluation.getStatus()).isEqualTo(after);
    }

    @Test
    @DisplayName("HU107-CA1 · HU102: el cierre por tiempo de un intento desconocido se ignora")
    void closeByEngine_forAnUnknownAttempt_isIgnored() {
        final UUID attemptId = UUID.randomUUID();
        when(draftAttemptRepository.lockByDeliveryId(attemptId)).thenReturn(Optional.empty());

        assertThat(evaluationService.closeByEngine(attemptId)).isFalse();

        verify(evaluationRepository, never()).findByDeliveryId(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU102: un segundo aviso de cierre no cambia el instante del primero")
    void closeByEngine_whenAlreadyClosedByTheEngine_keepsTheFirstInstant() {
        final UUID attemptId = UUID.randomUUID();
        final Instant first = Instant.parse("2026-09-26T09:00:00Z");
        final DraftAttemptEntity draft = draftOf(attemptId, UUID.randomUUID(), ANSWERS, null, OnTimeLimit.CLOSE);
        draft.closeByEngine(first);
        when(draftAttemptRepository.lockByDeliveryId(attemptId)).thenReturn(Optional.of(draft));

        assertThat(evaluationService.closeByEngine(attemptId)).isFalse();

        assertThat(draft.getEngineClosedAt()).isEqualTo(first);
        verify(evaluationRepository, never()).findByDeliveryId(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU102: el motor no puede cerrar sin entrega un intento que ya se entrego aca")
    void closeByEngine_forAnAlreadyDeliveredAttempt_leavesTheDraftUntouched() {
        final UUID attemptId = UUID.randomUUID();
        final DraftAttemptEntity draft = draftOf(attemptId, UUID.randomUUID(), ANSWERS, null, OnTimeLimit.CLOSE);
        when(draftAttemptRepository.lockByDeliveryId(attemptId)).thenReturn(Optional.of(draft));
        when(evaluationRepository.findByDeliveryId(attemptId))
                .thenReturn(Optional.of(delivered(attemptId, EvaluationStatus.FINAL)));

        assertThat(evaluationService.closeByEngine(attemptId)).isFalse();

        assertThat(draft.getEngineClosedAt()).isNull();
        assertThat(draft.isClosed()).isFalse();
    }

    @Test
    @DisplayName("HU107-CA1 · HU102: el cierre por tiempo congela el borrador con la hora del reloj")
    void closeByEngine_forAnOpenAttempt_freezesTheDraft() {
        final UUID attemptId = UUID.randomUUID();
        final DraftAttemptEntity draft = draftOf(attemptId, UUID.randomUUID(), ANSWERS, null, OnTimeLimit.CLOSE);
        when(draftAttemptRepository.lockByDeliveryId(attemptId)).thenReturn(Optional.of(draft));
        when(evaluationRepository.findByDeliveryId(attemptId)).thenReturn(Optional.empty());

        assertThat(evaluationService.closeByEngine(attemptId)).isTrue();

        assertThat(draft.isClosed()).isTrue();
        assertThat(draft.getEngineClosedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("HU107-CA1 · HU102: el rechazo de una entrega tardia que no tenemos se ignora")
    void rejectLateDelivery_withoutADelivery_isIgnored() {
        final UUID attemptId = UUID.randomUUID();
        when(evaluationRepository.findByDeliveryId(attemptId)).thenReturn(Optional.empty());

        assertThat(evaluationService.rejectLateDelivery(attemptId)).isFalse();

        verify(transactionTemplate, never()).execute(any());
        verify(evaluationRepository, never()).lockById(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU102: si la entrega ya no esta al bloquearla, el rechazo no cambia nada")
    void rejectLateDelivery_whenTheLockFindsNothing_returnsFalse() {
        final UUID attemptId = UUID.randomUUID();
        final EvaluationEntity evaluation = delivered(attemptId, EvaluationStatus.PENDING);
        when(evaluationRepository.findByDeliveryId(attemptId)).thenReturn(Optional.of(evaluation));
        when(evaluationRepository.lockById(evaluation.getId())).thenReturn(Optional.empty());

        assertThat(evaluationService.rejectLateDelivery(attemptId)).isFalse();

        assertThat(evaluation.getEngineRejectedAt()).isNull();
    }

    @Test
    @DisplayName("HU107-CA1 · HU102: un segundo rechazo no pisa el instante del primero")
    void rejectLateDelivery_whenAlreadyRejected_keepsTheFirstInstant() {
        final UUID attemptId = UUID.randomUUID();
        final Instant first = Instant.parse("2026-09-26T09:00:00Z");
        final EvaluationEntity evaluation = delivered(attemptId, EvaluationStatus.PENDING);
        evaluation.setEngineRejectedAt(first);
        when(evaluationRepository.findByDeliveryId(attemptId)).thenReturn(Optional.of(evaluation));
        when(evaluationRepository.lockById(evaluation.getId())).thenReturn(Optional.of(evaluation));

        assertThat(evaluationService.rejectLateDelivery(attemptId)).isFalse();

        assertThat(evaluation.getEngineRejectedAt()).isEqualTo(first);
        assertThat(evaluation.getStatus()).isEqualTo(EvaluationStatus.PENDING);
    }

    @ParameterizedTest(name = "[{index}] {0} pasa a {1}")
    @CsvSource({"PENDING,EXPIRED", "FINAL,FINAL"})
    @DisplayName("HU107-CA1 · HU102: el rechazo tardio marca engine_rejected_at; solo una entrega pendiente vence")
    void rejectLateDelivery_marksTheInstantAndOnlyExpiresAPendingDelivery(final String before, final String after) {
        final UUID attemptId = UUID.randomUUID();
        final EvaluationEntity evaluation = delivered(attemptId, before);
        when(evaluationRepository.findByDeliveryId(attemptId)).thenReturn(Optional.of(evaluation));
        when(evaluationRepository.lockById(evaluation.getId())).thenReturn(Optional.of(evaluation));

        assertThat(evaluationService.rejectLateDelivery(attemptId)).isTrue();

        assertThat(evaluation.getEngineRejectedAt()).isEqualTo(NOW);
        assertThat(evaluation.getStatus()).isEqualTo(after);
    }

    @ParameterizedTest(name = "[{index}] respuestas=''{0}''")
    @NullSource
    @ValueSource(strings = {"", "   ", "[]", " [ ] "})
    @DisplayName("HU107-CA1 · HU16 / CI-40: un borrador sin respuestas guardadas cierra NO_ANSWERS y no se corrige")
    void dispatch_withADraftWithoutSavedAnswers_closesAsNoAnswers(final String answers) {
        final UUID deliveryId = UUID.randomUUID();
        final UUID contentId = UUID.randomUUID();
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, contentId, "prof-1", Instant.now());
        content.setCorrection(CorrectionMode.IMMEDIATE);
        stubClosure(deliveryId, content, answers);

        evaluationService.dispatch(buildRequest(deliveryId, contentId));

        final EvaluationEntity saved = savedEvaluation();
        assertThat(saved.getStatus()).isEqualTo(EvaluationStatus.NO_ANSWERS);
        assertThat(saved.getGrade()).isNull();
        verify(gradingService, never()).grade(any(), any(), any(), any());
        verify(correctionEventWriter, never()).write(any());
    }

}
