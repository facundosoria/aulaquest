package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.dtos.FieldValidationErrorDto;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortStreakSettings;
import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.exceptions.FieldValidationException;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortStreakSettingsRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Keeps the streak settings of each cohort (issue #244) and hands them to the
 * challenge engine. A cohort is always looked up within the caller's
 * organization, so another organization answers the same 404 as a missing
 * cohort. A cohort never saved answers the defaults.
 */
@Service
public class CohortStreakSettingsService {

    /** Cohorts, scoped to the caller's organization. */
    private final CourseCohortRepository cohorts;
    /** Saved settings, by cohort. */
    private final CourseCohortStreakSettingsRepository saved;
    /** Membership of the caller in a cohort. */
    private final CohortMembershipResolver memberships;
    /** Caller of the request. */
    private final CurrentUserProvider users;
    /** Clock of the institution. */
    private final Clock institutionClock;
    /** Zone of a cohort never saved. */
    private final String defaultZone;

    /**
     * @param cohortRepository cohorts, scoped to the organization
     * @param settingsRepository saved settings
     * @param membershipResolver membership of the caller in a cohort
     * @param currentUserProvider caller of the request
     * @param clock clock of the institution
     * @param defaultTimezone zone of a cohort never saved
     */
    public CohortStreakSettingsService(
            CourseCohortRepository cohortRepository,
            CourseCohortStreakSettingsRepository settingsRepository,
            CohortMembershipResolver membershipResolver,
            CurrentUserProvider currentUserProvider,
            Clock clock,
            @Value("${app.streak-settings.default-timezone:${app.attendance.zone-id:America/Argentina/Cordoba}}") String defaultTimezone) {
        this.cohorts = cohortRepository;
        this.saved = settingsRepository;
        this.memberships = membershipResolver;
        this.users = currentUserProvider;
        this.institutionClock = clock;
        this.defaultZone = defaultTimezone;
    }

    /**
     * Settings for the challenge engine, which reads with a service token.
     *
     * @param cohortId cohort identifier
     * @return the saved settings or the defaults
     */
    @Transactional(readOnly = true)
    public StreakSettings getForService(UUID cohortId) {
        findActive(cohortId);
        return settingsOf(cohortId);
    }

    /**
     * Settings for whoever belongs to the cohort, students and read-only
     * teachers included, and for the platform ADMIN.
     *
     * @param cohortId cohort identifier
     * @return the saved settings or the defaults
     */
    @Transactional(readOnly = true)
    public StreakSettings get(UUID cohortId) {
        assertCanRead(cohortId);
        findActive(cohortId);
        return settingsOf(cohortId);
    }

    /**
     * Replaces the settings of a cohort; the last save wins. They apply to the
     * attempts graded from now on.
     *
     * @param cohortId cohort identifier
     * @param settings the whole settings
     * @return what was saved
     */
    @Transactional
    public StreakSettings update(UUID cohortId, StreakSettings settings) {
        assertCanConfigure(cohortId);
        CourseCohort cohort = findActive(cohortId);
        if (cohort.getStatus() == CohortStatus.ARCHIVED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "An archived Course Cohort cannot be edited");
        }
        List<FieldValidationErrorDto> violations = settings.violations();
        if (!violations.isEmpty()) {
            throw new FieldValidationException(violations);
        }
        CourseCohortStreakSettings row = saved.findById(cohortId)
                .orElseGet(() -> new CourseCohortStreakSettings(cohortId));
        row.apply(settings, users.getUserId(), LocalDateTime.now(institutionClock));
        return saved.save(row).toSettings();
    }

    /**
     * The permission says who may read a cohort at all; the membership limits
     * it to the cohorts the caller belongs to.
     *
     * @param cohortId cohort identifier
     */
    private void assertCanRead(UUID cohortId) {
        if (!memberships.getMembership(cohortId).isCanRead()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, CohortMembershipResolver.FORBIDDEN_MESSAGE);
        }
    }

    /**
     * Only who may configure the cohort changes them from the front.
     *
     * @param cohortId cohort identifier
     */
    private void assertCanConfigure(UUID cohortId) {
        if (!memberships.getMembership(cohortId).isCanWrite()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, CohortMembershipResolver.FORBIDDEN_MESSAGE);
        }
    }

    private StreakSettings settingsOf(UUID cohortId) {
        return saved.findById(cohortId)
                .map(CourseCohortStreakSettings::toSettings)
                .orElseGet(() -> StreakSettings.defaults(defaultZone));
    }

    private CourseCohort findActive(UUID cohortId) {
        return cohorts.findByIdAndActiveTrue(cohortId).orElseThrow(() ->
                new CourseException(HttpStatus.NOT_FOUND, CourseErrorCodeDto.COURSE_COHORT_NOT_FOUND,
                        "Course Cohort not found"));
    }
}
