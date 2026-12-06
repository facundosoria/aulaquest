package ar.edu.utn.frc.tup.p4.services;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Reaction of auctions to a student leaving a course cohort (US-8398 T03 /
 * Task-8422, DEC-014).
 */
public interface AuctionUnenrollmentService {

    /**
     * Withdraws only the given student's bids from the open auctions of the
     * cohort; every auction stays open for the other bidders. A withdrawn bid
     * stops counting at once and the student is excluded from bidding again
     * in that auction (Q-032, option 1). No release is requested: Accounting
     * releases the holds of the unenrolled student on its own with
     * {@code ACCOUNT_DEACTIVATED} ({@code tpi-market#200}). Runs inside the
     * caller's transaction, together with the event dedupe, so a repeated
     * event changes nothing.
     *
     * @param organizationId organization the event is processed under; only its
     *     auctions change
     * @param courseId identifier of the cohort the student left
     * @param studentId the unenrolled student
     * @param unenrolledAt UTC time the withdrawal took effect
     * @return number of auctions the student was withdrawn from
     */
    int withdrawStudentFromOpenAuctions(UUID organizationId, String courseId, String studentId,
                                        LocalDateTime unenrolledAt);
}
