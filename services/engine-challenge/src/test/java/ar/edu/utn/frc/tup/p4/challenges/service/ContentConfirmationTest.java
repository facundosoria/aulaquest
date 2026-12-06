package ar.edu.utn.frc.tup.p4.challenges.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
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
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Unit tests for content confirmation events, HTTP verification fallbacks, and receipts. */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("PMD.CommentSize")
class ContentConfirmationTest {

    @Mock private ChallengeAccess access;
    @Mock private PracticalContentReceiptRepository receipts;
    @Mock private ChallengeEditing editing;
    @Mock private GatewayTheoreticalChallengeClient theoretical;
    @Mock private GatewayPracticalChallengeClient practical;

    @Captor private ArgumentCaptor<PracticalContentReceiptEntity> receiptCaptor;

    private ContentConfirmation service;

    private final UUID challengeId = UUID.randomUUID();
    private final UUID eventId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new ContentConfirmation(access, receipts, editing, theoretical, practical);
    }

    @Test
    @DisplayName("Rejects null event or null challenge id with IllegalArgumentException")
    void rejectsNullEventOrNullId() {
        assertThatThrownBy(() -> service.record(null, challengeId, ChallengeType.PRACTICAL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Invalid content event");

        assertThatThrownBy(() -> service.record(eventId, null, ChallengeType.PRACTICAL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Invalid content event");
    }

    @Test
    @DisplayName("Rejects content event when challenge type differs from event type")
    void rejectsMismatchedChallengeType() {
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .type(ChallengeType.THEORETICAL)
                .status(ChallengeStatus.DRAFT)
                .build();
        when(access.findForUpdate(challengeId)).thenReturn(challenge);

        assertThatThrownBy(() -> service.record(eventId, challengeId, ChallengeType.PRACTICAL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Content event references a different challenge type");
    }

    @Test
    @DisplayName("Records new practical content event and confirms content for draft challenges")
    void recordsNewPracticalContentEventForDraftChallenge() {
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .type(ChallengeType.PRACTICAL)
                .status(ChallengeStatus.DRAFT)
                .build();
        when(access.findForUpdate(challengeId)).thenReturn(challenge);
        when(receipts.findById(challengeId)).thenReturn(Optional.empty());

        service.record(eventId, challengeId, ChallengeType.PRACTICAL);

        verify(editing).confirmContent(challenge);
        verify(receipts).saveAndFlush(receiptCaptor.capture());

        PracticalContentReceiptEntity saved = receiptCaptor.getValue();
        assertThat(saved.getChallengeId()).isEqualTo(challengeId);
        assertThat(saved.getEventId()).isEqualTo(eventId);
        assertThat(saved.getReceivedAt()).isNotNull();
    }

    @Test
    @DisplayName("Records new content event for published challenges without re-confirming draft content")
    void recordsNewEventForPublishedChallengeWithoutEditingDraft() {
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .type(ChallengeType.PRACTICAL)
                .status(ChallengeStatus.PUBLISHED)
                .build();
        when(access.findForUpdate(challengeId)).thenReturn(challenge);
        when(receipts.findById(challengeId)).thenReturn(Optional.empty());

        service.record(eventId, challengeId, ChallengeType.PRACTICAL);

        verify(editing, never()).confirmContent(any());
        verify(receipts).saveAndFlush(receiptCaptor.capture());
        assertThat(receiptCaptor.getValue().getEventId()).isEqualTo(eventId);
    }

    @Test
    @DisplayName("Attaches late event ID to receipt that was previously confirmed via HTTP fallback")
    void attachesLateEventToExistingReceiptWhenEventWasNull() {
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .type(ChallengeType.PRACTICAL)
                .status(ChallengeStatus.PUBLISHED)
                .build();
        PracticalContentReceiptEntity existing = new PracticalContentReceiptEntity(
                challengeId, null, LocalDateTime.now().minusHours(1));

        when(access.findForUpdate(challengeId)).thenReturn(challenge);
        when(receipts.findById(challengeId)).thenReturn(Optional.of(existing));

        service.record(eventId, challengeId, ChallengeType.PRACTICAL);

        assertThat(existing.getEventId()).isEqualTo(eventId);
        verify(receipts).saveAndFlush(existing);
        verify(editing, never()).confirmContent(any());
    }

    @Test
    @DisplayName("Idempotently accepts duplicate content event with matching event ID")
    void handlesIdempotentDuplicateEventSilently() {
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .type(ChallengeType.PRACTICAL)
                .status(ChallengeStatus.PUBLISHED)
                .build();
        PracticalContentReceiptEntity existing = new PracticalContentReceiptEntity(
                challengeId, eventId, LocalDateTime.now().minusHours(1));

        when(access.findForUpdate(challengeId)).thenReturn(challenge);
        when(receipts.findById(challengeId)).thenReturn(Optional.of(existing));

        service.record(eventId, challengeId, ChallengeType.PRACTICAL);

        verify(receipts, never()).saveAndFlush(any());
        verify(editing, never()).confirmContent(any());
    }

    @Test
    @DisplayName("Throws UnprocessableChallengeEventException when a conflicting event ID arrives")
    void throwsUnprocessableWhenConflictingEventIdArrives() {
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .type(ChallengeType.PRACTICAL)
                .status(ChallengeStatus.PUBLISHED)
                .build();
        UUID otherEventId = UUID.randomUUID();
        PracticalContentReceiptEntity existing = new PracticalContentReceiptEntity(
                challengeId, otherEventId, LocalDateTime.now().minusHours(1));

        when(access.findForUpdate(challengeId)).thenReturn(challenge);
        when(receipts.findById(challengeId)).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> service.record(eventId, challengeId, ChallengeType.PRACTICAL))
                .isInstanceOf(UnprocessableChallengeEventException.class)
                .hasMessageContaining("Conflicting first-content notification");

        verify(receipts, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("confirmTheoreticalIfAvailable returns true immediately when receipt already exists")
    void confirmTheoreticalIfAvailableReturnsTrueImmediatelyWhenReceiptExists() {
        when(receipts.existsById(challengeId)).thenReturn(true);

        boolean result = service.confirmTheoreticalIfAvailable(challengeId);

        assertThat(result).isTrue();
        verify(theoretical, never()).contentExists(any(), any());
    }

    @Test
    @DisplayName("confirmTheoreticalIfAvailable returns false when remote theoretical content does not exist")
    void confirmTheoreticalIfAvailableReturnsFalseWhenRemoteReturnsFalse() {
        when(receipts.existsById(challengeId)).thenReturn(false);
        when(access.find(challengeId)).thenReturn(ChallengeEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId)
                .type(ChallengeType.THEORETICAL).status(ChallengeStatus.DRAFT).build());
        when(theoretical.contentExists(any(), any())).thenReturn(false);

        boolean result = service.confirmTheoreticalIfAvailable(challengeId);

        assertThat(result).isFalse();
        verify(receipts, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("confirmTheoreticalIfAvailable verifies and records theoretical draft confirmation")
    void confirmTheoreticalIfAvailableRecordsReceiptWhenRemoteReturnsTrue() {
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .type(ChallengeType.THEORETICAL)
                .status(ChallengeStatus.DRAFT)
                .build();

        when(receipts.existsById(challengeId)).thenReturn(false);
        when(access.find(challengeId)).thenReturn(challenge);
        when(theoretical.contentExists(any(), any())).thenReturn(true);
        when(access.findForUpdate(challengeId)).thenReturn(challenge);

        boolean result = service.confirmTheoreticalIfAvailable(challengeId);

        assertThat(result).isTrue();
        verify(editing).confirmContent(challenge);
        verify(theoretical).contentExists(challengeId, TestOrganizations.TEST_ORGANIZATION);
        verify(receipts).saveAndFlush(receiptCaptor.capture());
        assertThat(receiptCaptor.getValue().getEventId()).isNull();
        assertThat(receiptCaptor.getValue().getChallengeId()).isEqualTo(challengeId);
    }

    @Test
    @DisplayName("recordTheoreticalConfirmation rejects non-theoretical challenge with IllegalArgumentException")
    void recordTheoreticalConfirmationRejectsNonTheoreticalChallenge() {
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .type(ChallengeType.PRACTICAL)
                .status(ChallengeStatus.DRAFT)
                .build();

        when(receipts.existsById(challengeId)).thenReturn(false);
        when(access.findForUpdate(challengeId)).thenReturn(challenge);

        assertThatThrownBy(() -> service.recordTheoreticalConfirmation(challengeId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Content query references a non-theoretical challenge");
    }

    @Test
    @DisplayName("confirmPracticalIfAvailable returns true immediately when receipt already exists")
    void confirmPracticalIfAvailableReturnsTrueImmediatelyWhenReceiptExists() {
        when(receipts.existsById(challengeId)).thenReturn(true);

        boolean result = service.confirmPracticalIfAvailable(challengeId);

        assertThat(result).isTrue();
        verify(practical, never()).contentExists(any());
    }

    @Test
    @DisplayName("confirmPracticalIfAvailable returns false when remote practical content does not exist")
    void confirmPracticalIfAvailableReturnsFalseWhenRemoteReturnsFalse() {
        when(access.find(challengeId)).thenReturn(practicalChallenge());
        when(receipts.existsById(challengeId)).thenReturn(false);
        when(practical.contentExists(challengeId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(false);

        boolean result = service.confirmPracticalIfAvailable(challengeId);

        assertThat(result).isFalse();
        verify(receipts, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("confirmPracticalIfAvailable verifies and records practical draft confirmation")
    void confirmPracticalIfAvailableRecordsReceiptWhenRemoteReturnsTrue() {
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .type(ChallengeType.PRACTICAL)
                .status(ChallengeStatus.DRAFT)
                .build();

        when(access.find(challengeId)).thenReturn(challenge);
        when(receipts.existsById(challengeId)).thenReturn(false);
        when(practical.contentExists(challengeId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);
        when(access.findForUpdate(challengeId)).thenReturn(challenge);

        boolean result = service.confirmPracticalIfAvailable(challengeId);

        assertThat(result).isTrue();
        verify(editing).confirmContent(challenge);
        verify(receipts).saveAndFlush(receiptCaptor.capture());
        assertThat(receiptCaptor.getValue().getEventId()).isNull();
        assertThat(receiptCaptor.getValue().getChallengeId()).isEqualTo(challengeId);
    }

    private ChallengeEntity practicalChallenge() {
        return ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId).type(ChallengeType.PRACTICAL).status(ChallengeStatus.DRAFT).build();
    }

    @Test
    @DisplayName("recordPracticalConfirmation rejects non-practical challenge with IllegalArgumentException")
    void recordPracticalConfirmationRejectsNonPracticalChallenge() {
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .type(ChallengeType.THEORETICAL)
                .status(ChallengeStatus.DRAFT)
                .build();

        when(receipts.existsById(challengeId)).thenReturn(false);
        when(access.findForUpdate(challengeId)).thenReturn(challenge);

        assertThatThrownBy(() -> service.recordPracticalConfirmation(challengeId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Content query references a non-practical challenge");
    }

    @Test
    @DisplayName("isConfirmed checks receipt existence in the repository")
    void isConfirmedChecksReceiptExistence() {
        when(receipts.existsById(challengeId)).thenReturn(true);
        assertThat(service.isConfirmed(challengeId)).isTrue();

        when(receipts.existsById(challengeId)).thenReturn(false);
        assertThat(service.isConfirmed(challengeId)).isFalse();
    }
}
