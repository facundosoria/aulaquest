package ar.edu.utn.frc.tup.p4.services.studentRoster;

import ar.edu.utn.frc.tup.p4.clients.UsersProfileClient;
import ar.edu.utn.frc.tup.p4.dtos.StudentRosterEntryDto;
import ar.edu.utn.frc.tup.p4.dtos.external.UserBatchRosterResponseDto;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Names of the people listed in a roster. The roster stores only emails, so the
 * names come from the accounts users-service holds for those emails: an email
 * without an account has no name. Users failing never stops the listing.
 */
@Component
public class StudentRosterNames {

    /** Logger instance for the names lookup. */
    private static final Logger LOGGER = LoggerFactory.getLogger(StudentRosterNames.class);

    /** Reads the organization that owns a cohort. */
    private final CourseCohortRepository cohortRepository;

    /** Reads the accounts behind a batch of emails. */
    private final UsersProfileClient profileClient;

    /**
     * Creates the component.
     * @param cohorts reads the organization that owns a cohort
     * @param profiles reads the accounts behind a batch of emails
     */
    public StudentRosterNames(CourseCohortRepository cohorts, UsersProfileClient profiles) {
        this.cohortRepository = cohorts;
        this.profileClient = profiles;
    }

    /**
     * Completes the entries that carry no name with the name of their account.
     * @param courseCohortId Course Cohort identifier
     * @param entries roster entries of one page
     */
    public void fillMissing(UUID courseCohortId, List<StudentRosterEntryDto> entries) {
        List<String> emails = entries.stream()
                .filter(this::hasNoName)
                .map(StudentRosterEntryDto::getInstitutionalEmail)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (emails.isEmpty()) {
            return;
        }
        Map<String, UserBatchRosterResponseDto> accounts = accountsByEmail(courseCohortId, emails);
        for (StudentRosterEntryDto entry : entries) {
            if (hasNoName(entry) && entry.getInstitutionalEmail() != null) {
                applyName(entry, accounts.get(key(entry.getInstitutionalEmail())));
            }
        }
    }

    /**
     * Names of the accounts behind the emails of a cohort roster, in one lookup.
     * @param courseCohortId Course Cohort identifier
     * @param emails institutional emails of the roster
     * @return names by lowercase email; an email without an account is absent
     */
    public Map<String, PersonName> namesByEmail(UUID courseCohortId, Collection<String> emails) {
        List<String> distinct = emails.stream().filter(Objects::nonNull).distinct().toList();
        if (distinct.isEmpty()) {
            return Map.of();
        }
        Map<String, PersonName> names = new HashMap<>();
        accountsByEmail(courseCohortId, distinct).forEach((email, account) -> {
            PersonName name = nameOf(account);
            if (name != null) {
                names.put(email, name);
            }
        });
        return names;
    }

    /**
     * Name of a person as Users holds it.
     * @param firstName first names, or the whole name when Users answered only that
     * @param lastName last names, or null
     */
    public record PersonName(String firstName, String lastName) {
    }

    /**
     * Lowercase key the names are looked up by.
     * @param email institutional email, in any case
     * @return the key of that email
     */
    public static String key(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private Map<String, UserBatchRosterResponseDto> accountsByEmail(UUID courseCohortId, List<String> emails) {
        Map<String, UserBatchRosterResponseDto> accounts = new HashMap<>();
        try {
            UUID organizationId = organizationOf(courseCohortId);
            if (organizationId == null) {
                return accounts;
            }
            for (UserBatchRosterResponseDto account : profileClient.fetchProfilesByEmails(emails, organizationId)) {
                if (account != null && account.email() != null) {
                    accounts.put(key(account.email()), account);
                }
            }
        } catch (RuntimeException ex) {
            LOGGER.warn("Roster names unavailable, the listing goes without them: {}", ex.getMessage());
        }
        return accounts;
    }

    private void applyName(StudentRosterEntryDto entry, UserBatchRosterResponseDto account) {
        PersonName name = nameOf(account);
        if (name != null) {
            entry.setFirstName(name.firstName());
            entry.setLastName(name.lastName());
        }
    }

    private PersonName nameOf(UserBatchRosterResponseDto account) {
        if (account == null) {
            return null;
        }
        if (isBlank(account.firstName()) && isBlank(account.lastName())) {
            // Users answered only the composed name: it is shown whole.
            return isBlank(account.fullName()) ? null : new PersonName(account.fullName().trim(), null);
        }
        return new PersonName(account.firstName(), account.lastName());
    }

    private UUID organizationOf(UUID courseCohortId) {
        return cohortRepository.findOrganizationIdById(courseCohortId).orElse(null);
    }

    private boolean hasNoName(StudentRosterEntryDto entry) {
        return isBlank(entry.getFirstName()) && isBlank(entry.getLastName());
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

}
