package ar.edu.utn.frc.tup.p4.services.enrollment;

import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import ar.edu.utn.frc.tup.p4.services.invitation.InvitationTransitions;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.Optional;
import java.util.UUID;

/**
 * Matches a student against the cohort roster. The first student that claims a
 * free entry takes it for good, which stops somebody else from later enrolling
 * as that student. The entry is matched by institutional email when the caller
 * knows it, and by student number otherwise: roster-membership answers by
 * email, so that is the key that must decide, with the number as a fallback.
 */
@Service
public class RosterClaimResolver {

    /** Persistence repository for student roster entries. */
    private final StudentRosterRepository studentRosterRepository;

    /** Outcome of matching a declared student number against the roster. */
    public enum Claim {

        /** The student holds the roster entry, so the enrollment is validated. */
        CLAIMED,

        /** The number is not in the roster; a professor has to decide. */
        NOT_LISTED,

        /** The number is already owned by a different student. */
        TAKEN_BY_OTHER
    }

    /**
     * Resolved number; prefers the value declared by the student.
     *
     * @param claim outcome of matching the student number against the roster
     * @param studentNumber resolved student number
     */
    public record Resolution(Claim claim, String studentNumber) {
    }

    /**
     * Creates the roster claim resolver.
     * @param rosters persistence for student roster entries
     */
    public RosterClaimResolver(StudentRosterRepository rosters) {
        this.studentRosterRepository = rosters;
    }

    /**
     * Resolves the roster entry, returning a conflict instead of throwing.
     * @param cohortId Course Cohort identifier
     * @param studentNumber student number declared by the student
     * @param institutionalEmail email known by the users service, may be null
     * @param studentId student being enrolled
     * @return outcome of the roster match
     */
    public Claim claim(UUID cohortId, String studentNumber,
                       String institutionalEmail, UUID studentId) {
        return resolveAndClaim(cohortId, studentNumber, institutionalEmail, studentId).claim();
    }

    /**
     * Resolves and claims a roster entry retaining student number if omitted.
     * @param cohortId Course Cohort identifier
     * @param studentNumber student number declared by student, if any
     * @param institutionalEmail email known by users, may be null
     * @param studentId student being enrolled
     * @return claim outcome and the best available student number
     */
    public Resolution resolveAndClaim(UUID cohortId, String studentNumber,
                                      String institutionalEmail, UUID studentId) {
        Optional<StudentRoster> entry = findEntry(cohortId, studentNumber, institutionalEmail);
        if (entry.isEmpty()) {
            return new Resolution(Claim.NOT_LISTED, studentNumber);
        }

        StudentRoster rosterEntry = entry.get();
        UUID owner = rosterEntry.getStudentId();
        if (owner == null) {
            rosterEntry.claimBy(studentId);
            return new Resolution(claimed(rosterEntry), preferredStudentNumber(studentNumber, rosterEntry));
        }
        Claim claim = owner.equals(studentId) ? claimed(rosterEntry) : Claim.TAKEN_BY_OTHER;
        return new Resolution(claim, preferredStudentNumber(studentNumber, rosterEntry));
    }

    private String preferredStudentNumber(String declaredNumber, StudentRoster rosterEntry) {
        if (StringUtils.hasText(declaredNumber)) {
            return declaredNumber.trim();
        }
        return StringUtils.hasText(rosterEntry.getStudentNumber())
                ? rosterEntry.getStudentNumber().trim() : null;
    }

    /**
     * A student who claims the entry is enrolled, whatever way they came in, so
     * its invitation stops being pending and nobody is alerted about it.
     * @param rosterEntry entry the student holds
     * @return the claim outcome
     */
    private Claim claimed(StudentRoster rosterEntry) {
        InvitationTransitions.enrolled(rosterEntry);
        studentRosterRepository.save(rosterEntry);
        return Claim.CLAIMED;
    }

    /**
     * Resolves the roster entry without an email, for the HTTP path where the
     * student declares the number and nobody asked us about the email.
     * @param cohortId Course Cohort identifier
     * @param studentNumber student number declared by the student
     * @param studentId student being enrolled
     * @return outcome of the roster match
     */
    public Claim claim(UUID cohortId, String studentNumber, UUID studentId) {
        return claim(cohortId, studentNumber, null, studentId);
    }

    /**
     * Looks the entry up by email first and falls back to the number.
     * @param cohortId Course Cohort identifier
     * @param studentNumber declared student number
     * @param institutionalEmail email known by users, may be null or blank
     * @return the roster entry if either key matches
     */
    private Optional<StudentRoster> findEntry(UUID cohortId, String studentNumber,
                                              String institutionalEmail) {
        if (StringUtils.hasText(institutionalEmail)) {
            Optional<StudentRoster> byEmail = studentRosterRepository
                    .findByCourseCohortIdAndInstitutionalEmailIgnoreCaseAndActiveTrue(
                            cohortId, institutionalEmail.trim());
            if (byEmail.isPresent()) {
                return byEmail;
            }
        }
        return StringUtils.hasText(studentNumber)
                ? studentRosterRepository.findByCourseCohortIdAndStudentNumberAndActiveTrue(cohortId, studentNumber)
                : Optional.empty();
    }
}
