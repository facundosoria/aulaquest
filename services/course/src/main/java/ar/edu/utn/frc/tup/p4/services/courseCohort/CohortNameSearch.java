package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.clients.UsersDirectoryClient;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Searches the people of a cohort by name. Courses stores no names: they live
 * in users-service, which answers the accounts whose name matches, and the
 * cohort listings keep the rows of those emails.
 */
@Component
@RequiredArgsConstructor
public class CohortNameSearch {

    /** Reads the organization that owns a cohort. */
    private final CourseCohortRepository cohortRepository;

    /** Searches the accounts of an organization by name. */
    private final UsersDirectoryClient directoryClient;

    /**
     * Lists the emails of the accounts whose name matches the term, in the
     * organization of the cohort.
     * @param courseCohortId Course Cohort identifier
     * @param search term typed by the caller
     * @return lowercase emails, empty when nobody matches or Users did not answer
     */
    public List<String> emailsMatching(UUID courseCohortId, String search) {
        return matching(courseCohortId, search).emails();
    }

    /**
     * Lists the emails and the ids of the accounts whose name matches the term, in the
     * organization of the cohort. The ids find the people Courses keeps no email for.
     * @param courseCohortId Course Cohort identifier
     * @param search term typed by the caller
     * @return the matching accounts, none when nobody matches or Users did not answer
     */
    public UsersDirectoryClient.Matches matching(UUID courseCohortId, String search) {
        if (search == null || search.isBlank()) {
            return UsersDirectoryClient.Matches.NONE;
        }
        return cohortRepository.findOrganizationIdById(courseCohortId)
                .map(organizationId -> directoryClient.search(search, organizationId))
                .orElse(UsersDirectoryClient.Matches.NONE);
    }
}
