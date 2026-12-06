package ar.edu.utn.frc.tup.p4.reporting.services.lives;

import ar.edu.utn.frc.tup.p4.reporting.entities.LivesBalanceSource;
import ar.edu.utn.frc.tup.p4.reporting.entities.StudentLivesBalance;

import java.time.OffsetDateTime;

/**
 * What T08 answered for one student, and when it was asked.
 *
 * @param studentId student identifier
 * @param lookup the answer: FOUND, NO_ACCOUNT or STUDENT_REJECTED
 * @param asOf instant the Backoffice asked, before the call
 */
public record LivesSeed(String studentId, LivesLookup lookup, OffsetDateTime asOf) {

    /**
     * The balance this answer stands for.
     *
     * @param courseId cohort identifier
     * @return SEED when FOUND, NO_ACCOUNT, or LOOKUP_FAILED when rejected
     */
    public StudentLivesBalance toBalance(String courseId) {
        LivesBalanceSource source = switch (lookup.status()) {
            case FOUND -> LivesBalanceSource.SEED;
            case NO_ACCOUNT -> LivesBalanceSource.NO_ACCOUNT;
            default -> LivesBalanceSource.LOOKUP_FAILED;
        };
        return new StudentLivesBalance(courseId, studentId, lookup.currentLives(), source, asOf, null, asOf);
    }
}
