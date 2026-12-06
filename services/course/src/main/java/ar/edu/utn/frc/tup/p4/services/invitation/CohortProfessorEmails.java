package ar.edu.utn.frc.tup.p4.services.invitation;

import ar.edu.utn.frc.tup.p4.clients.UsersProfileClient;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Finds the professors of a cohort who can act on its invitations, with the
 * email to write to. The users service only returns the email to some
 * callers, so one that cannot be read is skipped and logged instead of
 * stopping the alert for the rest.
 */
@Component
public class CohortProfessorEmails {

    /** Professor roles that can act on the invitations of a cohort. */
    private static final List<CohortProfessorRole> RECIPIENT_ROLES =
            List.of(CohortProfessorRole.GESTOR, CohortProfessorRole.PROFESSOR);

    /** Records the professors that cannot be mailed. */
    private static final Logger LOG = LoggerFactory.getLogger(CohortProfessorEmails.class);

    /** Professor assignments. */
    private final CourseCohortProfessorRepository professorRepository;

    /** Reads the email of a professor from the users service. */
    private final UsersProfileClient profileClient;

    /**
     * Creates the directory.
     * @param professors professor assignments
     * @param profiles reads the email of a professor
     */
    public CohortProfessorEmails(CourseCohortProfessorRepository professors, UsersProfileClient profiles) {
        this.professorRepository = professors;
        this.profileClient = profiles;
    }

    /**
     * Looks up the professors with write access whose email can be read.
     * @param cohortId cohort whose professors are looked up
     * @return professor ids with the email to write to
     */
    public Map<UUID, String> of(UUID cohortId) {
        Map<UUID, String> recipients = new LinkedHashMap<>();
        for (CourseCohortProfessor assignment : professorRepository
                .findByCourseCohortIdAndRoleInAndActiveTrue(cohortId, RECIPIENT_ROLES)) {
            UUID professorId = assignment.getProfessorId();
            if (recipients.containsKey(professorId)) {
                continue;
            }
            try {
                profileClient.fetchEmail(professorId.toString(),
                                assignment.getCourseCohort().getOrganizationId())
                        .ifPresentOrElse(email -> recipients.put(professorId, email),
                                () -> LOG.warn("Professor {} has no email available to alert", professorId));
            } catch (RuntimeException failure) {
                LOG.warn("Could not read the email of professor {}: {}", professorId, failure.getMessage());
            }
        }
        return recipients;
    }
}
