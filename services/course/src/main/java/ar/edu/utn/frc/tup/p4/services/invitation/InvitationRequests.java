package ar.edu.utn.frc.tup.p4.services.invitation;

import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CohortInvitationsRequested;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.InvitationEntry;
import ar.edu.utn.frc.tup.p4.events.CourseEventTypes;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortInvitationRules;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortSettingsValidator;

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Builds the invitations request of one batch. The first publication and every
 * retry go through here, so a retry carries exactly what the first one did.
 */
public final class InvitationRequests {

    private InvitationRequests() {
    }

    /**
     * Builds the request for a batch of roster entries.
     * @param cohort cohort the entries belong to, with its course loaded
     * @param batchId stable identifier of the batch
     * @param resend whether the batch asks to replace links already sent
     * @param rows roster entries of the batch
     * @return the payload of COHORT_INVITATIONS_REQUESTED
     */
    public static CohortInvitationsRequested create(CourseCohort cohort, UUID batchId,
                                                    boolean resend, Collection<StudentRoster> rows) {
        List<InvitationEntry> entries = rows.stream()
                .map(row -> new InvitationEntry(row.getId(), row.getInstitutionalEmail()))
                .toList();
        long ttlSeconds = CohortInvitationRules.from(cohort.getSettings()).linkTtl().toSeconds();
        return new CohortInvitationsRequested(
                batchId, cohort.getId(), courseName(cohort), ttlSeconds, resend, entries);
    }

    /**
     * Derives the event identifier from the batch, so publishing the same batch
     * again is the same event and the users service applies it once.
     * @param batchId stable identifier of the batch
     * @return the identifier every publication of the batch carries
     */
    public static UUID eventId(UUID batchId) {
        String seed = CourseEventTypes.COHORT_INVITATIONS_REQUESTED + ":" + batchId;
        return UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * The name students know the course by: the display name of the cohort, or
     * the name of the course.
     * @param cohort cohort with its course loaded
     * @return the name to show
     */
    public static String courseName(CourseCohort cohort) {
        Map<String, Object> settings = cohort.getSettings();
        Object displayName = settings == null ? null : settings.get(CohortSettingsValidator.DISPLAY_NAME_KEY);
        if (displayName instanceof String text && !text.isBlank()) {
            return text;
        }
        return cohort.getCourseBase().getName();
    }
}
