package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.CorrectionHandoffSettings;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ManualCorrectionEntity;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.models.SuggestionStatus;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository.FinalizeCandidate;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository.HandoffRow;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * HU96 - El barrido del plazo del profesor: preaviso (CA1), traspaso con sus dos avisos (CA2), lo corregido a
 * tiempo (CA3) y el reproceso sin duplicar (CA4). Cada tanda se mira de nuevo con las evaluaciones bloqueadas.
 */
@ExtendWith(MockitoExtension.class)
class CorrectionHandoffSweepTest {

    private static final Instant CLOSED = Instant.parse("2026-10-20T12:00:00Z");

    private static final Instant PRE_NOTICE = CLOSED.plus(Duration.ofHours(24));

    private static final Instant TEACHER_DUE = CLOSED.plus(Duration.ofHours(48));

    private static final Instant FINALIZE = CLOSED.plus(Duration.ofHours(71)).minus(Duration.ofMinutes(10));

    private static final String PROFESSOR = "8f14e45f-ceea-467a-9575-1a2b3c4d5e6f";

    private static final UUID CONTENT = UUID.randomUUID();

    private static final UUID CHALLENGE = UUID.randomUUID();

    private static final UUID EVENT = UUID.randomUUID();

    @Mock
    private EvaluationRepository evaluations;

    @Mock
    private EvaluationItemRepository details;

    @Mock
    private ManualCorrectionRepository corrections;

    @Mock
    private TransactionTemplate transactions;

    @Mock
    private CorrectionNoticeWriter notices;

    @Mock
    private CorrectionHandoffFinalizer finalizer;

    @Mock
    private TenantJobOrganizations organizations;

    private final List<ManualCorrectionEntity> entries = new ArrayList<>();

    private long nextItemId = 1;

    @BeforeEach
    void setUp() {
        lenient().when(transactions.execute(any()))
                .thenAnswer(call -> call.<TransactionCallback<?>>getArgument(0).doInTransaction(null));
        lenient().when(organizations.findAll()).thenReturn(List.of(TestOrganizations.PRIMARY));
        lenient().when(corrections.findByIdIn(anyCollection())).thenAnswer(call -> entries);
        lenient().when(notices.writeDueSoon(any(), anyInt(), any(), any())).thenReturn(Optional.of(EVENT));
        lenient().when(notices.writeHandedToAi(any(), anyInt(), any(), any())).thenReturn(Optional.of(EVENT));
        lenient().when(notices.writeWithoutSuggestion(any(), anyInt(), any(), any())).thenReturn(Optional.of(EVENT));
    }

    @Test
    @DisplayName("HU96 CA1 escenario 1 - a 24 h del plazo se emite el preaviso una sola vez, con la tanda y el plazo")
    void ca1PreNoticeOnce() {
        final Answer answer = pendingAnswer();
        when(corrections.findPreNoticeCandidates(TestOrganizations.PRIMARY, PRE_NOTICE, PageRequest.of(0, 200)))
                .thenReturn(List.of(answer.row()));

        assertThat(sweep(true, PRE_NOTICE).preNotices(PRE_NOTICE)).isEqualTo(1);

        verify(notices).writeDueSoon(eq(audience()), eq(1), eq(TEACHER_DUE), eq(PRE_NOTICE));
        assertThat(answer.entry().getPreNoticeSentAt()).isEqualTo(PRE_NOTICE);
        assertThat(answer.entry().getPreNoticeEventId()).isEqualTo(EVENT);
    }

    @Test
    @DisplayName("HU96 CA4 - reprocesar el mismo preaviso no lo duplica: la marca ya puesta se mira bajo el bloqueo")
    void ca4ReprocessingDoesNotDuplicate() {
        final Answer answer = pendingAnswer();
        answer.entry().markPreNoticeSent(PRE_NOTICE, EVENT);
        when(corrections.findPreNoticeCandidates(any(), any(), any())).thenReturn(List.of(answer.row()));

        assertThat(sweep(true, PRE_NOTICE.plusSeconds(60)).preNotices(PRE_NOTICE.plusSeconds(60))).isZero();

        verify(notices, never()).writeDueSoon(any(), anyInt(), any(), any());
    }

    @Test
    @DisplayName("HU96 CA3 escenario 3 - lo que el profesor corrigio a tiempo no recibe aviso ni traspaso")
    void ca3GradedInTimeGetsNothing() {
        final Answer answer = pendingAnswer();
        answer.item().recordManualScore(new BigDecimal("10.00"));
        when(corrections.findPreNoticeCandidates(any(), any(), any())).thenReturn(List.of(answer.row()));
        when(corrections.findHandoffCandidates(any(), any(), eq(true), any())).thenReturn(List.of(answer.row()));

        final CorrectionHandoffSweep sweep = sweep(true, TEACHER_DUE);
        assertThat(sweep.preNotices(PRE_NOTICE)).isZero();
        assertThat(sweep.handoffs(TEACHER_DUE)).isZero();

        assertThat(answer.entry().getHandedToAiAt()).isNull();
        verify(notices, never()).writeHandedToAi(any(), anyInt(), any(), any());
        verify(notices, never()).writeWithoutSuggestion(any(), anyInt(), any(), any());
    }

    @Test
    @DisplayName("HU96 CA2 escenario 2 - al vencer el plazo pasa a la IA y se avisa: con y sin sugerencia por separado")
    void ca2HandoffSplitsTheTwoNotices() {
        final Answer withSuggestion = pendingAnswer();
        withSuggestion.entry().requestSuggestion(CLOSED);
        withSuggestion.entry().recordSuggestion(true, "JUDGED_CONFIDENT", false, HandoffTestSettings.JUDGE_DETAIL, CLOSED);
        final Answer withoutSuggestion = pendingAnswer();
        withoutSuggestion.entry().markWithoutOrigin(CLOSED);
        when(corrections.findHandoffCandidates(TestOrganizations.PRIMARY, TEACHER_DUE, true, PageRequest.of(0, 200)))
                .thenReturn(List.of(withSuggestion.row(), withoutSuggestion.row()));

        assertThat(sweep(true, TEACHER_DUE).handoffs(TEACHER_DUE)).isEqualTo(2);

        verify(notices).writeHandedToAi(audience(), 1, FINALIZE, TEACHER_DUE);
        verify(notices).writeWithoutSuggestion(audience(), 1, FINALIZE, TEACHER_DUE);
        assertThat(withSuggestion.entry().getHandedToAiAt()).isEqualTo(TEACHER_DUE);
        assertThat(withoutSuggestion.entry().getHandoffNoticeSentAt()).isEqualTo(TEACHER_DUE);
    }

    @Test
    @DisplayName("HU96 R17 - con los avisos apagados se marca el traspaso pero ningun aviso, y no hay preaviso")
    void disabledNotificationsMarkOnlyTheHandoff() {
        final Answer answer = pendingAnswer();
        when(corrections.findHandoffCandidates(TestOrganizations.PRIMARY, TEACHER_DUE, false, PageRequest.of(0, 200)))
                .thenReturn(List.of(answer.row()));

        final CorrectionHandoffSweep sweep = sweep(false, TEACHER_DUE);
        assertThat(sweep.preNotices(PRE_NOTICE)).isZero();
        assertThat(sweep.handoffs(TEACHER_DUE)).isEqualTo(1);

        assertThat(answer.entry().getHandedToAiAt()).isEqualTo(TEACHER_DUE);
        assertThat(answer.entry().getHandoffNoticeSentAt()).isNull();
        verify(corrections, never()).findPreNoticeCandidates(any(), any(), any());
        verify(notices, never()).writeWithoutSuggestion(any(), anyInt(), any(), any());
    }

    @Test
    @DisplayName("HU96 R17 - al encender los avisos, solo sale el traspaso que sigue a tiempo (antes de finalize_at)")
    void enablingLaterOnlySendsTimelyNotices() {
        final Answer answer = pendingAnswer();
        answer.entry().markHandedToAi(TEACHER_DUE);
        when(corrections.findHandoffCandidates(any(), any(), eq(true), any())).thenReturn(List.of(answer.row()));

        sweep(true, FINALIZE).handoffs(FINALIZE);
        verify(notices, never()).writeWithoutSuggestion(any(), anyInt(), any(), any());

        sweep(true, FINALIZE.minusSeconds(1)).handoffs(FINALIZE.minusSeconds(1));
        verify(notices).writeWithoutSuggestion(audience(), 1, FINALIZE, FINALIZE.minusSeconds(1));
    }

    @Test
    @DisplayName("HU96 CA1 - una vuelta atrasada igual avisa; pasado el plazo del profesor ya no hay preaviso")
    void preNoticeWindow() {
        final Answer answer = pendingAnswer();
        when(corrections.findPreNoticeCandidates(any(), any(), any())).thenReturn(List.of(answer.row()));

        sweep(true, TEACHER_DUE).preNotices(TEACHER_DUE);
        verify(notices, never()).writeDueSoon(any(), anyInt(), any(), any());

        sweep(true, PRE_NOTICE.plusSeconds(90)).preNotices(PRE_NOTICE.plusSeconds(90));
        verify(notices).writeDueSoon(audience(), 1, TEACHER_DUE, PRE_NOTICE.plusSeconds(90));
    }

    @Test
    @DisplayName("HU96 - un autor invalido deja la marca sin event_id, para no reintentar el aviso en cada vuelta")
    void invalidRecipientIsMarkedWithoutEvent() {
        final Answer answer = pendingAnswer();
        when(corrections.findPreNoticeCandidates(any(), any(), any())).thenReturn(List.of(answer.row()));
        when(notices.writeDueSoon(any(), anyInt(), any(), any())).thenReturn(Optional.empty());

        sweep(true, PRE_NOTICE).preNotices(PRE_NOTICE);

        assertThat(answer.entry().getPreNoticeSentAt()).isEqualTo(PRE_NOTICE);
        assertThat(answer.entry().getPreNoticeEventId()).isNull();
    }

    @Test
    @DisplayName("HU96 CA2 - las tandas se parten por el tamano maximo y una que falla no frena a las demas")
    void groupsAreSplitAndIsolated() {
        final CorrectionHandoffSettings small = new CorrectionHandoffSettings(Duration.ofHours(23), Duration.ofHours(24),
                Duration.ofMinutes(10), 1, 200, true, "notifications.events",
                HandoffTestSettings.defaults().labelZone(), "/challenges/theoretical/corrections",
                HandoffTestSettings.PROMOTABLE);
        final Answer first = pendingAnswer();
        final Answer second = pendingAnswer();
        when(corrections.findPreNoticeCandidates(any(), any(), any())).thenReturn(List.of(first.row(), second.row()));
        when(notices.writeDueSoon(any(), anyInt(), any(), any()))
                .thenThrow(new IllegalStateException("outbox caido")).thenReturn(Optional.of(EVENT));

        assertThat(sweep(small, PRE_NOTICE).preNotices(PRE_NOTICE)).isEqualTo(1);

        verify(notices, times(2)).writeDueSoon(any(), eq(1), any(), any());
        assertThat(second.entry().getPreNoticeSentAt()).isEqualTo(PRE_NOTICE);
    }

    @Test
    @DisplayName("HU96 review PR #108 R1 - el cierre sigue por clave: una rechazada no tapa a la que viene despues")
    void finalizeContinuesPastRejectedCandidates() {
        final CorrectionHandoffSettings oneByOne = new CorrectionHandoffSettings(Duration.ofHours(23), Duration.ofHours(24),
                Duration.ofMinutes(10), 50, 1, true, "notifications.events",
                HandoffTestSettings.defaults().labelZone(), "/challenges/theoretical/corrections",
                HandoffTestSettings.PROMOTABLE);
        final Answer rejected = pendingAnswer();
        final Answer accepted = pendingAnswer();
        final FinalizeCandidate first = new FinalizeCandidate(rejected.evaluation().getId(), FINALIZE);
        final FinalizeCandidate second = new FinalizeCandidate(accepted.evaluation().getId(), FINALIZE.plusSeconds(1));
        when(evaluations.findFinalizeCandidates(eq(TestOrganizations.PRIMARY), eq(FINALIZE), any(), any(),
                eq(Instant.EPOCH), any(), any()))
                .thenReturn(List.of(first));
        when(evaluations.findFinalizeCandidates(eq(TestOrganizations.PRIMARY), eq(FINALIZE), any(), any(),
                eq(FINALIZE), eq(first.id()), any()))
                .thenReturn(List.of(second));
        when(evaluations.findFinalizeCandidates(eq(TestOrganizations.PRIMARY), eq(FINALIZE), any(), any(),
                eq(second.finalizeAt()), eq(second.id()), any())).thenReturn(List.of());
        when(finalizer.tryFinalize(accepted.evaluation(), FINALIZE)).thenReturn(true);

        assertThat(sweep(oneByOne, FINALIZE).finalizeDue(FINALIZE)).isEqualTo(1);

        verify(finalizer).tryFinalize(rejected.evaluation(), FINALIZE);
    }

    @Test
    @DisplayName("HU96 review PR #108 R1 - una sola vuelta recorre todo: muchas rechazadas no tapan a la promovible")
    void finalizeTraversesTheWholeCandidateSet() {
        final CorrectionHandoffSettings oneByOne = new CorrectionHandoffSettings(Duration.ofHours(23), Duration.ofHours(24),
                Duration.ofMinutes(10), 50, 1, true, "notifications.events",
                HandoffTestSettings.defaults().labelZone(), "/challenges/theoretical/corrections",
                HandoffTestSettings.PROMOTABLE);
        final List<FinalizeCandidate> candidates = new ArrayList<>();
        for (int index = 0; index < 25; index++) {
            candidates.add(new FinalizeCandidate(pendingAnswer().evaluation().getId(), FINALIZE.plusSeconds(index)));
        }
        final Answer promotable = pendingAnswer();
        candidates.add(new FinalizeCandidate(promotable.evaluation().getId(), FINALIZE.plusSeconds(25)));
        when(evaluations.findFinalizeCandidates(eq(TestOrganizations.PRIMARY), eq(FINALIZE), any(), any(), any(),
                any(), any())).thenAnswer(call -> {
            final Instant afterAt = call.getArgument(4);
            final UUID afterId = call.getArgument(5);
            return candidates.stream()
                    .filter(candidate -> candidate.finalizeAt().isAfter(afterAt)
                            || candidate.finalizeAt().equals(afterAt) && candidate.id().compareTo(afterId) > 0)
                    .limit(1).toList();
        });
        when(finalizer.tryFinalize(promotable.evaluation(), FINALIZE)).thenReturn(true);

        assertThat(sweep(oneByOne, FINALIZE).finalizeDue(FINALIZE)).isEqualTo(1);

        verify(finalizer, times(26)).tryFinalize(any(), eq(FINALIZE));
    }

    @Test
    @DisplayName("HU96 CA2 - la fase de cierre bloquea cada entrega y le pasa la decision al finalizador")
    void finalizePhaseDelegatesUnderLock() {
        final Answer answer = pendingAnswer();
        when(evaluations.findFinalizeCandidates(TestOrganizations.PRIMARY, FINALIZE, SuggestionStatus.SUGGESTED,
                List.of("JUDGED_CONFIDENT"), Instant.EPOCH, new UUID(0L, 0L), PageRequest.of(0, 200)))
                .thenReturn(List.of(new FinalizeCandidate(answer.evaluation().getId(), FINALIZE)));
        when(finalizer.tryFinalize(answer.evaluation(), FINALIZE)).thenReturn(true);

        assertThat(sweep(true, FINALIZE).finalizeDue(FINALIZE)).isEqualTo(1);
    }

    @Test
    @DisplayName("HU96 R04 - si al tomar el bloqueo ya paso teacher_due_at, no sale el preaviso")
    void preNoticeRechecksTheClockAfterLocking() {
        final Answer answer = pendingAnswer();
        final MovingClock clock = new MovingClock(TEACHER_DUE.minusSeconds(1));
        when(corrections.findPreNoticeCandidates(any(), any(), any())).thenReturn(List.of(answer.row()));
        when(evaluations.lockById(answer.evaluation().getId())).thenAnswer(call -> {
            clock.now = TEACHER_DUE;
            return Optional.of(answer.evaluation());
        });

        assertThat(sweep(HandoffTestSettings.withNotifications(true), clock).preNotices(TEACHER_DUE.minusSeconds(1))).isZero();

        verify(notices, never()).writeDueSoon(any(), anyInt(), any(), any());
        assertThat(answer.entry().getPreNoticeSentAt()).isNull();
    }

    @Test
    @DisplayName("HU96 R04 - si al tomar el bloqueo ya paso finalize_at, se marca el traspaso pero no se avisa")
    void handoffNoticeRechecksTheClockAfterLocking() {
        final Answer answer = pendingAnswer();
        final MovingClock clock = new MovingClock(FINALIZE.minusSeconds(1));
        when(corrections.findHandoffCandidates(any(), any(), eq(true), any())).thenReturn(List.of(answer.row()));
        when(evaluations.lockById(answer.evaluation().getId())).thenAnswer(call -> {
            clock.now = FINALIZE;
            return Optional.of(answer.evaluation());
        });

        sweep(HandoffTestSettings.withNotifications(true), clock).handoffs(FINALIZE.minusSeconds(1));

        verify(notices, never()).writeWithoutSuggestion(any(), anyInt(), any(), any());
        assertThat(answer.entry().getHandedToAiAt()).isEqualTo(FINALIZE);
        assertThat(answer.entry().getHandoffNoticeSentAt()).isNull();
    }

    private CorrectionHandoffSweep sweep(final boolean notify, final Instant now) {
        return sweep(HandoffTestSettings.withNotifications(notify), now);
    }

    private CorrectionHandoffSweep sweep(final CorrectionHandoffSettings settings, final Instant now) {
        return sweep(settings, Clock.fixed(now, ZoneOffset.UTC));
    }

    private CorrectionHandoffSweep sweep(final CorrectionHandoffSettings settings, final Clock clock) {
        return new CorrectionHandoffSweep(evaluations, details, corrections, transactions, clock, settings, notices,
                HandoffTestSettings.policy(settings), finalizer, organizations);
    }

    /** Un reloj que el test mueve mientras se toma el bloqueo. */
    private static final class MovingClock extends Clock {

        private Instant now;

        MovingClock(final Instant start) {
            this.now = start;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(final ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    private static CorrectionNoticeWriter.Audience audience() {
        return new CorrectionNoticeWriter.Audience(PROFESSOR, CHALLENGE, CONTENT, TestOrganizations.PRIMARY);
    }

    private Answer pendingAnswer() {
        final EvaluationEntity evaluation = EvaluationEntity.builder().id(UUID.randomUUID())
                .status(EvaluationStatus.PENDING).contentId(CONTENT).closedAt(CLOSED)
                .correctionDueAt(CLOSED.plus(Duration.ofHours(71))).teacherDueAt(TEACHER_DUE).preNoticeAt(PRE_NOTICE)
                .finalizeAt(FINALIZE).engineDueAt(CLOSED.plus(Duration.ofHours(72))).build();
        final long itemId = nextItemId++;
        final EvaluationItemEntity item = new EvaluationItemEntity(evaluation.getId(), itemId, new BigDecimal("50.00"), null);
        ReflectionTestUtils.setField(item, "id", itemId);
        final ManualCorrectionEntity entry = new ManualCorrectionEntity(UUID.randomUUID(), itemId, CLOSED);
        entries.add(entry);
        lenient().when(evaluations.lockById(evaluation.getId())).thenReturn(Optional.of(evaluation));
        lenient().when(details.findById(itemId)).thenReturn(Optional.of(item));
        return new Answer(evaluation, item, entry,
                new HandoffRow(entry.getId(), evaluation.getId(), CONTENT, CHALLENGE, PROFESSOR,
                TestOrganizations.PRIMARY));
    }

    private record Answer(EvaluationEntity evaluation, EvaluationItemEntity item, ManualCorrectionEntity entry,
                          HandoffRow row) {
    }
}
