package ar.edu.utn.frc.tup.p4.events;

/** Stable event type names published by this microservice. */
public final class CourseEventTypes {

    /** Event emitted when a course cohort changes to ACTIVE status. */
    public static final String COURSE_COHORT_ACTIVATED = "COURSE_COHORT_ACTIVATED";

    /** Current contract version of the Course Cohort activation event. */
    public static final int COURSE_COHORT_ACTIVATED_VERSION = 1;

    /** DRAFT cohort snapshot: needs an approved AI calibration, starts within a week. */
    public static final String COURSE_COHORT_CALIBRATION_DUE = "COURSE_COHORT_CALIBRATION_DUE";

    /** Current contract version of the calibration due event. */
    public static final int COURSE_COHORT_CALIBRATION_DUE_VERSION = 1;

    /** Event emitted when a student enrollment is successfully validated. */
    public static final String STUDENT_ENROLLED = "STUDENT_ENROLLED";

    /** Current contract version of the student enrolled event. */
    public static final int STUDENT_ENROLLED_VERSION = 1;

    /** Event emitted when a student enrollment is withdrawn. */
    public static final String STUDENT_UNENROLLED = "STUDENT_UNENROLLED";

    /** Current contract version of the student unenrolled event. */
    public static final int STUDENT_UNENROLLED_VERSION = 1;

    /** Event emitted when a student moves to another cohort group. */
    public static final String STUDENT_GROUP_CHANGED = "STUDENT_GROUP_CHANGED";

    /** Current contract version of the student group changed event. */
    public static final int STUDENT_GROUP_CHANGED_VERSION = 1;

    /** Event emitted when a course cohort changes to ARCHIVED status. */
    public static final String COURSE_COHORT_ARCHIVED = "COURSE_COHORT_ARCHIVED";

    /** Current contract version of the Course Cohort archive event. */
    public static final int COURSE_COHORT_ARCHIVED_VERSION = 1;

    /** Event emitted when a course cohort is logically deactivated (soft deleted). */
    public static final String COURSE_COHORT_DEACTIVATED = "COURSE_COHORT_DEACTIVATED";

    /** Current contract version of the Course Cohort deactivation event. */
    public static final int COURSE_COHORT_DEACTIVATED_VERSION = 1;

    /** Event emitted when a course cohort's ai_enabled flag changes. */
    public static final String COURSE_COHORT_AI_TOGGLED = "COURSE_COHORT_AI_TOGGLED";

    /** Current contract version of the course cohort AI toggled event. */
    public static final int COURSE_COHORT_AI_TOGGLED_VERSION = 1;

    /** Event emitted when a professor is assigned to a course cohort. */
    public static final String PROFESSOR_ASSIGNED = "PROFESSOR_ASSIGNED";

    /** Current contract version of the professor assigned event. */
    public static final int PROFESSOR_ASSIGNED_VERSION = 1;

    /** Event emitted when a professor is unassigned from a course cohort. */
    public static final String PROFESSOR_UNASSIGNED = "PROFESSOR_UNASSIGNED";

    /** Current contract version of the professor unassigned event. */
    public static final int PROFESSOR_UNASSIGNED_VERSION = 1;

    /** Alert asking Notifications to tell a professor an enrollment awaits a decision. */
    public static final String ENROLLMENT_REQUEST_PENDING = "ENROLLMENT_REQUEST_PENDING";

    /** Current contract version of the pending enrollment alert. */
    public static final int ENROLLMENT_REQUEST_PENDING_VERSION = 1;

    /** Tells a student they reached the absence threshold of a cohort. */
    public static final String STUDENT_ABSENCE_ALERT = "STUDENT_ABSENCE_ALERT";

    /** Current contract version of the student absence alert. */
    public static final int STUDENT_ABSENCE_ALERT_VERSION = 1;

    /** Event asking users to invite the emails of a roster batch. */
    public static final String COHORT_INVITATIONS_REQUESTED = "COHORT_INVITATIONS_REQUESTED";

    /** Current contract version of the invitations request. */
    public static final int COHORT_INVITATIONS_REQUESTED_VERSION = 1;

    /** Mail asking Notifications to alert a professor about unfinished invitations. */
    public static final String EMAIL_COHORT_INVITATION_ALERT = "EMAIL_COHORT_INVITATION_ALERT";

    /** Current contract version of the invitation alert mail. */
    public static final int EMAIL_COHORT_INVITATION_ALERT_VERSION = 1;

    /** A verified file the AI tutor must index. */
    public static final String COURSE_MATERIAL_PUBLISHED = "COURSE_MATERIAL_PUBLISHED";

    /** A published file that was deleted: the AI tutor must stop using it. */
    public static final String COURSE_MATERIAL_RETIRED = "COURSE_MATERIAL_RETIRED";

    /** Origin of a published material: a file in the shared storage. */
    public static final String SOURCE_FILE = "FILE";

    /** Origin of a published material: an external web page. */
    public static final String SOURCE_LINK = "LINK";

    /** Origin of a published material: an external video. */
    public static final String SOURCE_VIDEO = "VIDEO";

    /** Origin of a published material: a public GitHub repository pinned to a commit. */
    public static final String SOURCE_REPOSITORY = "REPOSITORY";

    /** Origin of a published material: an authored theoretical section. */
    public static final String SOURCE_SECTION = "SECTION";

    /** Current contract version of both material events. */
    public static final int COURSE_MATERIAL_VERSION = 1;

    /** Event emitted when a course section availability window changes. */
    public static final String COURSE_SECTION_AVAILABILITY_CHANGED = "COURSE_SECTION_AVAILABILITY_CHANGED";

    /** Current contract version of the section availability changed event. */
    public static final int COURSE_SECTION_AVAILABILITY_CHANGED_VERSION = 1;

    /** Event emitted when a course cohort survey is closed. */
    public static final String SURVEY_SUMMARY_CLOSED = "SURVEY_SUMMARY_CLOSED";

    /** Current contract version of the survey summary closed event. */
    public static final int SURVEY_SUMMARY_CLOSED_VERSION = 1;

    /** Canonical producer identifier for the survey events expected by Backoffice. */
    public static final String SURVEYS_EVENT_PRODUCER = "tema-02-cursos";

    /** Cohort overrides changed; consumers must invalidate the affected keys. */
    public static final String COURSE_PARAMETERS_CHANGED = "COURSE_PARAMETERS_CHANGED";

    /** Current contract version for a cohort parameter invalidation. */
    public static final int COURSE_PARAMETERS_CHANGED_VERSION = 1;

    /** Canonical producer identifier for the courses microservice. */
    public static final String EVENT_PRODUCER = "tema-02-cursos-matricula";

    private CourseEventTypes() {
    }
}
