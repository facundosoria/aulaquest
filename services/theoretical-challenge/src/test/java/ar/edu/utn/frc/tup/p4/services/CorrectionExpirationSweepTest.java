package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.ManualCorrectionDeadline;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * HU82 (#7978) - El barrido pasa a {@code EXPIRED} lo que vencio, por lotes, cada evaluacion en su
 * transaccion y con su bloqueo: una que falla no frena al resto del lote.
 */
@ExtendWith(MockitoExtension.class)
class CorrectionExpirationSweepTest {

    private static final Instant NOW = Instant.parse("2026-10-12T17:00:00Z");

    @Mock
    private EvaluationRepository evaluations;

    @Mock
    private TransactionTemplate transactions;

    @Mock
    private CorrectionHandoffFinalizer finalizer;

    @Mock
    private TenantJobOrganizations organizations;

    private CorrectionExpirationSweep sweep;

    @BeforeEach
    void setUp() {
        sweep = new CorrectionExpirationSweep(evaluations, transactions, Clock.fixed(NOW, ZoneOffset.UTC),
                new ManualCorrectionDeadline(Duration.ofHours(1), Duration.ofHours(12), 3), finalizer, organizations);
        lenient().when(organizations.findAll()).thenReturn(List.of(TestOrganizations.PRIMARY));
        // Ejecuta el callback en el mismo hilo, como la transaccion real; sin nada vencido no se llama.
        lenient().when(transactions.execute(any())).thenAnswer(call -> call.<TransactionCallback<?>>getArgument(0).doInTransaction(null));
    }

    @Test
    @DisplayName("HU82 CA3 escenario 3 #7978 - vence lo pendiente ya vencido y pide un lote del tamano configurado")
    void ca3ExpiresWhatIsDueInBatches() {
        final EvaluationEntity due = pending(NOW.minusSeconds(1));
        final EvaluationEntity justDue = pending(NOW);
        when(evaluations.findDueCorrections(TestOrganizations.PRIMARY, NOW, PageRequest.of(0, 3)))
                .thenReturn(List.of(due.getId(), justDue.getId()));
        when(evaluations.lockById(due.getId())).thenReturn(Optional.of(due));
        when(evaluations.lockById(justDue.getId())).thenReturn(Optional.of(justDue));

        assertThat(sweep.expireDue()).isEqualTo(2);

        assertThat(due.getStatus()).isEqualTo(EvaluationStatus.EXPIRED);
        assertThat(justDue.getStatus()).isEqualTo(EvaluationStatus.EXPIRED);
    }

    @Test
    @DisplayName("HU82 CA3 #7978 - con el bloqueo ya tomado, lo que se corrigio o se movio de plazo no se vence")
    void ca3RechecksUnderTheLock() {
        final EvaluationEntity graded = pending(NOW.minusSeconds(1));
        graded.setStatus(EvaluationStatus.FINAL);
        final EvaluationEntity notYet = pending(NOW.plusSeconds(1));
        when(evaluations.findDueCorrections(TestOrganizations.PRIMARY, NOW, PageRequest.of(0, 3)))
                .thenReturn(List.of(graded.getId(), notYet.getId()));
        when(evaluations.lockById(graded.getId())).thenReturn(Optional.of(graded));
        when(evaluations.lockById(notYet.getId())).thenReturn(Optional.of(notYet));

        assertThat(sweep.expireDue()).isZero();

        assertThat(graded.getStatus()).isEqualTo(EvaluationStatus.FINAL);
        assertThat(notYet.getStatus()).isEqualTo(EvaluationStatus.PENDING);
    }

    @Test
    @DisplayName("HU82 CA3 #7978 - una evaluacion que falla no frena el lote")
    void ca3AFailureDoesNotStopTheBatch() {
        final UUID broken = UUID.randomUUID();
        final EvaluationEntity due = pending(NOW.minusSeconds(1));
        when(evaluations.findDueCorrections(TestOrganizations.PRIMARY, NOW, PageRequest.of(0, 3)))
                .thenReturn(List.of(broken, due.getId()));
        when(evaluations.lockById(broken)).thenThrow(new IllegalStateException("la base no respondio"));
        when(evaluations.lockById(due.getId())).thenReturn(Optional.of(due));

        assertThat(sweep.expireDue()).isEqualTo(1);

        assertThat(due.getStatus()).isEqualTo(EvaluationStatus.EXPIRED);
        verify(evaluations).lockById(due.getId());
    }

    @Test
    @DisplayName("HU82 CA3 #7978 - sin nada vencido no toca ninguna evaluacion")
    void ca3NothingDue() {
        when(evaluations.findDueCorrections(TestOrganizations.PRIMARY, NOW, PageRequest.of(0, 3))).thenReturn(List.of());

        assertThat(sweep.expireDue()).isZero();
    }

    @Test
    @DisplayName("HU96 R1 - antes de vencer se intenta el finalizador: si publico con la IA, no se vence")
    void hu96FinalizesInsteadOfExpiring() {
        final EvaluationEntity promotable = pending(NOW.minusSeconds(1));
        when(evaluations.findDueCorrections(TestOrganizations.PRIMARY, NOW, PageRequest.of(0, 3)))
                .thenReturn(List.of(promotable.getId()));
        when(evaluations.lockById(promotable.getId())).thenReturn(Optional.of(promotable));
        when(finalizer.tryFinalize(promotable, NOW)).thenReturn(true);

        assertThat(sweep.expireDue()).isZero();

        assertThat(promotable.getStatus()).isEqualTo(EvaluationStatus.PENDING);
    }

    @Test
    @DisplayName("HU96 R1 - si el finalizador falla, la entrega no se vence en esta vuelta y el resto del lote sigue")
    void hu96TransientFailureDoesNotExpire() {
        final EvaluationEntity failing = pending(NOW.minusSeconds(2));
        final EvaluationEntity due = pending(NOW.minusSeconds(1));
        when(evaluations.findDueCorrections(TestOrganizations.PRIMARY, NOW, PageRequest.of(0, 3)))
                .thenReturn(List.of(failing.getId(), due.getId()));
        when(evaluations.lockById(failing.getId())).thenReturn(Optional.of(failing));
        when(evaluations.lockById(due.getId())).thenReturn(Optional.of(due));
        when(finalizer.tryFinalize(failing, NOW)).thenThrow(new IllegalStateException("outbox caido"));

        assertThat(sweep.expireDue()).isEqualTo(1);

        assertThat(failing.getStatus()).isEqualTo(EvaluationStatus.PENDING);
        assertThat(due.getStatus()).isEqualTo(EvaluationStatus.EXPIRED);
    }

    private static EvaluationEntity pending(final Instant dueAt) {
        return EvaluationEntity.builder().id(UUID.randomUUID()).status(EvaluationStatus.PENDING)
                .correctionDueAt(dueAt).build();
    }
}
