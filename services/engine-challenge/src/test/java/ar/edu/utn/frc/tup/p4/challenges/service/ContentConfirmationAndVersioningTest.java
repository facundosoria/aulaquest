package ar.edu.utn.frc.tup.p4.challenges.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.shared.error.UnprocessableChallengeEventException;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client.GatewayTheoreticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.PracticalContentReceiptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.PracticalContentReceiptRepository;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/**
 * Isolated unit test suite for first-content receipt contracts,
 * type consistency, and fallback checks in {@link ContentConfirmation}.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessivePublicCount"})
class ContentConfirmationAndVersioningTest {

    private static final UUID CHALLENGE_ID = UUID.randomUUID();
    private static final UUID EVENT_ID = UUID.randomUUID();

    @Mock
    private ChallengeAccess access;

    @Mock
    private PracticalContentReceiptRepository receipts;

    @Mock
    private ChallengeEditing editing;

    @Mock
    private GatewayTheoreticalChallengeClient theoretical;

    @Mock
    private GatewayPracticalChallengeClient practical;

    private ContentConfirmation confirmation;

    @BeforeEach
    void setUp() {
        confirmation = new ContentConfirmation(
                access, receipts, editing, theoretical, practical);
    }

    @Test
    @DisplayName("record throws IllegalArgumentException when event or id is null")
    void recordThrowsWhenParametersNull() {
        assertThatThrownBy(() -> confirmation.record(null, CHALLENGE_ID, ChallengeType.THEORETICAL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid content event");

        assertThatThrownBy(() -> confirmation.record(EVENT_ID, null, ChallengeType.THEORETICAL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid content event");
    }

    @Test
    @DisplayName("record throws IllegalArgumentException when challenge type mismatches")
    void recordThrowsWhenTypeMismatches() {
        ChallengeEntity challenge = ChallengeEntity.builder()
                .id(CHALLENGE_ID)
                .type(ChallengeType.PRACTICAL)
                .build();
        when(access.findForUpdate(CHALLENGE_ID)).thenReturn(challenge);

        assertThatThrownBy(() -> confirmation.record(EVENT_ID, CHALLENGE_ID, ChallengeType.THEORETICAL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Content event references a different challenge type");
    }

    @Test
    @DisplayName("record throws UnprocessableChallengeEventException on conflicting event id")
    void recordThrowsOnConflictingEventId() {
        ChallengeEntity challenge = ChallengeEntity.builder()
                .id(CHALLENGE_ID)
                .type(ChallengeType.THEORETICAL)
                .build();
        when(access.findForUpdate(CHALLENGE_ID)).thenReturn(challenge);

        UUID priorEvent = UUID.randomUUID();
        PracticalContentReceiptEntity receipt = new PracticalContentReceiptEntity(
                CHALLENGE_ID, priorEvent, LocalDateTime.now());
        when(receipts.findById(CHALLENGE_ID)).thenReturn(Optional.of(receipt));

        assertThatThrownBy(() -> confirmation.record(EVENT_ID, CHALLENGE_ID, ChallengeType.THEORETICAL))
                .isInstanceOf(UnprocessableChallengeEventException.class)
                .hasMessageContaining("Conflicting first-content notification");
    }

    @Test
    @DisplayName("record attaches event id to receipt when existing receipt had null event")
    void recordAttachesEventToReceiptWithNullEvent() {
        ChallengeEntity challenge = ChallengeEntity.builder()
                .id(CHALLENGE_ID)
                .type(ChallengeType.THEORETICAL)
                .build();
        when(access.findForUpdate(CHALLENGE_ID)).thenReturn(challenge);

        PracticalContentReceiptEntity receipt = new PracticalContentReceiptEntity(
                CHALLENGE_ID, null, LocalDateTime.now());
        when(receipts.findById(CHALLENGE_ID)).thenReturn(Optional.of(receipt));

        confirmation.record(EVENT_ID, CHALLENGE_ID, ChallengeType.THEORETICAL);

        assertThat(receipt.getEventId()).isEqualTo(EVENT_ID);
        verify(receipts).saveAndFlush(receipt);
    }

    @Test
    @DisplayName("confirmTheoreticalIfAvailable returns true immediately if receipt exists")
    void confirmTheoreticalReturnsTrueWhenReceiptExists() {
        when(receipts.existsById(CHALLENGE_ID)).thenReturn(true);

        boolean confirmed = confirmation.confirmTheoreticalIfAvailable(CHALLENGE_ID);

        assertThat(confirmed).isTrue();
        verify(theoretical, never()).contentExists(any(), any());
    }

    @Test
    @DisplayName("confirmTheoreticalIfAvailable returns false when upstream content absent")
    void confirmTheoreticalReturnsFalseWhenUpstreamAbsent() {
        when(receipts.existsById(CHALLENGE_ID)).thenReturn(false);
        when(access.find(CHALLENGE_ID)).thenReturn(ChallengeEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION).id(CHALLENGE_ID)
                .type(ChallengeType.THEORETICAL).status(ChallengeStatus.DRAFT).build());
        when(theoretical.contentExists(any(), any())).thenReturn(false);

        boolean confirmed = confirmation.confirmTheoreticalIfAvailable(CHALLENGE_ID);

        assertThat(confirmed).isFalse();
    }

    @Test
    @DisplayName("recordTheoreticalConfirmation throws when challenge is non-theoretical")
    void recordTheoreticalThrowsOnNonTheoretical() {
        ChallengeEntity practicalChallenge = ChallengeEntity.builder()
                .id(CHALLENGE_ID)
                .type(ChallengeType.PRACTICAL)
                .build();
        when(access.findForUpdate(CHALLENGE_ID)).thenReturn(practicalChallenge);
        when(receipts.existsById(CHALLENGE_ID)).thenReturn(false);

        assertThatThrownBy(() -> confirmation.recordTheoreticalConfirmation(CHALLENGE_ID))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("references a non-theoretical challenge");
    }

    @Test
    @DisplayName("recordPracticalConfirmation throws when challenge is non-practical")
    void recordPracticalThrowsOnNonPractical() {
        ChallengeEntity theoreticalChallenge = ChallengeEntity.builder()
                .id(CHALLENGE_ID)
                .type(ChallengeType.THEORETICAL)
                .build();
        when(access.findForUpdate(CHALLENGE_ID)).thenReturn(theoreticalChallenge);
        when(receipts.existsById(CHALLENGE_ID)).thenReturn(false);

        assertThatThrownBy(() -> confirmation.recordPracticalConfirmation(CHALLENGE_ID))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("references a non-practical challenge");
    }
}
