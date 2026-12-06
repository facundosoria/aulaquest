package ar.edu.utn.frc.tup.p4.services;

import java.time.Instant;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import java.time.Clock;
import java.util.Optional;
import ar.edu.utn.frc.tup.p4.configs.BulkCorrectionSettings;
import ar.edu.utn.frc.tup.p4.dtos.corrections.BulkRectifyRequest;
import ar.edu.utn.frc.tup.p4.exceptions.FieldRuleViolationException;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.BulkItemError;
import ar.edu.utn.frc.tup.p4.models.BulkRectifyMode;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository.BulkTarget;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.TransactionSystemException;
import static org.mockito.Mockito.doNothing;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;

/** HU56 / CI-75: las causas por respuesta no pierden identidad ni eliminan resultados parciales. */
class BulkRectificationServiceTest {

    @ParameterizedTest
    @CsvSource({"FULL_SCORE,20.00,30.00,30.00,true", "FULL_SCORE,30.00,20.00,20.00,true",
            "POINTS,20.00,30.00,25.00,true", "POINTS,30.00,20.00,25.00,false"})
    @DisplayName("COR-01 / HU56: FULL_SCORE usa el maximo sincronizado y POINTS valida el maximo vigente")
    void bulkScoresUseTheMaximumAfterSynchronization(final BulkRectifyMode mode, final BigDecimal oldMaximum,
                                                      final BigDecimal newMaximum, final BigDecimal expected,
                                                      final boolean valid) {
        final var corrections = mock(ManualCorrectionRepository.class);
        final var evaluations = mock(EvaluationRepository.class);
        final var details = mock(EvaluationItemRepository.class);
        final var recalculations = mock(RecalculationProcessor.class);
        final var audit = mock(ManualCorrectionService.class);
        final var transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());
        final var access = mock(ContentAccessGuard.class);
        final var content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), "profesor", Instant.now());
        when(access.content(content.getId())).thenReturn(content);
        final UUID evaluationId = UUID.randomUUID();
        final var evaluation = EvaluationEntity.builder().id(evaluationId).status(EvaluationStatus.PENDING).build();
        final var item = new EvaluationItemEntity(evaluationId, 1L, oldMaximum, BigDecimal.TEN);
        final var pending = new EvaluationItemEntity(evaluationId, 2L, new BigDecimal("70.00"), null);
        when(evaluations.lockById(evaluationId)).thenReturn(Optional.of(evaluation));
        when(details.findByEvaluationId(evaluationId)).thenReturn(List.of(item, pending));
        doAnswer(call -> {
            item.applyRecalculatedScore(newMaximum, item.getPointsObtained());
            return null;
        }).when(recalculations).synchronize(evaluation);
        final var grading = new ManualGradingService(evaluations, details, mock(CorrectionEventWriter.class),
                Clock.systemUTC(), new GradeConsolidator(), mock(GradeRevisionService.class), recalculations,
                mock(IntegrityAnnulmentLiftService.class));
        final var target = new BulkTarget(UUID.randomUUID(), evaluationId, 1L, oldMaximum, BigDecimal.TEN);
        when(corrections.findBulkTargets(eq(TestOrganizations.PRIMARY), anyList(), any(), any(), anyString(), anyList()))
                .thenReturn(List.of(target));
        final var service = new BulkRectificationService(corrections, grading, audit,
                new BulkCorrectionSettings(100), transactions, access);

        final var result = service.bulkRectify(TestOrganizations.PRIMARY, "profesor", new BulkRectifyRequest(
                content.getId(), 1L, List.of(target.correctionId()), mode,
                mode == BulkRectifyMode.POINTS ? expected : null, "Revisar ponderacion"));

        if (valid) {
            assertThat(result.updated()).isOne();
            assertThat(item.getPointsObtained()).isEqualByComparingTo(expected);
            verify(audit).recordDecision("profesor", target.correctionId(), evaluation, new BigDecimal("10.00"),
                    expected, "Revisar ponderacion");
        } else {
            assertThat(result.failed()).isOne();
            assertThat(result.results()).singleElement()
                    .satisfies(row -> assertThat(row.error()).isEqualTo(BulkItemError.INVALID_POINTS));
            assertThat(item.getPointsObtained()).isEqualByComparingTo(BigDecimal.TEN);
            verifyNoInteractions(audit);
        }
    }


    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("INF-03 / HU56: A confirma, B falla en base o commit, C confirma y el lote devuelve las tres respuestas")
    void technicalFailuresDoNotDiscardOtherResults(final boolean failCommit) {
        final var corrections = mock(ManualCorrectionRepository.class);
        final var grading = mock(ManualGradingService.class);
        final var audit = mock(ManualCorrectionService.class);
        final var transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());
        final var access = mock(ContentAccessGuard.class);
        final var content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), "profesor", Instant.now());
        when(access.content(content.getId())).thenReturn(content);
        final var service = new BulkRectificationService(corrections, grading, audit,
                new BulkCorrectionSettings(100), transactions, access);
        final List<BulkTarget> targets = IntStream.range(0, 3).mapToObj(i ->
                new BulkTarget(UUID.randomUUID(), UUID.randomUUID(), (long) i + 1, BigDecimal.TEN, BigDecimal.ONE)).toList();
        when(corrections.findBulkTargets(eq(TestOrganizations.PRIMARY), anyList(), any(), any(), anyString(), anyList()))
                .thenReturn(targets);
        when(grading.updateScore(any(), any(), any(), any(), any()))
                .thenReturn(new ManualGradingService.ManualCorrectionUpdate(null, BigDecimal.ONE, true, BigDecimal.TEN));
        if (failCommit) {
            doNothing().doThrow(new TransactionSystemException("commit fallido")).doNothing()
                    .when(transactions).commit(any());
        } else {
            when(grading.updateScore(eq(targets.get(1).evaluationId()), any(), any(), any(), any()))
                    .thenThrow(new DataAccessResourceFailureException("base no disponible"));
        }
        final var response = service.bulkRectify(TestOrganizations.PRIMARY, "profesor", new BulkRectifyRequest(content.getId(), 1L,
                targets.stream().map(BulkTarget::correctionId).toList(), BulkRectifyMode.POINTS, BigDecimal.TEN, "Revision docente"));
        assertThat(response.updated()).isEqualTo(2);
        assertThat(response.failed()).isOne();
        assertThat(response.results()).filteredOn(row -> row.correctionId().equals(targets.get(1).correctionId()))
                .singleElement().satisfies(row -> assertThat(row.error()).isEqualTo(BulkItemError.TECHNICAL_FAILURE));
    }

    @Test
    @DisplayName("INF-03 (revision PR #187): un bloqueo optimista perdido se informa como conflicto, no como falla tecnica")
    void anOptimisticLockFailureIsAConflict() {
        final var corrections = mock(ManualCorrectionRepository.class);
        final var grading = mock(ManualGradingService.class);
        final var transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());
        final var access = mock(ContentAccessGuard.class);
        final var content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), "profesor", Instant.now());
        when(access.content(content.getId())).thenReturn(content);
        final var service = new BulkRectificationService(corrections, grading, mock(ManualCorrectionService.class),
                new BulkCorrectionSettings(100), transactions, access);
        final BulkTarget target = new BulkTarget(UUID.randomUUID(), UUID.randomUUID(), 1L, BigDecimal.TEN, BigDecimal.ONE);
        when(corrections.findBulkTargets(eq(TestOrganizations.PRIMARY), anyList(), any(), any(), anyString(), anyList()))
                .thenReturn(List.of(target));
        when(grading.updateScore(any(), any(), any(), any(), any()))
                .thenThrow(new org.springframework.orm.ObjectOptimisticLockingFailureException("correccion", target.correctionId()));

        final var response = service.bulkRectify(TestOrganizations.PRIMARY, "profesor", new BulkRectifyRequest(content.getId(), 1L,
                List.of(target.correctionId()), BulkRectifyMode.POINTS, BigDecimal.TEN, "Revision docente"));

        assertThat(response.results()).singleElement()
                .satisfies(row -> assertThat(row.error()).isEqualTo(BulkItemError.THEORY_CORRECTION_STATE_CONFLICT));
    }

    @Test
    @DisplayName("HU56 / etapa 2: un lote distingue plazo, conflicto y validacion sin perder las respuestas sin cambios")
    void causesAreKeptAlongsidePartialResults() {
        final var corrections = mock(ManualCorrectionRepository.class);
        final var grading = mock(ManualGradingService.class);
        final var audit = mock(ManualCorrectionService.class);
        final var transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());
        final var access = mock(ContentAccessGuard.class);
        when(access.content(any())).thenReturn(new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(),
                "profesor", Instant.now()));
        final var service = new BulkRectificationService(corrections, grading, audit,
                new BulkCorrectionSettings(100), transactions, access);
        final List<BulkTarget> targets = IntStream.range(0, 5).mapToObj(i ->
                new BulkTarget(UUID.randomUUID(), UUID.randomUUID(), (long) i + 1,
                        new BigDecimal("20.00"), BigDecimal.ONE)).toList();
        when(corrections.findBulkTargets(eq(TestOrganizations.PRIMARY), anyList(), any(), any(), anyString(), anyList()))
                .thenReturn(targets);
        final String reason = "Revisar el desarrollo";
        when(grading.updateScore(eq(targets.get(0).evaluationId()), any(), any(), eq(reason), eq("profesor")))
                .thenThrow(new TheoryException(TheoryErrorCode.THEORY_CORRECTION_DEADLINE_PASSED,
                        ManualGradingService.CORRECTION_EXPIRED));
        when(grading.updateScore(eq(targets.get(1).evaluationId()), any(), any(), eq(reason), eq("profesor")))
                .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT, ManualGradingService.CORRECTION_EXPIRED));
        when(grading.updateScore(eq(targets.get(2).evaluationId()), any(), any(), eq(reason), eq("profesor")))
                .thenThrow(new FieldRuleViolationException(HttpStatus.BAD_REQUEST, "points", "correction.points.invalid"));
        when(grading.updateScore(eq(targets.get(3).evaluationId()), any(), any(), eq(reason), eq("profesor")))
                .thenThrow(new ResponseStatusException(HttpStatus.BAD_REQUEST, "otro dato rechazado"));
        when(grading.updateScore(eq(targets.get(4).evaluationId()), any(), any(), eq(reason), eq("profesor")))
                .thenReturn(new ManualGradingService.ManualCorrectionUpdate(null, BigDecimal.ONE, false, BigDecimal.TEN));

        final var response = service.bulkRectify(TestOrganizations.PRIMARY, "profesor", new BulkRectifyRequest(UUID.randomUUID(), 1L,
                targets.stream().map(BulkTarget::correctionId).toList(), BulkRectifyMode.POINTS, BigDecimal.TEN, reason));
        final Map<UUID, BulkItemError> errors = response.results().stream().filter(item -> item.error() != null)
                .collect(Collectors.toMap(item -> item.correctionId(), item -> item.error()));

        assertThat(response.total()).isEqualTo(5);
        assertThat(response.failed()).isEqualTo(4);
        assertThat(response.unchanged()).isEqualTo(1);
        assertThat(response.updated()).isZero();
        assertThat(errors).containsEntry(targets.get(0).correctionId(), BulkItemError.EXPIRED)
                .containsEntry(targets.get(1).correctionId(), BulkItemError.THEORY_CORRECTION_STATE_CONFLICT)
                .containsEntry(targets.get(2).correctionId(), BulkItemError.INVALID_POINTS)
                .containsEntry(targets.get(3).correctionId(), BulkItemError.THEORY_CORRECTION_INVALID_REQUEST);
        verifyNoInteractions(audit);
    }
}
