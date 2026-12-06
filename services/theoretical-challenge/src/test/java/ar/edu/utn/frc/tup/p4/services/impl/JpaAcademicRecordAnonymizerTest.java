package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.configs.RetentionSettings;
import ar.edu.utn.frc.tup.p4.dtos.anonymization.AnonymizationRunPageResponse;
import ar.edu.utn.frc.tup.p4.dtos.anonymization.AnonymizationRunResponse;
import ar.edu.utn.frc.tup.p4.entities.AnonymizationRunEntity;
import ar.edu.utn.frc.tup.p4.repositories.AnonymizationRunRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradeAppealRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * HU19 - El servicio de anonimizacion sin Spring ni base: que valida antes de cambiar, que el lote es
 * todo o nada, que cada alumno recibe su propio codigo (D11), que el registro y las metricas solo
 * llevan conteos (D12) y que el plazo sale de la property (D13).
 */
class JpaAcademicRecordAnonymizerTest {

    private static final Instant NOW = Instant.parse("2031-03-01T03:00:00Z");
    private static final String ADMIN = "admin-1";
    private static final int YEARS = 5;
    private static final int MAX_BATCH = 3;

    private DraftAttemptRepository drafts;
    private GradeAppealRepository appeals;
    private EvaluationRepository evaluations;
    private AnonymizationRunRepository runs;
    private SimpleMeterRegistry registry;
    private JpaAcademicRecordAnonymizer anonymizer;

    @BeforeEach
    void setUp() {
        drafts = mock(DraftAttemptRepository.class);
        appeals = mock(GradeAppealRepository.class);
        runs = mock(AnonymizationRunRepository.class);
        registry = new SimpleMeterRegistry();
        evaluations = mock(EvaluationRepository.class);
        anonymizer = new JpaAcademicRecordAnonymizer(drafts, appeals, evaluations, runs,
                new RetentionSettings(YEARS, MAX_BATCH), Clock.fixed(NOW, ZoneOffset.UTC), registry);
        when(evaluations.studentsStillPresent(eq(TestOrganizations.PRIMARY), anyCollection())).thenReturn(List.of());
        when(drafts.lastDraftActivityOf(eq(TestOrganizations.PRIMARY), anyCollection())).thenReturn(new ArrayList<>());
        when(drafts.lastClosureActivityOf(eq(TestOrganizations.PRIMARY), anyCollection())).thenReturn(new ArrayList<>());
        when(drafts.withOpenAttempt(eq(TestOrganizations.PRIMARY), anyCollection(), any(), any())).thenReturn(List.of());
        when(drafts.stillPresent(eq(TestOrganizations.PRIMARY), anyCollection())).thenReturn(List.of());
        when(appeals.stillPresent(eq(TestOrganizations.PRIMARY), anyCollection())).thenReturn(List.of());
        when(runs.save(any(AnonymizationRunEntity.class))).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    @DisplayName("HU19 - el reemplazo recibe el mismo instante y el mismo corte con los que se valido el lote")
    void theReplacementReceivesTheValidationInstantAndCutoff() {
        anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of("ana"));

        verify(drafts).replaceStudentId(eq(TestOrganizations.PRIMARY), eq("ana"), anyString(), eq(NOW), eq(Instant.parse("2026-03-01T03:00:00Z")));
    }

    @Test
    @DisplayName("HU19 - si al final un alumno sigue con su id original, el lote da 409 y no se registra la ejecucion")
    void aStudentStillPresentAfterTheReplacementRejectsTheBatch() {
        when(drafts.replaceStudentId(eq(TestOrganizations.PRIMARY), eq("ana"), anyString(), any(), any())).thenReturn(2);
        when(drafts.stillPresent(eq(TestOrganizations.PRIMARY), anyCollection())).thenReturn(List.of("bruno"));

        assertThatThrownBy(() -> anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of("ana", "bruno")))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(ex.getReason()).isEqualTo("student_ids: anonymization.activity_during_run; blocked: 1");
                    assertThat(ex.getReason()).doesNotContain("bruno").doesNotContain("ana");
                });

        verify(runs, never()).save(any());
        assertThat(registry.counter(JpaAcademicRecordAnonymizer.RUNS_METRIC, JpaAcademicRecordAnonymizer.OUTCOME_TAG,
                JpaAcademicRecordAnonymizer.OUTCOME_REJECTED).count()).isEqualTo(1.0);
        assertThat(registry.counter(JpaAcademicRecordAnonymizer.STUDENTS_METRIC).count()).isZero();
    }

    @Test
    @DisplayName("HU19 - la verificacion final corre despues de todos los reemplazos y con todos los alumnos del lote")
    void theFinalCheckRunsAfterEveryReplacement() {
        anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of("ana", "bruno"));

        final InOrder order = inOrder(drafts);
        order.verify(drafts, times(2)).replaceStudentId(eq(TestOrganizations.PRIMARY), anyString(), anyString(), any(), any());
        order.verify(drafts).stillPresent(TestOrganizations.PRIMARY, Set.of("ana", "bruno"));
    }

    @Test
    @DisplayName("HU19-CA3 / HU122 - las apelaciones del alumno reciben el mismo codigo que sus intentos")
    void theAppealsGetTheSameCodeAsTheAttempts() {
        when(drafts.replaceStudentId(eq(TestOrganizations.PRIMARY), eq("ana"), anyString(), any(), any())).thenReturn(2);
        when(appeals.replaceStudentId(eq(TestOrganizations.PRIMARY), eq("ana"), anyString())).thenReturn(1);

        anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of("ana"));

        final ArgumentCaptor<String> draftCode = ArgumentCaptor.forClass(String.class);
        final ArgumentCaptor<String> appealCode = ArgumentCaptor.forClass(String.class);
        verify(drafts).replaceStudentId(eq(TestOrganizations.PRIMARY), eq("ana"), draftCode.capture(), any(), any());
        verify(appeals).replaceStudentId(eq(TestOrganizations.PRIMARY), eq("ana"), appealCode.capture());
        assertThat(appealCode.getValue()).isEqualTo(draftCode.getValue());
    }

    @Test
    @DisplayName("HU19-CA3 / D22 - las entregas del alumno reciben el mismo codigo que sus intentos")
    void theEvaluationsGetTheSameCodeAsTheAttemptsD22() {
        when(drafts.replaceStudentId(eq(TestOrganizations.PRIMARY), eq("ana"), anyString(), any(), any())).thenReturn(1);

        anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of("ana"));

        final ArgumentCaptor<String> draftCode = ArgumentCaptor.forClass(String.class);
        final ArgumentCaptor<String> evaluationCode = ArgumentCaptor.forClass(String.class);
        final InOrder order = inOrder(drafts, evaluations);
        order.verify(drafts).replaceStudentId(eq(TestOrganizations.PRIMARY), eq("ana"), draftCode.capture(), any(), any());
        order.verify(evaluations).replaceStudentId(eq(TestOrganizations.PRIMARY), eq("ana"), evaluationCode.capture());
        assertThat(evaluationCode.getValue()).isEqualTo(draftCode.getValue());
    }

    @Test
    @DisplayName("HU19-CA3 / D22 - si un alumno sigue con su id original en una entrega, el lote da 409")
    void aStudentStillPresentInAnEvaluationRejectsTheBatchD22() {
        when(drafts.replaceStudentId(eq(TestOrganizations.PRIMARY), eq("ana"), anyString(), any(), any())).thenReturn(1);
        when(evaluations.studentsStillPresent(eq(TestOrganizations.PRIMARY), anyCollection())).thenReturn(List.of("ana"));

        assertThatThrownBy(() -> anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of("ana")))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        verify(runs, never()).save(any());
    }

    @Test
    @DisplayName("HU19-CA3 / HU122 - si un alumno sigue con su id original en una apelacion, el lote da 409")
    void aStudentStillPresentInAnAppealRejectsTheBatch() {
        when(drafts.replaceStudentId(eq(TestOrganizations.PRIMARY), eq("ana"), anyString(), any(), any())).thenReturn(1);
        when(appeals.stillPresent(eq(TestOrganizations.PRIMARY), anyCollection())).thenReturn(List.of("ana"));

        assertThatThrownBy(() -> anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of("ana")))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(ex.getReason()).isEqualTo("student_ids: anonymization.activity_during_run; blocked: 1");
                });

        verify(runs, never()).save(any());
    }

    @Test
    @DisplayName("D11 - cada alumno recibe un codigo distinto, y el resumen cuenta alumnos e intentos")
    void eachStudentGetsItsOwnCodeAndTheSummaryCountsThem() {
        when(drafts.replaceStudentId(eq(TestOrganizations.PRIMARY), eq("ana"), anyString(), any(), any())).thenReturn(3);
        when(drafts.replaceStudentId(eq(TestOrganizations.PRIMARY), eq("bruno"), anyString(), any(), any())).thenReturn(1);

        final AnonymizationRunResponse summary = anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of("ana", "bruno"));

        final ArgumentCaptor<String> codes = ArgumentCaptor.forClass(String.class);
        verify(drafts, times(2)).replaceStudentId(eq(TestOrganizations.PRIMARY), anyString(), codes.capture(), any(), any());
        assertThat(codes.getAllValues()).doesNotHaveDuplicates();
        assertThat(codes.getAllValues()).allSatisfy(code -> assertThat(UUID.fromString(code).version()).isEqualTo(4));
        assertThat(summary.requestedStudents()).isEqualTo(2);
        assertThat(summary.anonymizedStudents()).isEqualTo(2);
        assertThat(summary.anonymizedAttempts()).isEqualTo(4);
        assertThat(summary.executedBy()).isEqualTo(ADMIN);
        assertThat(summary.executedAt()).isEqualTo(NOW);
        assertThat(summary.retentionYears()).isEqualTo(YEARS);
    }

    @Test
    @DisplayName("HU19 - un id repetido en el lote cuenta una sola vez y se reemplaza una sola vez")
    void aRepeatedIdCountsOnce() {
        when(drafts.replaceStudentId(eq(TestOrganizations.PRIMARY), eq("ana"), anyString(), any(), any())).thenReturn(2);

        final AnonymizationRunResponse summary = anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of("ana", "ana", "ana"));

        verify(drafts, times(1)).replaceStudentId(eq(TestOrganizations.PRIMARY), eq("ana"), anyString(), any(), any());
        assertThat(summary.requestedStudents()).isEqualTo(1);
        assertThat(summary.anonymizedStudents()).isEqualTo(1);
    }

    @Test
    @DisplayName("HU19 - un alumno sin intentos suma como pedido pero no como anonimizado")
    void aStudentWithoutAttemptsIsRequestedButNotAnonymized() {
        when(drafts.replaceStudentId(eq(TestOrganizations.PRIMARY), anyString(), anyString(), any(), any())).thenReturn(0);

        final AnonymizationRunResponse summary = anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of("nadie"));

        assertThat(summary.requestedStudents()).isEqualTo(1);
        assertThat(summary.anonymizedStudents()).isZero();
        assertThat(summary.anonymizedAttempts()).isZero();
    }

    @Test
    @DisplayName("D13 - un alumno con actividad dentro del plazo rechaza el lote con 409 y no se reemplaza a nadie")
    void aRecentActivityRejectsTheWholeBatchWithoutChanges() {
        when(drafts.lastDraftActivityOf(eq(TestOrganizations.PRIMARY), anyCollection())).thenReturn(new ArrayList<>(List.of(
                new DraftAttemptRepository.StudentActivity("reciente", NOW.minusSeconds(60)))));

        assertThatThrownBy(() -> anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of("vieja", "reciente")))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(ex.getReason())
                            .isEqualTo("student_ids: anonymization.retention_not_met; blocked: 1; open_attempts: 0; "
                                    + "recent_activity: 1");
                });

        verify(drafts, never()).replaceStudentId(eq(TestOrganizations.PRIMARY), anyString(), anyString(), any(), any());
        verify(runs, never()).save(any());
    }

    @Test
    @DisplayName("D13 - el ultimo cierre de una entrega tambien es actividad: bloquea aunque el borrador sea viejo")
    void aRecentClosureAlsoCountsAsActivity() {
        final Instant old = NOW.atOffset(ZoneOffset.UTC).minusYears(YEARS + 1).toInstant();
        when(drafts.lastDraftActivityOf(eq(TestOrganizations.PRIMARY), anyCollection())).thenReturn(new ArrayList<>(List.of(
                new DraftAttemptRepository.StudentActivity("ana", old))));
        when(drafts.lastClosureActivityOf(eq(TestOrganizations.PRIMARY), anyCollection())).thenReturn(List.of(
                new DraftAttemptRepository.StudentActivity("ana", NOW.minusSeconds(3600))));

        assertThatThrownBy(() -> anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of("ana")))
                .isInstanceOf(ResponseStatusException.class);
        verify(drafts, never()).replaceStudentId(eq(TestOrganizations.PRIMARY), anyString(), anyString(), any(), any());
    }

    @Test
    @DisplayName("D13 - un intento en curso rechaza el lote y el motivo se cuenta aparte")
    void anOpenAttemptRejectsTheBatch() {
        when(drafts.withOpenAttempt(eq(TestOrganizations.PRIMARY), anyCollection(), any(), any())).thenReturn(List.of("abierto"));

        assertThatThrownBy(() -> anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of("abierto")))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> assertThat(ex.getReason())
                        .contains("open_attempts: 1").contains("recent_activity: 0"));
    }

    @Test
    @DisplayName("D13 - el corte que recibe la consulta de intentos abiertos es el del plazo de la property")
    void theOpenAttemptQueryReceivesTheConfiguredCutoff() {
        anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of("ana"));

        verify(drafts).withOpenAttempt(eq(TestOrganizations.PRIMARY), anyCollection(), eq(NOW),
                eq(Instant.parse("2026-03-01T03:00:00Z")));
    }

    @Test
    @DisplayName("D12 - el 409 no nombra a ningun alumno del lote")
    void theConflictMessageNamesNoStudent() {
        when(drafts.withOpenAttempt(eq(TestOrganizations.PRIMARY), anyCollection(), any(), any())).thenReturn(List.of("secreto-123"));

        assertThatThrownBy(() -> anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of("secreto-123")))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getReason()).doesNotContain("secreto-123"));
    }

    @Test
    @DisplayName("HU19 - un lote mas grande que el tope da 400 antes de consultar la base")
    void aBatchLargerThanTheLimitIsRejectedBeforeQuerying() {
        assertThatThrownBy(() -> anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of("a", "b", "c", "d")))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(ex.getReason()).isEqualTo("student_ids: anonymization.batch_too_large; max: 3");
                });

        verify(drafts, never()).lastDraftActivityOf(eq(TestOrganizations.PRIMARY), anyCollection());
        verify(drafts, never()).replaceStudentId(eq(TestOrganizations.PRIMARY), anyString(), anyString(), any(), any());
    }

    @Test
    @DisplayName("HU19 - el tope se mide sobre alumnos distintos: repetidos no lo superan")
    void theLimitCountsDistinctStudents() {
        anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of("a", "a", "b", "b", "c", "c"));

        verify(drafts, times(MAX_BATCH)).replaceStudentId(eq(TestOrganizations.PRIMARY), anyString(), anyString(), any(), any());
    }

    @Test
    @DisplayName("D12 - la ejecucion queda registrada con el ADMIN, el plazo y los conteos")
    void theRunIsRecordedWithCountsOnly() {
        when(drafts.replaceStudentId(eq(TestOrganizations.PRIMARY), eq("ana"), anyString(), any(), any())).thenReturn(2);

        anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of("ana", "nadie"));

        final ArgumentCaptor<AnonymizationRunEntity> saved = ArgumentCaptor.forClass(AnonymizationRunEntity.class);
        verify(runs).save(saved.capture());
        final AnonymizationRunEntity run = saved.getValue();
        assertThat(run.getExecutedBy()).isEqualTo(ADMIN);
        assertThat(run.getExecutedAt()).isEqualTo(NOW);
        assertThat(run.getRetentionYears()).isEqualTo(YEARS);
        assertThat(run.getRequestedStudents()).isEqualTo(2);
        assertThat(run.getAnonymizedStudents()).isEqualTo(1);
        assertThat(run.getAnonymizedAttempts()).isEqualTo(2);
    }

    @Test
    @DisplayName("HU19 - las metricas cuentan ejecuciones completas y rechazadas, alumnos e intentos, sin ids")
    void theMetricsCountRunsStudentsAndAttempts() {
        when(drafts.replaceStudentId(eq(TestOrganizations.PRIMARY), eq("ana"), anyString(), any(), any())).thenReturn(3);
        anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of("ana"));
        when(drafts.withOpenAttempt(eq(TestOrganizations.PRIMARY), anyCollection(), any(), any())).thenReturn(List.of("ana"));
        assertThatThrownBy(() -> anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of("ana"))).isInstanceOf(ResponseStatusException.class);

        assertThat(registry.counter(JpaAcademicRecordAnonymizer.RUNS_METRIC, JpaAcademicRecordAnonymizer.OUTCOME_TAG,
                JpaAcademicRecordAnonymizer.OUTCOME_COMPLETED).count()).isEqualTo(1.0);
        assertThat(registry.counter(JpaAcademicRecordAnonymizer.RUNS_METRIC, JpaAcademicRecordAnonymizer.OUTCOME_TAG,
                JpaAcademicRecordAnonymizer.OUTCOME_REJECTED).count()).isEqualTo(1.0);
        assertThat(registry.counter(JpaAcademicRecordAnonymizer.STUDENTS_METRIC).count()).isEqualTo(1.0);
        assertThat(registry.counter(JpaAcademicRecordAnonymizer.ATTEMPTS_METRIC).count()).isEqualTo(3.0);
        assertThat(registry.getMeters()).allSatisfy(meter -> assertThat(meter.getId().getTags())
                .noneMatch(tag -> tag.getValue().contains("ana")));
    }

    @Test
    @DisplayName("HU19 (extra) - el historial se pide de la ejecucion mas nueva a la mas vieja, con desempate por id")
    void theHistoryIsNewestFirst() {
        final ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        when(runs.findByOrganizationIdAndDeletedAtIsNull(eq(TestOrganizations.PRIMARY), pageable.capture())).thenReturn(Page.empty());

        final AnonymizationRunPageResponse page = anonymizer.history(TestOrganizations.PRIMARY, 2, 10);

        assertThat(pageable.getValue().getPageNumber()).isEqualTo(2);
        assertThat(pageable.getValue().getPageSize()).isEqualTo(10);
        assertThat(pageable.getValue().getSort())
                .isEqualTo(Sort.by(Sort.Order.desc("executedAt"), Sort.Order.desc("id")));
        assertThat(page.page()).isEqualTo(2);
        assertThat(page.size()).isEqualTo(10);
        assertThat(page.items()).isEmpty();
    }

    @Test
    @DisplayName("HU19 (extra) - el historial devuelve cada ejecucion con sus conteos y los totales")
    void theHistoryMapsEachRun() {
        final AnonymizationRunEntity run = new AnonymizationRunEntity(UUID.randomUUID(), TestOrganizations.PRIMARY, ADMIN, NOW, YEARS,
                new AnonymizationRunEntity.Counts(4, 3, 9));
        when(runs.findByOrganizationIdAndDeletedAtIsNull(eq(TestOrganizations.PRIMARY), any())).thenReturn(new PageImpl<>(List.of(run), PageRequest.of(0, 20), 1));

        final AnonymizationRunPageResponse page = anonymizer.history(TestOrganizations.PRIMARY, 0, 20);

        assertThat(page.totalElements()).isEqualTo(1);
        assertThat(page.totalPages()).isEqualTo(1);
        assertThat(page.items()).singleElement().satisfies(item -> {
            assertThat(item.runId()).isEqualTo(run.getId());
            assertThat(item.requestedStudents()).isEqualTo(4);
            assertThat(item.anonymizedStudents()).isEqualTo(3);
            assertThat(item.anonymizedAttempts()).isEqualTo(9);
        });
    }

    @ParameterizedTest
    @CsvSource({"-1, 20", "0, 0", "0, 101"})
    @DisplayName("HU19 (extra) - una pagina negativa o un tamano fuera de 1..100 da 400")
    void anInvalidPageIsRejected(final int page, final int size) {
        assertThatThrownBy(() -> anonymizer.history(TestOrganizations.PRIMARY, page, size))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        verify(runs, never()).findByOrganizationIdAndDeletedAtIsNull(eq(TestOrganizations.PRIMARY), any());
    }

    @Test
    @DisplayName("D13 - las dos fuentes de actividad reciben exactamente los alumnos del lote, sin repetidos")
    @SuppressWarnings("unchecked")
    void bothActivitySourcesReceiveTheDistinctBatch() {
        final ArgumentCaptor<Collection<String>> asked = ArgumentCaptor.forClass(Collection.class);
        when(drafts.lastDraftActivityOf(eq(TestOrganizations.PRIMARY), asked.capture())).thenReturn(new ArrayList<>());

        anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of("ana", "bruno", "ana"));

        assertThat(Set.copyOf(asked.getValue())).containsExactlyInAnyOrder("ana", "bruno");
        assertThat(asked.getValue()).hasSize(2);
    }
}

