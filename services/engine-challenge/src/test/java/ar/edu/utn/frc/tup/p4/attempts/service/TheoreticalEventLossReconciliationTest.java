package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.integration.CorrectionFact;
import ar.edu.utn.frc.tup.p4.attempts.integration.TheoreticalAttemptFactReader;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.ResultadoCorreccionRequest;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.PracticalAttemptEventReceiptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.PracticalAttemptEventReceiptRepository;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.SliceImpl;
import org.springframework.data.domain.Sort;

/**
 * Pruebas unitarias de reconciliacion ante perdida de eventos Kafka de T04 para {@link TheoreticalAttemptRecovery}.
 * Simula escenarios donde el broker no entrego eventos de envio o calificacion y verifica que el barrido
 * recupere el estado de forma deterministica y aplique la calificacion sin intervencion manual.
 */
@ExtendWith(MockitoExtension.class)
class TheoreticalEventLossReconciliationTest {

    private static final int BATCH_SIZE = 10;
    private static final UUID ATTEMPT_ID = UUID.fromString("66666666-6666-6666-6666-666666666666");
    private static final UUID CHALLENGE_ID = UUID.fromString("77777777-7777-7777-7777-777777777777");
    private static final UUID VERSION_ID = UUID.fromString("88888888-8888-8888-8888-888888888888");

    @Mock
    private AttemptRepository attemptRepository;

    @Mock
    private TheoreticalAttemptFactReader factReader;

    @Mock
    private AttemptFactTransitions transitions;

    private TheoreticalAttemptRecovery recovery;

    @BeforeEach
    void setUp() {
        recovery = new TheoreticalAttemptRecovery(
                attemptRepository,
                factReader,
                transitions,
                BATCH_SIZE
        );
    }

    @Test
    @DisplayName("Debe reconciliar envio y calificacion cuando ambos eventos de Kafka se perdieron")
    void shouldRecoverBothSubmissionAndCorrectionWhenKafkaEventsLost() {
        AttemptEntity startedAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(VERSION_ID)
                .status(AttemptStatus.STARTED)
                .build();

        when(attemptRepository.findByChallengeTypeAndDeletedAtIsNullAndStatusIn(
                eq(ChallengeType.THEORETICAL),
                eq(List.of(AttemptStatus.STARTED, AttemptStatus.SUBMITTED)),
                eq(PageRequest.of(0, BATCH_SIZE, Sort.by("id")))
        )).thenReturn(new SliceImpl<>(List.of(startedAttempt)));

        Instant submittedAt = Instant.parse("2026-10-06T14:30:00Z");
        CorrectionFact correction = new CorrectionFact("COMPLETED", new BigDecimal("88.50"));

        when(factReader.findSubmission(ATTEMPT_ID)).thenReturn(Optional.of(submittedAt));
        when(factReader.findCorrection(ATTEMPT_ID)).thenReturn(Optional.of(correction));

        recovery.reconcile();

        UUID expectedFinalizationEventId = UUID.nameUUIDFromBytes(
                ("motor-theoretical-recovery:" + ATTEMPT_ID + ":finalized:" + submittedAt)
                        .getBytes(StandardCharsets.UTF_8)
        );
        UUID expectedCorrectionEventId = UUID.nameUUIDFromBytes(
                ("motor-theoretical-recovery:" + ATTEMPT_ID + ":corrected:COMPLETED:88.5")
                        .getBytes(StandardCharsets.UTF_8)
        );

        verify(transitions).applyFinalization(
                eq(expectedFinalizationEventId),
                eq(ATTEMPT_ID),
                eq(submittedAt),
                eq(ChallengeType.THEORETICAL)
        );
        verify(transitions).correctAttempt(
                eq(expectedCorrectionEventId),
                eq(ATTEMPT_ID),
                eq(correction),
                eq(ChallengeType.THEORETICAL)
        );
    }

    @Test
    @DisplayName("Debe reconciliar calificacion cuando se perdio unicamente el evento de calificacion (intento ya en SUBMITTED)")
    void shouldRecoverCorrectionWhenOnlyCorrectionEventLost() {
        AttemptEntity submittedAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(VERSION_ID)
                .status(AttemptStatus.SUBMITTED)
                .build();

        when(attemptRepository.findByChallengeTypeAndDeletedAtIsNullAndStatusIn(
                eq(ChallengeType.THEORETICAL),
                eq(List.of(AttemptStatus.STARTED, AttemptStatus.SUBMITTED)),
                eq(PageRequest.of(0, BATCH_SIZE, Sort.by("id")))
        )).thenReturn(new SliceImpl<>(List.of(submittedAttempt)));

        CorrectionFact correction = new CorrectionFact("COMPLETED", new BigDecimal("92.00"));
        when(factReader.findCorrection(ATTEMPT_ID)).thenReturn(Optional.of(correction));

        recovery.reconcile();

        verify(factReader, never()).findSubmission(any());
        verify(transitions, never()).applyFinalization(any(), any(), any(), any());

        UUID expectedCorrectionEventId = UUID.nameUUIDFromBytes(
                ("motor-theoretical-recovery:" + ATTEMPT_ID + ":corrected:COMPLETED:92")
                        .getBytes(StandardCharsets.UTF_8)
        );
        verify(transitions).correctAttempt(
                eq(expectedCorrectionEventId),
                eq(ATTEMPT_ID),
                eq(correction),
                eq(ChallengeType.THEORETICAL)
        );
    }

    @Test
    @DisplayName("No debe aplicar transiciones si T04 todavia no califico el intento (404 en /correction)")
    void shouldNotApplyTransitionsWhenAttemptNotYetGradedByTeacher() {
        AttemptEntity submittedAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(VERSION_ID)
                .status(AttemptStatus.SUBMITTED)
                .build();

        when(attemptRepository.findByChallengeTypeAndDeletedAtIsNullAndStatusIn(
                eq(ChallengeType.THEORETICAL),
                eq(List.of(AttemptStatus.STARTED, AttemptStatus.SUBMITTED)),
                eq(PageRequest.of(0, BATCH_SIZE, Sort.by("id")))
        )).thenReturn(new SliceImpl<>(List.of(submittedAttempt)));

        when(factReader.findCorrection(ATTEMPT_ID)).thenReturn(Optional.empty());

        recovery.reconcile();

        verify(transitions, never()).correctAttempt(any(), any(), any(), any());
    }
}
