package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.CohortSummarySettings;
import ar.edu.utn.frc.tup.p4.dtos.courses.CohortSummaryResponse;
import ar.edu.utn.frc.tup.p4.models.AppealStatus;
import ar.edu.utn.frc.tup.p4.models.CohortSummaryStatus;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradeAppealRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository.PendingSummary;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Issue #169 - Las reglas de calculo del resumen de Teoricos por cohorte, sobre los conteos que devuelve la base.
 * Las consultas en si se prueban contra H2 en {@code CohortSummaryIntegrationTest} y contra PostgreSQL en
 * {@code CohortSummaryPostgresTest}.
 */
class CohortSummaryServiceTest {

    private static final Instant NOW = Instant.parse("2026-10-29T15:00:00Z");
    private static final Duration WINDOW = Duration.ofHours(48);
    private static final UUID COHORT = UUID.fromString("7f3c1f0e-8a52-4d0b-9a6e-2f1c5b7d9e10");
    private static final UUID ORGANIZATION = TestOrganizations.PRIMARY;
    private static final String USER = "a0000169-0000-4000-8000-000000000001";
    private static final Instant OLDEST = Instant.parse("2026-10-20T13:10:00Z");

    private final CourseBankGuard access = mock(CourseBankGuard.class);
    private final ContentRepository contents = mock(ContentRepository.class);
    private final ManualCorrectionRepository corrections = mock(ManualCorrectionRepository.class);
    private final GradeAppealRepository appeals = mock(GradeAppealRepository.class);
    private final CohortSummaryService service = new CohortSummaryService(access, contents, corrections, appeals,
            new CohortSummarySettings(WINDOW), Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    @DisplayName("#169: con pendientes y alguna con plazo, publica los conteos, la entrega mas vieja y las apelaciones")
    void publishesTheCountsOfTheCohort() {
        withTheory(new PendingSummary(14, 3, 9, OLDEST), 2);

        final CohortSummaryResponse summary = summarize();

        assertThat(summary.status()).isEqualTo(CohortSummaryStatus.OK);
        assertThat(summary.generatedAt()).isEqualTo(NOW);
        assertThat(summary.courseCohortId()).isEqualTo(COHORT);
        assertThat(summary.pendingAnswers().total()).isEqualTo(14);
        assertThat(summary.pendingAnswers().dueSoon()).isEqualTo(3);
        assertThat(summary.pendingAnswers().oldestSubmittedAt()).isEqualTo(OLDEST);
        assertThat(summary.openAppeals()).isEqualTo(2);
    }

    @Test
    @DisplayName("#169 due_soon: sin pendientes es 0 y oldest_submitted_at es null")
    void withoutPendingDueSoonIsZero() {
        withTheory(new PendingSummary(0, 0, 0, null), 0);

        final CohortSummaryResponse summary = summarize();

        assertThat(summary.status()).isEqualTo(CohortSummaryStatus.OK);
        assertThat(summary.pendingAnswers().total()).isZero();
        assertThat(summary.pendingAnswers().dueSoon()).isZero();
        assertThat(summary.pendingAnswers().oldestSubmittedAt()).isNull();
        assertThat(summary.openAppeals()).isZero();
    }

    @Test
    @DisplayName("#169 due_soon: con pendientes y ninguna con plazo es null")
    void withPendingAndNoDeadlineDueSoonIsNull() {
        withTheory(new PendingSummary(4, 0, 0, OLDEST), 0);

        assertThat(summarize().pendingAnswers().dueSoon()).isNull();
    }

    @Test
    @DisplayName("#169 due_soon: con pendientes y alguna con plazo es el conteo, que puede ser 0")
    void withADeadlineDueSoonIsTheCountEvenIfZero() {
        withTheory(new PendingSummary(4, 0, 1, OLDEST), 0);

        assertThat(summarize().pendingAnswers().dueSoon()).isZero();
    }

    @Test
    @DisplayName("#169 NO_DATA: sin contenidos ni entregas teoricas, los conteos y la fecha van en null")
    void withoutTheoryItIsNoData() {
        when(contents.hasTheoryInCohort(ORGANIZATION, COHORT)).thenReturn(false);

        final CohortSummaryResponse summary = summarize();

        assertThat(summary.status()).isEqualTo(CohortSummaryStatus.NO_DATA);
        assertThat(summary.generatedAt()).isEqualTo(NOW);
        assertThat(summary.courseCohortId()).isEqualTo(COHORT);
        assertThat(summary.pendingAnswers().total()).isNull();
        assertThat(summary.pendingAnswers().dueSoon()).isNull();
        assertThat(summary.pendingAnswers().oldestSubmittedAt()).isNull();
        assertThat(summary.openAppeals()).isNull();
        verifyNoInteractions(corrections, appeals);
    }

    @Test
    @DisplayName("#169: la ventana de due_soon es la configurada, contada desde ahora, y la organizacion es la de quien llama")
    void queriesTheConfiguredWindowOfTheCallerOrganization() {
        withTheory(new PendingSummary(0, 0, 0, null), 0);

        summarize();

        verify(corrections).summarizePendingInCourse(ORGANIZATION, COHORT, NOW, NOW.plus(WINDOW));
        verify(appeals).countPendingInCourse(ORGANIZATION, COHORT, AppealStatus.PENDING);
    }

    @Test
    @DisplayName("#169: si quien llama no puede leer la cohorte, no se consulta nada")
    void aRejectedCallerReadsNothing() {
        doThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, CourseBankGuard.NO_COHORT))
                .when(access).requireCohortSummaryReader(ORGANIZATION, COHORT, USER);

        assertThatThrownBy(this::summarize).isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(contents, corrections, appeals);
    }

    private void withTheory(final PendingSummary pending, final long openAppeals) {
        when(contents.hasTheoryInCohort(ORGANIZATION, COHORT)).thenReturn(true);
        when(corrections.summarizePendingInCourse(any(), any(), any(), any())).thenReturn(pending);
        when(appeals.countPendingInCourse(ORGANIZATION, COHORT, AppealStatus.PENDING)).thenReturn(openAppeals);
    }

    private CohortSummaryResponse summarize() {
        return service.summarize(ORGANIZATION, COHORT, USER);
    }
}
