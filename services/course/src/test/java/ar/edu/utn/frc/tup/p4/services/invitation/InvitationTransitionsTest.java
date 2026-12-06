package ar.edu.utn.frc.tup.p4.services.invitation;

import ar.edu.utn.frc.tup.p4.entities.InvitationKind;
import ar.edu.utn.frc.tup.p4.entities.InvitationStatus;
import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.events.MailEventPayloads.MailDeliveryResult;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Covers the monotone rules: events arrive late, twice and out of order. */
class InvitationTransitionsTest {

    private static final Instant INVITED = Instant.parse("2026-10-05T10:00:00Z");

    private static final Instant LATER = Instant.parse("2026-10-05T10:05:00Z");

    private static final Instant EXPIRES = Instant.parse("2026-10-08T10:00:00Z");

    private static final UUID MAIL = UUID.randomUUID();

    private StudentRoster row(InvitationStatus status) {
        return StudentRoster.builder()
                .institutionalEmail("usuario25@example.com")
                .active(true)
                .invitationStatus(status)
                .invitedAt(INVITED)
                .build();
    }

    private MailDeliveryResult result(String status, String reason, Instant occurredAt) {
        return new MailDeliveryResult(MAIL, "entry", "usuario25@example.com", status, reason, occurredAt);
    }

    // --- E2: classification -------------------------------------------------

    @Test
    void classifiesAPendingEntryAsQueuedKeepingKindAndRealExpiry() {
        StudentRoster row = row(InvitationStatus.PENDING_SEND);

        assertTrue(InvitationTransitions.classified(row, "NEW", null, EXPIRES));

        assertEquals(InvitationStatus.QUEUED, row.getInvitationStatus());
        assertEquals(InvitationKind.NEW, row.getInvitationKind());
        assertEquals(EXPIRES, row.getLinkExpiresAt());
    }

    @Test
    void ignoresARepeatedClassification() {
        StudentRoster row = row(InvitationStatus.PENDING_SEND);
        InvitationTransitions.classified(row, "NEW", null, EXPIRES);

        assertFalse(InvitationTransitions.classified(row, "NEW", null, EXPIRES));

        assertEquals(InvitationStatus.QUEUED, row.getInvitationStatus());
    }

    @Test
    void neverMovesAnAdvancedEntryBackToQueued() {
        StudentRoster row = row(InvitationStatus.SENT);

        InvitationTransitions.classified(row, "EXISTING", null, EXPIRES);

        assertEquals(InvitationStatus.SENT, row.getInvitationStatus());
        assertEquals(InvitationKind.EXISTING, row.getInvitationKind());
        assertEquals(EXPIRES, row.getLinkExpiresAt());
    }

    @Test
    void aResendTakesTheNewKindAndExpiry() {
        StudentRoster row = row(InvitationStatus.PENDING_SEND);
        row.setInvitationKind(InvitationKind.NEW);
        row.setLinkExpiresAt(INVITED);

        InvitationTransitions.classified(row, "RESUME", null, EXPIRES);

        assertEquals(InvitationKind.RESUME, row.getInvitationKind());
        assertEquals(EXPIRES, row.getLinkExpiresAt());
    }

    @Test
    void skipsAnEntryTheUsersServiceWillNotInviteKeepingTheReason() {
        StudentRoster row = row(InvitationStatus.PENDING_SEND);

        assertTrue(InvitationTransitions.classified(row, "SKIPPED", "NOT_A_STUDENT", null));

        assertEquals(InvitationStatus.SKIPPED, row.getInvitationStatus());
        assertEquals("NOT_A_STUDENT", row.getSkipReason());
    }

    @Test
    void doesNotSkipAnEntryThatAlreadyAdvanced() {
        StudentRoster row = row(InvitationStatus.SENT);

        assertFalse(InvitationTransitions.classified(row, "SKIPPED", "DEACTIVATED", null));

        assertEquals(InvitationStatus.SENT, row.getInvitationStatus());
        assertNull(row.getSkipReason());
    }

    @Test
    void ignoresAnUnknownKind() {
        StudentRoster row = row(InvitationStatus.PENDING_SEND);

        assertFalse(InvitationTransitions.classified(row, "MAYBE", null, EXPIRES));
        assertFalse(InvitationTransitions.classified(row, null, null, EXPIRES));

        assertEquals(InvitationStatus.PENDING_SEND, row.getInvitationStatus());
    }

    // --- E2: a reused link ------------------------------------------------

    @Test
    void onlyAFirstInvitationStillWaitingWithARealExpiryMayReuseALink() {
        StudentRoster resent = row(InvitationStatus.PENDING_SEND);
        resent.setLastBatchResend(true);

        assertTrue(InvitationTransitions.mayReuseALink(row(InvitationStatus.PENDING_SEND), "NEW", EXPIRES));
        assertTrue(InvitationTransitions.mayReuseALink(row(InvitationStatus.NOT_INVITED), "EXISTING", EXPIRES));
        assertFalse(InvitationTransitions.mayReuseALink(resent, "NEW", EXPIRES));
        assertFalse(InvitationTransitions.mayReuseALink(row(InvitationStatus.QUEUED), "NEW", EXPIRES));
        assertFalse(InvitationTransitions.mayReuseALink(row(InvitationStatus.PENDING_SEND), "NEW", null));
        assertFalse(InvitationTransitions.mayReuseALink(row(InvitationStatus.PENDING_SEND), "SKIPPED", EXPIRES));
    }

    @Test
    void aReusedLinkAlreadyMailedLeavesTheEntrySentAtThatMoment() {
        StudentRoster row = row(InvitationStatus.PENDING_SEND);

        assertTrue(InvitationTransitions.reusedLink(row, "NEW", EXPIRES, LATER));

        assertEquals(InvitationStatus.SENT, row.getInvitationStatus());
        assertEquals(LATER, row.getLastSentAt());
        assertEquals(InvitationKind.NEW, row.getInvitationKind());
        assertEquals(EXPIRES, row.getLinkExpiresAt());
        assertNull(row.getBounceReason());
    }

    @Test
    void aReusedLinkNeverReportedAsMailedFailsTheEntrySoItCanBeResent() {
        StudentRoster row = row(InvitationStatus.PENDING_SEND);

        assertTrue(InvitationTransitions.reusedLink(row, "EXISTING", EXPIRES, null));

        assertEquals(InvitationStatus.FAILED, row.getInvitationStatus());
        assertEquals(InvitationTransitions.REUSED_LINK_REASON, row.getBounceReason());
        assertNotNull(row.getBouncedAt());
        assertNull(row.getLastSentAt());
        assertEquals(EXPIRES, row.getLinkExpiresAt());
    }

    @Test
    void aReusedLinkNeverMovesAnEntryThatAlreadyAdvanced() {
        StudentRoster row = row(InvitationStatus.REGISTERED);

        InvitationTransitions.reusedLink(row, "NEW", EXPIRES, null);

        assertEquals(InvitationStatus.REGISTERED, row.getInvitationStatus());
        assertNull(row.getBounceReason());
    }

    @Test
    void aRealSentReportWinsOverAFailureInferredFromAReusedLink() {
        StudentRoster row = row(InvitationStatus.PENDING_SEND);
        InvitationTransitions.reusedLink(row, "NEW", EXPIRES, null);

        assertTrue(InvitationTransitions.deliveryResult(row, result("SENT", null, LATER)));

        assertEquals(InvitationStatus.SENT, row.getInvitationStatus());
        assertEquals(LATER, row.getLastSentAt());
        assertNull(row.getBounceReason());
        assertNull(row.getBouncedAt());
    }

    @Test
    void aSentReportStillNeverUndoesARealFailure() {
        StudentRoster row = row(InvitationStatus.PENDING_SEND);
        InvitationTransitions.deliveryResult(row, result("FAILED", "relay down", LATER));

        assertFalse(InvitationTransitions.deliveryResult(row, result("SENT", null, LATER)));

        assertEquals(InvitationStatus.FAILED, row.getInvitationStatus());
    }

    // --- E5: delivery result ------------------------------------------------

    @Test
    void marksAQueuedEntryAsSent() {
        StudentRoster row = row(InvitationStatus.QUEUED);

        assertTrue(InvitationTransitions.deliveryResult(row, result("SENT", null, LATER)));

        assertEquals(InvitationStatus.SENT, row.getInvitationStatus());
        assertEquals(LATER, row.getLastSentAt());
        assertEquals(MAIL, row.getLastMailEventId());
    }

    @Test
    void acceptsSentBeforeTheClassificationArrivesAndKeepsItWhenItDoes() {
        StudentRoster row = row(InvitationStatus.PENDING_SEND);

        assertTrue(InvitationTransitions.deliveryResult(row, result("SENT", null, LATER)));
        InvitationTransitions.classified(row, "NEW", null, EXPIRES);

        assertEquals(InvitationStatus.SENT, row.getInvitationStatus());
        assertEquals(InvitationKind.NEW, row.getInvitationKind());
    }

    @Test
    void ignoresARepeatedSentResult() {
        StudentRoster row = row(InvitationStatus.QUEUED);
        InvitationTransitions.deliveryResult(row, result("SENT", null, LATER));

        assertFalse(InvitationTransitions.deliveryResult(row, result("SENT", null, LATER)));
    }

    @Test
    void ignoresASentResultOnceTheStudentRegistered() {
        StudentRoster row = row(InvitationStatus.REGISTERED);

        assertFalse(InvitationTransitions.deliveryResult(row, result("SENT", null, LATER)));

        assertEquals(InvitationStatus.REGISTERED, row.getInvitationStatus());
    }

    @Test
    void ignoresAResultThatBelongsToAnEarlierInvitation() {
        StudentRoster row = row(InvitationStatus.PENDING_SEND);

        boolean changed = InvitationTransitions.deliveryResult(row, result("SENT", null, INVITED.minusSeconds(60)));

        assertFalse(changed);
        assertEquals(InvitationStatus.PENDING_SEND, row.getInvitationStatus());
    }

    @Test
    void recordsAFailureWithItsReason() {
        StudentRoster row = row(InvitationStatus.QUEUED);

        assertTrue(InvitationTransitions.deliveryResult(row, result("FAILED", "relay 550", LATER)));

        assertEquals(InvitationStatus.FAILED, row.getInvitationStatus());
        assertEquals("relay 550", row.getBounceReason());
        assertEquals(LATER, row.getBouncedAt());
    }

    @Test
    void aMailboxCanBounceAfterTheRelayAcceptedTheMail() {
        StudentRoster row = row(InvitationStatus.SENT);

        assertTrue(InvitationTransitions.deliveryResult(row, result("BOUNCED", "no such mailbox", LATER)));

        assertEquals(InvitationStatus.BOUNCED, row.getInvitationStatus());
    }

    @Test
    void aBounceIsNeverDowngradedToAFailure() {
        StudentRoster row = row(InvitationStatus.BOUNCED);

        assertFalse(InvitationTransitions.deliveryResult(row, result("FAILED", "late", LATER)));

        assertEquals(InvitationStatus.BOUNCED, row.getInvitationStatus());
    }

    @Test
    void aFailureNeverUndoesRegisteredEnrolledOrLocked() {
        for (InvitationStatus status : new InvitationStatus[] {InvitationStatus.REGISTERED,
            InvitationStatus.ENROLLED, InvitationStatus.LOCKED}) {
            StudentRoster row = row(status);

            assertFalse(InvitationTransitions.deliveryResult(row, result("FAILED", "x", LATER)));
            assertFalse(InvitationTransitions.deliveryResult(row, result("BOUNCED", "x", LATER)));

            assertEquals(status, row.getInvitationStatus());
        }
    }

    @Test
    void ignoresAnUnknownDeliveryStatus() {
        StudentRoster row = row(InvitationStatus.QUEUED);

        assertFalse(InvitationTransitions.deliveryResult(row, result("DEFERRED", null, LATER)));
        assertFalse(InvitationTransitions.deliveryResult(row, result(null, null, LATER)));

        assertEquals(InvitationStatus.QUEUED, row.getInvitationStatus());
    }

    @Test
    void truncatesAReasonThatDoesNotFitItsColumn() {
        StudentRoster row = row(InvitationStatus.QUEUED);

        InvitationTransitions.deliveryResult(row, result("FAILED", "x".repeat(400), LATER));

        assertEquals(StudentRoster.MAX_BOUNCE_REASON_LENGTH, row.getBounceReason().length());
    }

    // --- E3: student progress -----------------------------------------------

    @Test
    void registersFromAnyStatusBeforeTheStudentFinished() {
        for (InvitationStatus status : new InvitationStatus[] {InvitationStatus.NOT_INVITED,
            InvitationStatus.PENDING_SEND, InvitationStatus.QUEUED, InvitationStatus.SENT,
            InvitationStatus.FAILED, InvitationStatus.BOUNCED}) {
            StudentRoster row = row(status);

            assertTrue(InvitationTransitions.registered(row, LATER));

            assertEquals(InvitationStatus.REGISTERED, row.getInvitationStatus());
            assertEquals(LATER, row.getRegisteredAt());
        }
    }

    @Test
    void registeredBeforeSentLeavesALateSentIgnored() {
        StudentRoster row = row(InvitationStatus.QUEUED);

        InvitationTransitions.registered(row, LATER);
        boolean changed = InvitationTransitions.deliveryResult(row, result("SENT", null, LATER));

        assertFalse(changed);
        assertEquals(InvitationStatus.REGISTERED, row.getInvitationStatus());
    }

    @Test
    void neverRegistersAnEntryThatIsEnrolledLockedOrSkipped() {
        for (InvitationStatus status : new InvitationStatus[] {InvitationStatus.ENROLLED,
            InvitationStatus.LOCKED, InvitationStatus.SKIPPED}) {
            StudentRoster row = row(status);

            assertFalse(InvitationTransitions.registered(row, LATER));

            assertEquals(status, row.getInvitationStatus());
        }
    }

    @Test
    void locksAnEntryTheStudentDidNotFinish() {
        StudentRoster row = row(InvitationStatus.REGISTERED);

        assertTrue(InvitationTransitions.locked(row));

        assertEquals(InvitationStatus.LOCKED, row.getInvitationStatus());
    }

    @Test
    void neverLocksAnEnrolledStudent() {
        StudentRoster row = row(InvitationStatus.ENROLLED);

        assertFalse(InvitationTransitions.locked(row));

        assertEquals(InvitationStatus.ENROLLED, row.getInvitationStatus());
    }

    @Test
    void enrollingWinsOverEveryStatusAndIsIdempotent() {
        for (InvitationStatus status : InvitationStatus.values()) {
            StudentRoster row = row(status);

            InvitationTransitions.enrolled(row);

            assertEquals(InvitationStatus.ENROLLED, row.getInvitationStatus());
            assertFalse(InvitationTransitions.enrolled(row));
        }
    }
}
