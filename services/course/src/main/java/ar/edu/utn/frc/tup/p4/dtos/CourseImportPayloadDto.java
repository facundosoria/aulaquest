package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import java.util.UUID;

/**
 * Canonical course import document ({@code tpi.course-create/v1}). The frontend
 * normalizes the Spanish and Portuguese aliases and always sends these English keys.
 * Courses creates the subject, cohort, units, sections, LINK/VIDEO_EXTERNAL materials
 * and quizzes; challenges, their questions and pending files are only
 * stored so the frontend orchestrator can resume the remaining steps.
 *
 * @param format document format, {@code tpi.course-create/v1}
 * @param schemaVersion legacy schema version, {@code 1}
 * @param subject existing subject or the data to create it
 * @param courseBaseId legacy fallback for {@code subject.id}
 * @param cohort cohort form fields
 * @param units units in display order
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CourseImportPayloadDto(
        String format,
        @JsonProperty("schema_version") Integer schemaVersion,
        Subject subject,
        @JsonProperty("course_base_id") UUID courseBaseId,
        Cohort cohort,
        List<Unit> units) {

    /**
     * Subject reference: exactly one of {@code id} or {@code create}.
     *
     * @param id existing Course Base identifier
     * @param create data of a Course Base to create
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Subject(UUID id, SubjectCreate create) {
    }

    /**
     * Data of a Course Base created by the import.
     *
     * @param institutionId institution; optional when the platform has a single active one
     * @param name subject name
     * @param shortName subject short name
     * @param shortDescription short description
     * @param longDescription long description
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SubjectCreate(
            @JsonProperty("institution_id") UUID institutionId,
            String name,
            @JsonProperty("short_name") String shortName,
            @JsonProperty("short_description") String shortDescription,
            @JsonProperty("long_description") String longDescription) {
    }

    /**
     * Cohort form fields. Dates are {@code YYYY-MM-DD} and times {@code HH:mm}.
     *
     * @param displayName visible name
     * @param shortDescription short description
     * @param longDescription long description
     * @param startDate first day
     * @param endDate last day
     * @param modality PRESENTIAL, VIRTUAL or HYBRID
     * @param startTime class start time
     * @param endTime class end time
     * @param classroom classroom
     * @param maxStudents enrollment cap
     * @param enrollmentStartDate first enrollment day
     * @param enrollmentDeadline last enrollment day
     * @param color hexadecimal color
     * @param tags tags
     * @param visibility PUBLIC or PRIVATE; PRIVATE when omitted
     * @param gitOrganization Git organization
     * @param aiEnabled whether AI is requested
     * @param professors professor emails, kept for the report only
     * @param professorIds professors resolved by the frontend
     * @param biomes optional roadmap biomes enabled for the cohort; all of them when omitted
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Cohort(
            @JsonProperty("display_name") String displayName,
            @JsonProperty("short_description") String shortDescription,
            @JsonProperty("long_description") String longDescription,
            @JsonProperty("start_date") String startDate,
            @JsonProperty("end_date") String endDate,
            String modality,
            @JsonProperty("start_time") String startTime,
            @JsonProperty("end_time") String endTime,
            String classroom,
            @JsonProperty("max_students") Integer maxStudents,
            @JsonProperty("enrollment_start_date") String enrollmentStartDate,
            @JsonProperty("enrollment_deadline") String enrollmentDeadline,
            String color,
            List<String> tags,
            String visibility,
            @JsonProperty("git_organization") String gitOrganization,
            @JsonProperty("ai_enabled") Boolean aiEnabled,
            List<String> professors,
            @JsonProperty("professor_ids") List<UUID> professorIds,
            List<String> biomes) {
    }

    /**
     * A unit: a root section of the cohort.
     *
     * @param ref document reference
     * @param name title
     * @param description description
     * @param isVisible visibility; visible when omitted
     * @param sections subsections in order
     * @param challenges challenges placed in this unit of the roadmap
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Unit(
            String ref,
            String name,
            String description,
            @JsonProperty("is_visible") Boolean isVisible,
            List<Section> sections,
            List<Challenge> challenges) {
    }

    /**
     * A section: a subsection of a unit.
     *
     * @param ref document reference
     * @param name title
     * @param description description
     * @param isVisible visibility; visible when omitted
     * @param materials materials in order
     * @param quizzes Courses quizzes
     * @param pendingFiles files the professor uploads later
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Section(
            String ref,
            String name,
            String description,
            @JsonProperty("is_visible") Boolean isVisible,
            List<Material> materials,
            List<Quiz> quizzes,
            @JsonProperty("pending_files") List<PendingFile> pendingFiles) {
    }

    /**
     * A LINK, VIDEO_EXTERNAL or GITHUB_REPO material.
     *
     * @param ref document reference
     * @param type material type
     * @param title title
     * @param url http(s) URL; github.com for GITHUB_REPO
     * @param description description, kept in the import only
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Material(String ref, String type, String title, String url, String description) {
    }

    /**
     * A Courses quiz.
     *
     * @param ref document reference
     * @param title title
     * @param description description
     * @param isVisible visibility of the quiz
     * @param questions questions
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Quiz(String ref, String title, String description,
            @JsonProperty("is_visible") Boolean isVisible, List<QuizQuestion> questions) {
    }

    /**
     * A quiz question.
     *
     * @param ref optional document reference
     * @param text statement
     * @param options options; at least one is correct
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record QuizQuestion(String ref, String text, List<Option> options) {
    }

    /**
     * An option of a quiz or challenge question.
     *
     * @param text text
     * @param correct whether it is a correct answer
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Option(String text, Boolean correct) {
    }

    /**
     * A file the professor must upload after the import.
     *
     * @param name file name
     * @param description note
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PendingFile(String name, String description) {
    }

    /**
     * A THEORETICAL or PRACTICAL challenge, stored but not created by Courses.
     *
     * @param ref document reference
     * @param type THEORETICAL or PRACTICAL
     * @param title title
     * @param description summary
     * @param statement practical statement
     * @param difficulty BASIC, MEDIUM or ADVANCED
     * @param retries allowed retries, at least 0
     * @param approvalThreshold 0 to 100
     * @param language practical language
     * @param stack practical stack
     * @param technologies practical technologies
     * @param frontend practical frontend kind
     * @param persistence practical persistence kind
     * @param questions theoretical questions
     * @param practicalType Practical ChallengeType; the frontend default applies when absent
     * @param livesPolicy Roadmap node lives policy; stored only, the frontend uses it to create the node
     * @param template optional starter code and tests, PRACTICAL challenges only
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Challenge(
            String ref,
            String type,
            String title,
            String description,
            String statement,
            String difficulty,
            Integer retries,
            @JsonProperty("approval_threshold") Integer approvalThreshold,
            String language,
            String stack,
            List<String> technologies,
            String frontend,
            String persistence,
            List<ChallengeQuestion> questions,
            @JsonProperty("practical_type") String practicalType,
            @JsonProperty("lives_policy") String livesPolicy,
            PracticalTemplate template) {
    }

    /**
     * Starter code and tests of a practical challenge, created by the frontend orchestrator.
     *
     * @param starterFiles base code the student starts from
     * @param visibleTests tests the student can read
     * @param hiddenTests tests that grade the attempt and stay hidden
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PracticalTemplate(
            @JsonProperty("starter_files") List<TemplateFile> starterFiles,
            @JsonProperty("visible_tests") List<TemplateFile> visibleTests,
            @JsonProperty("hidden_tests") List<TemplateFile> hiddenTests) {
    }

    /**
     * A file of a practical template.
     *
     * @param path repository path of the file
     * @param content file content
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TemplateFile(String path, String content) {
    }

    /**
     * A theoretical question, stored for the theoretical service step.
     *
     * @param ref document reference
     * @param type question type
     * @param statement statement
     * @param options options of choice questions
     * @param answer expected answer of short, numeric or open questions
     * @param tolerance numeric tolerance
     * @param rubric open answer rubric
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ChallengeQuestion(
            String ref,
            String type,
            String statement,
            List<Option> options,
            Object answer,
            Object tolerance,
            Object rubric) {
    }
}
