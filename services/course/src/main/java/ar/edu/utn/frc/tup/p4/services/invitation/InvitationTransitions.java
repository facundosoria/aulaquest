package ar.edu.utn.frc.tup.p4.services.invitation;

import ar.edu.utn.frc.tup.p4.entities.InvitationKind;
import ar.edu.utn.frc.tup.p4.entities.InvitationStatus;
import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.events.MailEventPayloads.MailDeliveryResult;

import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;

/**
 * The only place that decides how an event moves the invitation of a roster
 * entry. Events arrive late, twice and out of order, so every rule is
 * monotone: a status moves forward and never back, and an event that does not
 * apply changes nothing. Each method returns whether it changed the entry.
 */
public final class InvitationTransitions {

    /** Reason shown for an entry that got a reused link and no mail. */
    public static final String REUSED_LINK_REASON =
            "Ya tenía un enlace vigente y no se envió un correo nuevo: reenviá la invitación";

    /** Statuses in which the users service has not answered yet. */
    private static final Set<InvitationStatus> AWAITING_CLASSIFICATION =
            EnumSet.of(InvitationStatus.NOT_INVITED, InvitationStatus.PENDING_SEND);

    /** Statuses in which a mail can still be reported as sent. */
    private static final Set<InvitationStatus> AWAITING_DELIVERY =
            EnumSet.of(InvitationStatus.PENDING_SEND, InvitationStatus.QUEUED);

    /** Statuses a mail failure can still reach. */
    private static final Set<InvitationStatus> MAY_FAIL = EnumSet.of(
            InvitationStatus.PENDING_SEND, InvitationStatus.QUEUED, InvitationStatus.SENT);

    /** Statuses a bounce can still reach, even after the relay accepted it. */
    private static final Set<InvitationStatus> MAY_BOUNCE = EnumSet.of(
            InvitationStatus.PENDING_SEND, InvitationStatus.QUEUED, InvitationStatus.SENT,
            InvitationStatus.FAILED);

    /** Statuses from which the student can confirm the email. */
    private static final Set<InvitationStatus> MAY_REGISTER = EnumSet.of(
            InvitationStatus.NOT_INVITED, InvitationStatus.PENDING_SEND, InvitationStatus.QUEUED,
            InvitationStatus.SENT, InvitationStatus.FAILED, InvitationStatus.BOUNCED);

    /** Statuses that can still lock: whatever the student has not finished. */
    private static final Set<InvitationStatus> MAY_LOCK = EnumSet.of(
            InvitationStatus.NOT_INVITED, InvitationStatus.PENDING_SEND, InvitationStatus.QUEUED,
            InvitationStatus.SENT, InvitationStatus.FAILED, InvitationStatus.BOUNCED,
            InvitationStatus.REGISTERED);

    /** The users service wrote this kind when it will not invite the entry. */
    private static final String SKIPPED_KIND = "SKIPPED";

    private InvitationTransitions() {
    }

    /**
     * Applies how the users service classified the entry.
     * @param row roster entry the answer is about
     * @param kind EXISTING, NEW, RESUME or SKIPPED
     * @param reason why the entry is skipped, absent otherwise
     * @param expiresAt real expiry of the link, absent for a skipped entry
     * @return true when the entry changed
     */
    public static boolean classified(StudentRoster row, String kind, String reason, Instant expiresAt) {
        if (SKIPPED_KIND.equals(kind)) {
            return skip(row, reason);
        }
        InvitationKind parsed = parseKind(kind);
        if (parsed == null) {
            return false;
        }
        boolean changed = false;
        if (AWAITING_CLASSIFICATION.contains(row.getInvitationStatus())) {
            row.setInvitationStatus(InvitationStatus.QUEUED);
            changed = true;
        }
        // Una fila que ya avanzo solo completa lo que le falta: nunca retrocede a QUEUED.
        if (row.getInvitationKind() == null || changed) {
            row.setInvitationKind(parsed);
            changed = true;
        }
        if (expiresAt != null && (row.getLinkExpiresAt() == null || changed)) {
            row.setLinkExpiresAt(expiresAt);
            changed = true;
        }
        return changed;
    }

    /**
     * Tells whether the answer to a first invitation could reuse a live link.
     * @param row roster entry the answer is about
     * @param kind kind written by the users service
     * @param expiresAt real expiry of the link
     * @return true when an earlier entry may hold the same link
     */
    public static boolean mayReuseALink(StudentRoster row, String kind, Instant expiresAt) {
        return expiresAt != null && !row.isLastBatchResend()
                && AWAITING_CLASSIFICATION.contains(row.getInvitationStatus())
                && parseKind(kind) != null;
    }

    /**
     * Applies an answer that reused the live link of an earlier entry.
     * @param row roster entry the answer is about
     * @param kind EXISTING, NEW or RESUME
     * @param expiresAt real expiry of the reused link
     * @param earlierSentAt when that link was mailed, null if never reported
     * @return true when the entry changed
     */
    public static boolean reusedLink(StudentRoster row, String kind, Instant expiresAt, Instant earlierSentAt) {
        if (!mayReuseALink(row, kind, expiresAt)) {
            return classified(row, kind, null, expiresAt);
        }
        // No mail goes out for a reused link, so QUEUED would wait forever.
        // Mailed before: the student holds it. Never reported: fail it so the
        // professor resends, which issues and mails a new link.
        row.setInvitationKind(parseKind(kind));
        row.setLinkExpiresAt(expiresAt);
        if (earlierSentAt == null) {
            row.setInvitationStatus(InvitationStatus.FAILED);
            row.setBouncedAt(Instant.now());
            row.setBounceReason(REUSED_LINK_REASON);
        } else {
            row.setInvitationStatus(InvitationStatus.SENT);
            row.setLastSentAt(earlierSentAt);
        }
        return true;
    }

    /**
     * Applies what Notifications reported about the mail.
     * @param row roster entry the mail belongs to
     * @param result delivery result reported by Notifications
     * @return true when the entry changed
     */
    public static boolean deliveryResult(StudentRoster row, MailDeliveryResult result) {
        Instant occurredAt = result.occurredAt();
        if (isFromAnEarlierInvitation(row, occurredAt)) {
            return false;
        }
        InvitationStatus current = row.getInvitationStatus();
        String reason = result.reason();
        boolean changed = switch (String.valueOf(result.status())) {
            case "SENT" -> sent(row, current, occurredAt);
            case "FAILED" -> failed(row, current, InvitationStatus.FAILED, MAY_FAIL, reason, occurredAt);
            case "BOUNCED" -> failed(row, current, InvitationStatus.BOUNCED, MAY_BOUNCE, reason, occurredAt);
            default -> false;
        };
        if (changed) {
            row.setLastMailEventId(result.mailEventId());
        }
        return changed;
    }

    /**
     * Applies that the student confirmed the email.
     * @param row roster entry of the student
     * @param occurredAt moment the email was confirmed
     * @return true when the entry changed
     */
    public static boolean registered(StudentRoster row, Instant occurredAt) {
        if (!MAY_REGISTER.contains(row.getInvitationStatus())) {
            return false;
        }
        row.setInvitationStatus(InvitationStatus.REGISTERED);
        row.setRegisteredAt(occurredAt != null ? occurredAt : Instant.now());
        return true;
    }

    /**
     * Applies that the student ran out of attempts to enter the course code.
     * @param row roster entry of the student
     * @return true when the entry changed
     */
    public static boolean locked(StudentRoster row) {
        if (!MAY_LOCK.contains(row.getInvitationStatus())) {
            return false;
        }
        row.setInvitationStatus(InvitationStatus.LOCKED);
        return true;
    }

    /**
     * Applies that the student is enrolled. Enrolling wins over everything but itself.
     * @param row roster entry of the student
     * @return true when the entry changed
     */
    public static boolean enrolled(StudentRoster row) {
        if (row.getInvitationStatus() == InvitationStatus.ENROLLED) {
            return false;
        }
        row.setInvitationStatus(InvitationStatus.ENROLLED);
        return true;
    }

    private static boolean skip(StudentRoster row, String reason) {
        if (!AWAITING_CLASSIFICATION.contains(row.getInvitationStatus())) {
            return false;
        }
        row.setInvitationStatus(InvitationStatus.SKIPPED);
        row.setSkipReason(truncate(reason, StudentRoster.MAX_SKIP_REASON_LENGTH));
        return true;
    }

    private static boolean sent(StudentRoster row, InvitationStatus current, Instant occurredAt) {
        boolean inferredUnsent = current == InvitationStatus.FAILED
                && REUSED_LINK_REASON.equals(row.getBounceReason());
        if (!AWAITING_DELIVERY.contains(current) && !inferredUnsent) {
            return false;
        }
        if (inferredUnsent) {
            // Inferred from a reused link: a real report of the mail wins.
            row.setBouncedAt(null);
            row.setBounceReason(null);
        }
        row.setInvitationStatus(InvitationStatus.SENT);
        row.setLastSentAt(occurredAt != null ? occurredAt : Instant.now());
        return true;
    }

    private static boolean failed(StudentRoster row, InvitationStatus current, InvitationStatus target,
                                  Set<InvitationStatus> allowedFrom, String reason, Instant occurredAt) {
        if (!allowedFrom.contains(current)) {
            return false;
        }
        row.setInvitationStatus(target);
        row.setBouncedAt(occurredAt != null ? occurredAt : Instant.now());
        row.setBounceReason(truncate(reason, StudentRoster.MAX_BOUNCE_REASON_LENGTH));
        return true;
    }

    /**
     * A resend starts a new invitation, so a result older than it belongs to
     * the previous mail and must not decide the state of the new one.
     * @param row entry the result is about
     * @param occurredAt moment the result happened
     * @return true when the result predates the current invitation
     */
    private static boolean isFromAnEarlierInvitation(StudentRoster row, Instant occurredAt) {
        return row.getInvitedAt() != null && occurredAt != null && occurredAt.isBefore(row.getInvitedAt());
    }

    private static InvitationKind parseKind(String kind) {
        try {
            return kind == null ? null : InvitationKind.valueOf(kind);
        } catch (IllegalArgumentException unknown) {
            return null;
        }
    }

    private static String truncate(String text, int maxLength) {
        if (text == null) {
            return null;
        }
        return text.length() <= maxLength ? text : text.substring(0, maxLength);
    }
}
