package ar.edu.utn.frc.tup.p4.events;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Payload contracts for events published to courses.events. */
@SuppressWarnings({"PMD.AvoidDuplicateLiterals", "PMD.CommentSize"})
public interface CourseEventPayloads {

    // userIds: who the Notifications bell addresses (the active staff), as a list
    // because the activation is one fact for every consumer, not one per person.
    public record CourseCohortActivated(
            UUID courseCohortId,
            UUID courseBaseId,
            UUID institutionId,
            LocalDate startDate,
            LocalDate endDate,
            UUID actorId,
            List<UUID> userIds) {

        /**
         * Backward-compatible constructor when the recipients are not provided.
         *
         * @param cohortId the cohort id
         * @param baseId the course base id
         * @param instId the institution id
         * @param start start date
         * @param end end date
         * @param actor user who activated the cohort, or null
         */
        public CourseCohortActivated(
                UUID cohortId,
                UUID baseId,
                UUID instId,
                LocalDate start,
                LocalDate end,
                UUID actor) {
            this(cohortId, baseId, instId, start, end, actor, List.of());
        }

        /**
         * Backward-compatible constructor when actor is not provided.
         *
         * @param cohortId the cohort id
         * @param baseId the course base id
         * @param instId the institution id
         * @param start start date
         * @param end end date
         */
        public CourseCohortActivated(
                UUID cohortId,
                UUID baseId,
                UUID instId,
                LocalDate start,
                LocalDate end) {
            this(cohortId, baseId, instId, start, end, null, List.of());
        }
    }

    // Full snapshot: a consumer keeps the one with the latest snapshotAt.
    public record CourseCohortCalibrationDue(
            UUID courseCohortId,
            UUID courseBaseId,
            LocalDate startDate,
            boolean aiEnabled,
            Instant aiRequestedAt,
            boolean active,
            String timeZone,
            List<UUID> titularProfessorIds,
            UUID createdByUserId,
            Instant snapshotAt) {
    }

    public record StudentEnrolled(
            UUID enrollmentId,
            UUID courseCohortId,
            UUID studentId,
            String validationType,
            Instant enrolledAt) {

        /**
         * @return alias for studentId matching notification schema.
         */
        @JsonProperty("user_id")
        public UUID userId() {
            return studentId;
        }
    }

    // E1: the emails of one roster batch to invite. A retry reuses batchId.
    public record CohortInvitationsRequested(
            UUID batchId,
            UUID courseCohortId,
            String courseName,
            long linkTtlSeconds,
            boolean resend,
            List<InvitationEntry> entries) {
    }

    public record InvitationEntry(
            UUID rosterEntryId,
            String email) {
    }

    public record StudentUnenrolled(
            UUID enrollmentId,
            UUID courseCohortId,
            UUID studentId,
            String reason,
            UUID performedByUserId,
            Instant unenrolledAt) {

        /**
         * @return alias for studentId matching notification schema.
         */
        @JsonProperty("user_id")
        public UUID userId() {
            return studentId;
        }

        /**
         * @return alias for performedByUserId matching notification schema.
         */
        @JsonProperty("actor_id")
        public UUID actorId() {
            return performedByUserId;
        }
    }

    public record StudentGroupChanged(
            UUID enrollmentId,
            UUID courseCohortId,
            UUID studentId,
            List<UUID> previousGroupIds,
            UUID targetGroupId,
            UUID changedByUserId,
            Instant changedAt) {
    }

    // A logically deactivated cohort: the API answers 404 for it from now on,
    // so read models such as Backoffice's must stop listing it.
    public record CourseCohortDeactivated(
            UUID courseCohortId,
            UUID courseBaseId,
            UUID actorId,
            Instant deactivatedAt) {
    }

    // userIds: who the Notifications bell addresses (the active staff and the
    // enrolled students), as a list for the same reason as the activation.
    public record CourseCohortArchived(
            UUID courseCohortId,
            UUID courseBaseId,
            UUID actorId,
            List<UUID> userIds,
            Instant archivedAt,
            Map<String, Long> finalAcademicStatusCounts,
            long validatedEnrollments) {

        /**
         * Compact constructor ensuring immutable copies of collections.
         */
        @SuppressWarnings("PMD.UnusedAssignment")
        public CourseCohortArchived {
            userIds = userIds != null ? List.copyOf(userIds) : List.of();
            finalAcademicStatusCounts = finalAcademicStatusCounts != null
                    ? Map.copyOf(finalAcademicStatusCounts)
                    : Map.of();
        }

        /**
         * Backward-compatible constructor when the recipients are not provided.
         *
         * @param cohortId the cohort id
         * @param baseId the course base id
         * @param actor user who archived the cohort, or null
         * @param at the archived timestamp
         */
        public CourseCohortArchived(UUID cohortId, UUID baseId, UUID actor, Instant at) {
            this(cohortId, baseId, actor, List.of(), at, Map.of(), 0L);
        }

        /**
         * Backward-compatible constructor when the observer only needs the cohort and base ids.
         *
         * @param cohortId the cohort id
         * @param baseId the course base id
         * @param actor user who archived the cohort, or null
         * @param recipientIds recipient list
         * @param at the archived timestamp
         */
        public CourseCohortArchived(UUID cohortId, UUID baseId, UUID actor, List<UUID> recipientIds, Instant at) {
            this(cohortId, baseId, actor, recipientIds, at, Map.of(), 0L);
        }

        /**
         * Backward-compatible constructor when actor is not provided.
         *
         * @param cohortId the cohort id
         * @param baseId the course base id
         * @param at the archived timestamp
         */
        public CourseCohortArchived(UUID cohortId, UUID baseId, Instant at) {
            this(cohortId, baseId, null, List.of(), at, Map.of(), 0L);
        }
    }

    // Payload for COURSE_COHORT_AI_TOGGLED published when ai_enabled changes.
    public record CourseCohortAiToggled(
            UUID courseCohortId,
            boolean aiEnabled,
            Instant changedAt) {
    }

    public record ProfessorAssigned(
            UUID courseCohortId,
            UUID courseBaseId,
            UUID professorId,
            String role,
            UUID assignedByUserId,
            Instant assignedAt) {

        /**
         * @return alias for professorId matching notification schema.
         */
        @JsonProperty("user_id")
        public UUID userId() {
            return professorId;
        }

        /**
         * @return alias for assignedByUserId matching notification schema.
         */
        @JsonProperty("actor_id")
        public UUID actorId() {
            return assignedByUserId;
        }
    }

    // Material for the AI tutor: FILE uses object.uri; LINK, VIDEO and
    // REPOSITORY use url, and REPOSITORY also carries the repository descriptor.
    // What does not apply to the source type is left out of the message.
    // title is the canonical content title; topic keeps the same value as a
    // legacy alias so consumers already reading it do not break.
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CourseMaterialPublished(
            UUID materialId,
            int version,
            String sourceType,
            MaterialObject object,
            MaterialHash contentHash,
            Long sizeBytes,
            String mediaType,
            String fileName,
            String url,
            String transcriptUrl,
            UUID courseCohortId,
            UUID courseSectionId,
            String unit,
            String topic,
            String language,
            MaterialOwnership ownership,
            Instant publishedAt,
            String title,
            MaterialRepository repository,
            UUID parentSectionId,
            Integer unitOrder,
            MaterialSectionContent sectionContent,
            Instant availableFrom,
            Instant availableUntil) {
    }

    public record MaterialSectionContent(String format, String text) {
    }

    public record MaterialObject(String bucket, String key, String uri) {
    }

    public record MaterialHash(String algorithm, String value) {
    }

    public record MaterialOwnership(UUID uploadedBy, String ownerService) {
    }

    /**
     * Immutable identity of a repository source announced to llm-service.
     *
     * @param provider source provider, {@code GITHUB}
     * @param owner repository owner
     * @param repo repository name
     * @param ref branch or tag the commit came from
     * @param commitSha immutable commit
     * @param path file or folder inside the repository, or {@code null} for the whole repository
     * @param license license declared by the source, when known
     * @param selection what the teacher chose to publish, or {@code null} for all
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record MaterialRepository(String provider, String owner, String repo, String ref,
                                     String commitSha, String path, String license,
                                     MaterialSelection selection) {
    }

    /**
     * Paths the teacher chose to publish of a repository.
     *
     * @param includes paths published; empty means the whole repository
     * @param excludes paths left out
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record MaterialSelection(List<String> includes, List<String> excludes) {
    }

    public record CourseMaterialRetired(
            UUID materialId,
            int version,
            UUID courseCohortId,
            UUID retiredBy,
            Instant retiredAt) {
    }

    public record ProfessorUnassigned(
            UUID courseCohortId,
            UUID courseBaseId,
            UUID professorId,
            UUID unassignedByUserId,
            Instant unassignedAt) {

        /**
         * @return alias for professorId matching notification schema.
         */
        @JsonProperty("user_id")
        public UUID userId() {
            return professorId;
        }

        /**
         * @return alias for unassignedByUserId matching notification schema.
         */
        @JsonProperty("actor_id")
        public UUID actorId() {
            return unassignedByUserId;
        }
    }

    /**
     * Payload for SURVEY_SUMMARY_CLOSED event emitted when a cohort survey is closed.
     * Consolidates general satisfaction (CSAT) and net promoter score (NPS) distributions.
     *
     * @param courseId cohort identifier
     * @param eligibleStudents count of eligible students
     * @param submissions count of submissions received
     * @param csat CSAT distribution summary or null
     * @param nps NPS distribution summary or null
     */
    public record SurveySummaryClosed(
            UUID courseId,
            long eligibleStudents,
            long submissions,
            @JsonInclude(JsonInclude.Include.NON_NULL)
            CsatSummary csat,
            @JsonInclude(JsonInclude.Include.NON_NULL)
            NpsSummary nps) {
    }

    /**
     * Summary distribution of CSAT responses (UTN scale 1 to 5) and abstentions.
     *
     * @param distribution response count per rating from 1 to 5
     * @param abstentions count of abstentions
     */
    public record CsatSummary(
            Map<String, Long> distribution,
            @JsonInclude(JsonInclude.Include.NON_NULL)
            Long abstentions) {
    }

    /**
     * Summary distribution of NPS responses (ratings 1 to 10).
     *
     * @param distribution response count per rating from 1 to 10
     */
    public record NpsSummary(
            Map<String, Long> distribution) {
    }


    /**
     * Invalidates effective parameter values after an override transaction commits.
     *
     * @param courseCohortId the course cohort id
     * @param revision the catalog revision
     * @param changedKeys list of parameter keys changed
     * @param occurredAt timestamp when the change occurred
     */
    public record CourseParametersChanged(
            UUID courseCohortId,
            long revision,
            List<String> changedKeys,
            Instant occurredAt) {
    }

    /**
     * Payload for COURSE_SECTION_AVAILABILITY_CHANGED.
     * Emitted when a section's availability window is created, edited or removed.
     * Both availableFrom and availableUntil null means the window was cleared.
     *
     * @param courseCohortId cohort identifier
     * @param sectionId section identifier
     * @param availableFrom inclusive opening instant in UTC, or null
     * @param availableUntil exclusive closing instant in UTC, or null
     * @param changedAt instant of the change in UTC
     */
    public record CourseSectionAvailabilityChanged(
            UUID courseCohortId,
            UUID sectionId,
            Instant availableFrom,
            Instant availableUntil,
            Instant changedAt) {

        /**
         * Validates the date window.
         */
        public CourseSectionAvailabilityChanged {
            if (availableFrom != null && availableUntil != null && !availableFrom.isBefore(availableUntil)) {
                throw new IllegalArgumentException("availableFrom must be before availableUntil");
            }
        }
    }
}
