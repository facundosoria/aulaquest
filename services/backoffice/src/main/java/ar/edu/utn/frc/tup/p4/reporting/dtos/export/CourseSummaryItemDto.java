package ar.edu.utn.frc.tup.p4.reporting.dtos.export;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;

/**
 * One course of an ORGANIZATION_SUMMARY export, as the caller sent it. The
 * job stores the name, status and dates course-service answers for it; with
 * the verification off, the ones sent, and the file says so.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder(toBuilder = true)
public class CourseSummaryItemDto {

    /** Maximum length of the cohort identifier. */
    public static final int MAX_ID_LENGTH = 64;

    /** Maximum length of the course name and base subject name. */
    public static final int MAX_NAME_LENGTH = 200;

    /** Maximum length of the cohort label and Git organization slug. */
    public static final int MAX_COHORT_LENGTH = 100;

    /** Maximum length of modality, visibility and calibration labels. */
    public static final int MAX_ENUM_LABEL_LENGTH = 50;

    /** Upper bound allowed per course capacity in student count summaries. */
    public static final int MAX_STUDENTS_LIMIT = 100_000;

    /** Identifier of the cohort, as the courses service names it. */
    @NotBlank(message = "courses[].id is mandatory")
    @Size(max = MAX_ID_LENGTH, message = "courses[].id must have at most 64 characters")
    @Schema(description = "Cohort identifier defined by courses-service (T02)",
            example = "c1b2a3d4-0000-0000-0000-000000000001")
    private String id;

    /** Name of the course. */
    @NotBlank(message = "courses[].name is mandatory")
    @Size(max = MAX_NAME_LENGTH, message = "courses[].name must have at most 200 characters")
    @Schema(description = "Cohort or course display name", example = "Programación IV")
    private String name;

    /** Cohort label, e.g. 2026-P4-A. */
    @Size(max = MAX_COHORT_LENGTH, message = "courses[].cohort must have at most 100 characters")
    @Schema(description = "Short cohort commission code", example = "2W2")
    private String cohort;

    /** Lifecycle status of the cohort. */
    @Pattern(regexp = "DRAFT|ACTIVE|ARCHIVED", message = "courses[].status must be DRAFT, ACTIVE or ARCHIVED")
    @Schema(description = "Cohort lifecycle status", allowableValues = {"DRAFT", "ACTIVE", "ARCHIVED"})
    private String status;

    /** Planned start date. */
    @JsonProperty("start_date")
    @Schema(description = "Planned cohort start date (ISO-8601)", example = "2026-03-01")
    private LocalDate startDate;

    /** Planned end date. */
    @JsonProperty("end_date")
    @Schema(description = "Planned cohort end date (ISO-8601)", example = "2026-12-15")
    private LocalDate endDate;

    /** Base subject name resolved from {@code course_base_name}. */
    @JsonProperty("subject_name")
    @Size(max = MAX_NAME_LENGTH, message = "courses[].subject_name must have at most 200 characters")
    @Schema(description = "Base subject name resolved from courses-service", example = "Programación IV")
    private String subjectName;

    /** Cohort label resolved from cohort settings display name. */
    @JsonProperty("cohort_label")
    @Size(max = MAX_COHORT_LENGTH, message = "courses[].cohort_label must have at most 100 characters")
    @Schema(description = "Cohort display label resolved from cohort settings", example = "2W2-2026")
    private String cohortLabel;

    /** Course delivery modality (e.g. VIRTUAL, HYBRID, IN_PERSON). */
    @Size(max = MAX_ENUM_LABEL_LENGTH, message = "courses[].modality must have at most 50 characters")
    @Schema(description = "Delivery modality", example = "HYBRID")
    private String modality;

    /** Course visibility (e.g. PUBLIC, PRIVATE, INVITE_ONLY). */
    @Size(max = MAX_ENUM_LABEL_LENGTH, message = "courses[].visibility must have at most 50 characters")
    @Schema(description = "Enrollment visibility mode", example = "PUBLIC")
    private String visibility;

    /** Enrollment opening date. */
    @JsonProperty("enrollment_start_date")
    @Schema(description = "Enrollment opening date (ISO-8601)", example = "2026-02-01")
    private LocalDate enrollmentStartDate;

    /** Enrollment closing deadline. */
    @JsonProperty("enrollment_deadline")
    @Schema(description = "Enrollment closing deadline (ISO-8601)", example = "2026-03-15")
    private LocalDate enrollmentDeadline;

    /** Configured maximum student capacity, or null when unrestricted. */
    @JsonProperty("max_students")
    @Min(value = 0, message = "courses[].max_students must be zero or positive")
    @Max(value = MAX_STUDENTS_LIMIT, message = "courses[].max_students must not exceed 100000")
    @Schema(description = "Maximum configured student quota; null means unlimited", example = "60")
    private Integer maxStudents;

    /** Enrolled students read server-side from {@code reporting.cohort_roster}. */
    @JsonProperty(value = "enrolled_students", access = JsonProperty.Access.READ_ONLY)
    @Min(value = 0, message = "courses[].enrolled_students must be zero or positive")
    @Schema(description = "Enrolled students resolved server-side from reporting.cohort_roster; client input is ignored",
            accessMode = Schema.AccessMode.READ_ONLY, example = "24")
    private Integer enrolledStudents;

    /** Whether AI features are active on the cohort. */
    @JsonProperty("ai_enabled")
    @Schema(description = "Whether AI tutoring/evaluation is enabled on the cohort", example = "true")
    private Boolean aiEnabled;

    /** Whether authoring is enabled on the cohort. */
    @JsonProperty("authoring_enabled")
    @Schema(description = "Whether exercise authoring is enabled on the cohort", example = "true")
    private Boolean authoringEnabled;

    /** Calibration status (e.g. APPROVED, PENDING, REJECTED). */
    @JsonProperty("calibration_status")
    @Size(max = MAX_ENUM_LABEL_LENGTH, message = "courses[].calibration_status must have at most 50 characters")
    @Schema(description = "LLM calibration status for the cohort", example = "APPROVED")
    private String calibrationStatus;

    /** GitHub organization slug configured in cohort settings. */
    @JsonProperty("git_organization")
    @Size(max = MAX_COHORT_LENGTH, message = "courses[].git_organization must have at most 100 characters")
    @Schema(description = "GitHub organization slug configured for cohort repositories", example = "utn-frc-tup")
    private String gitOrganization;
}
