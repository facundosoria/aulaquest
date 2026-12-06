package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.dtos.course.CourseCohortItemResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.course.StudentCohortEnrollmentResponseDto;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.CohortStudentRoster;
import ar.edu.utn.frc.tup.p4.models.enums.CohortStatus;
import ar.edu.utn.frc.tup.p4.models.enums.MembershipRole;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Test helper that gives a mocked {@link CourseCohortClient} a small, explicit set of behaviors: everybody is
 * enrolled and teaches every course, except for the reserved ids below. Install it in a {@code @BeforeEach}
 * (Mockito beans are reset after each test). The stubs are lenient, so strict-stubbing tests do not complain
 * when a scenario never reaches them.
 */
public final class CourseCohortClientStub {

    /**
     * Student that Cursos reports as not enrolled in any course.
     */
    public static final String UNENROLLED_STUDENT_ID = TestUsers.id("student-not-enrolled");

    /**
     * Course in which Cursos reports nobody as enrolled.
     */
    public static final String UNENROLLED_COURSE_ID = "COURSE_UNENROLLED";

    /**
     * Student whose lookup makes Cursos unavailable.
     */
    public static final String TIMEOUT_STUDENT_ID = TestUsers.id("student-timeout");

    /**
     * Course whose lookup makes Cursos unavailable.
     */
    public static final String TIMEOUT_COURSE_ID = "COURSE_TIMEOUT";

    /**
     * Course whose cohort status is reported as DRAFT (US-7362).
     */
    public static final String DRAFT_COURSE_ID = "COURSE_DRAFT";

    /**
     * Course whose cohort status is reported as ARCHIVED (US-7362).
     */
    public static final String ARCHIVED_COURSE_ID = "COURSE_ARCHIVED";

    /**
     * Course that Cursos reports as not found or deactivated (404 / none) (US-7362).
     */
    public static final String DISABLED_COURSE_ID = "COURSE_DISABLED";

    /**
     * Professor that Cursos reports as teaching no course.
     */
    public static final String UNAUTHORIZED_PROFESSOR_ID = TestUsers.id("prof-unassigned");

    /**
     * Professor that Cursos reports as teaching the course but with read-only access.
     */
    public static final String READ_ONLY_PROFESSOR_ID = TestUsers.id("prof-read-only");

    /**
     * Course taught only by {@link #OTHER_COURSE_INSTRUCTOR_ID}.
     */
    public static final String OTHER_COURSE_ID = "COURSE_OTHER_9999";

    /**
     * Instructor that teaches only {@link #OTHER_COURSE_ID}.
     */
    public static final String OTHER_COURSE_INSTRUCTOR_ID = TestUsers.id("202");

    /**
     * Active course used by summary acceptance tests (US-7362).
     */
    public static final String SUMMARY_ACTIVE_COURSE_ID = "COURSE_T06_SUMMARY";

    /**
     * Second active course used by summary acceptance tests (US-7362).
     */
    public static final String SUMMARY_OTHER_ACTIVE_COURSE_ID =
            "COURSE_T06_SUMMARY_2";

    /**
     * Active course used by role matrix acceptance tests (US-5214).
     */
    public static final String MATRIX_OPEN_COURSE_ID = "COURSE_T04_MATRIX";

    /**
     * Explicit cohort IDs returned by the stubbed professor cohorts listing
     * (US-7373 T05). Includes courses used by summary and matrix tests,
     * {@link #OTHER_COURSE_ID}, and cohorts in DRAFT and ARCHIVED status so
     * acceptance tests observe the exact same status and membership logic.
     */
    private static final List<String> STUB_COHORT_IDS = List.of(
            SUMMARY_ACTIVE_COURSE_ID,
            SUMMARY_OTHER_ACTIVE_COURSE_ID,
            MATRIX_OPEN_COURSE_ID,
            OTHER_COURSE_ID,
            DRAFT_COURSE_ID,
            ARCHIVED_COURSE_ID
    );

    /**
     * Cohort end date answered for every course (Task #9331): far enough that
     * the cohort cutoff never limits a test unless it stubs its own date.
     */
    public static final LocalDate STUB_COHORT_END_DATE = LocalDate.of(2099, 12, 31);

    /**
     * Per-client record of the student memberships observed through
     * {@link #membership(String, String)}, so {@code listStudentEnrollments}
     * can answer a validated enrollment in the active cohorts each {@code
     * STUDENT} was looked up in. Reset on every {@link #install}.
     */
    private static final Map<CourseCohortClient, Map<String, Set<String>>> OBSERVED_ENROLLMENTS =
            new IdentityHashMap<>();

    private CourseCohortClientStub() {
    }

    /**
     * Installs the default behaviors on a mocked client.
     *
     * @param client the mock to stub
     */
    public static void install(CourseCohortClient client) {
        Map<String, Set<String>> observed = new ConcurrentHashMap<>();
        OBSERVED_ENROLLMENTS.put(client, observed);
        Mockito.lenient().when(client.findMembership(ArgumentMatchers.any(), ArgumentMatchers.any()))
                .thenAnswer(invocation -> recordMembership(observed, invocation.getArgument(0),
                        invocation.getArgument(1)));
        Mockito.lenient().when(client.findMembership(ArgumentMatchers.any(UUID.class), ArgumentMatchers.any(),
                        ArgumentMatchers.any()))
                .thenAnswer(invocation -> client.findMembership((String) invocation.getArgument(1),
                        (String) invocation.getArgument(2)));
        Mockito.lenient().when(client.listStudentEnrollments(ArgumentMatchers.any(UUID.class),
                        ArgumentMatchers.any()))
                .thenAnswer(invocation -> client.listStudentEnrollments((String) invocation.getArgument(1)));
        Mockito.lenient().when(client.isStudentEnrolled(ArgumentMatchers.any(), ArgumentMatchers.any()))
                .thenAnswer(invocation -> enrolled(invocation.getArgument(0), invocation.getArgument(1)));
        Mockito.lenient().when(client.isInstructorOfCourse(ArgumentMatchers.any(), ArgumentMatchers.any()))
                .thenAnswer(invocation -> teaches(invocation.getArgument(0), invocation.getArgument(1)));
        Mockito.lenient().when(client.hasWriteAccess(ArgumentMatchers.any(), ArgumentMatchers.any()))
                .thenAnswer(invocation -> writes(invocation.getArgument(0), invocation.getArgument(1)));
        Mockito.lenient().when(client.listStudentEnrollments(ArgumentMatchers.any()))
                .thenAnswer(invocation -> listStudentEnrollments(observed, invocation.getArgument(0)));
        Mockito.lenient().when(client.listProfessorCohorts(ArgumentMatchers.any()))
                .thenAnswer(invocation -> listProfessorCohorts(invocation.getArgument(0)));
        Mockito.lenient().when(client.listCohortStudents(ArgumentMatchers.any(), ArgumentMatchers.any()))
                .thenReturn(new CohortStudentRoster(true, List.of()));
        Mockito.lenient().when(client.findCohortEndDate(ArgumentMatchers.any()))
                .thenReturn(Optional.of(STUB_COHORT_END_DATE));
    }

    /**
     * Resolves the membership and, for a {@code STUDENT} in an active cohort,
     * remembers it so {@code listStudentEnrollments} can report it as
     * validated.
     *
     * @param observed  per-client observed enrollments
     * @param courseId  cohort identifier
     * @param userId    user identifier
     * @return the stubbed membership
     */
    private static CohortMembership recordMembership(Map<String, Set<String>> observed,
            String courseId, String userId) {
        CohortMembership membership = membership(courseId, userId);
        if (membership.isCohortActive() && membership.role() == MembershipRole.STUDENT
                && userId != null && !userId.isBlank()) {
            observed.computeIfAbsent(userId, key -> ConcurrentHashMap.newKeySet()).add(courseId);
        }
        return membership;
    }

    /**
     * Lists the validated enrollments of a student from the memberships
     * observed during the test; an unavailable or blank lookup keeps its
     * contract.
     *
     * @param observed  per-client observed enrollments
     * @param studentId student identifier
     * @return the validated enrollments in active cohorts
     */
    private static List<StudentCohortEnrollmentResponseDto> listStudentEnrollments(
            Map<String, Set<String>> observed, String studentId) {
        if (studentId == null || studentId.isBlank()) {
            return List.of();
        }
        if (TIMEOUT_STUDENT_ID.equalsIgnoreCase(studentId)) {
            throw new CourseServiceUnavailableException();
        }
        List<StudentCohortEnrollmentResponseDto> enrollments = new ArrayList<>();
        for (String cohortId : observed.getOrDefault(studentId, Set.of())) {
            enrollments.add(new StudentCohortEnrollmentResponseDto("enr-" + cohortId, cohortId,
                    "Base " + cohortId, "Desc " + cohortId, CohortStatus.ACTIVE.name(),
                    "2026-01-01", "2099-12-31", "VALIDATED", "2026-01-01T00:00:00Z"));
        }
        return Collections.unmodifiableList(enrollments);
    }

    /**
     * Stubs {@link CourseCohortClient#listProfessorCohorts(String)} by deriving
     * cohort items from {@link #membership(String, String)} across the explicit
     * set of test cohorts (US-7373 T05).
     *
     * @param userId professor identifier
     * @return list of cohort items reflecting the professor's assigned cohorts
     */
    private static List<CourseCohortItemResponseDto> listProfessorCohorts(String userId) {
        if (userId == null || userId.isBlank()) {
            return List.of();
        }
        if (TIMEOUT_STUDENT_ID.equalsIgnoreCase(userId)
                || TestUsers.aliasOf(userId).toLowerCase().contains("timeout")) {
            throw new CourseServiceUnavailableException();
        }
        List<CourseCohortItemResponseDto> result = new ArrayList<>();
        for (String courseId : STUB_COHORT_IDS) {
            CohortMembership mem = membership(courseId, userId);
            if (mem.role() != null) {
                String status = mem.cohortStatus() != null ? mem.cohortStatus().name() : "ACTIVE";
                String role = mem.role().name();
                result.add(new CourseCohortItemResponseDto(
                        courseId,
                        "Base " + courseId,
                        status,
                        null,
                        null,
                        role,
                        null
                ));
            }
        }
        return Collections.unmodifiableList(result);
    }

    private static CohortMembership membership(String courseId, String userId) {
        if (userId == null || userId.isBlank() || courseId == null || courseId.isBlank()) {
            return CohortMembership.none();
        }
        if (TIMEOUT_STUDENT_ID.equalsIgnoreCase(userId) || TIMEOUT_COURSE_ID.equalsIgnoreCase(courseId)) {
            throw new CourseServiceUnavailableException();
        }
        if (DISABLED_COURSE_ID.equalsIgnoreCase(courseId)) {
            return CohortMembership.none();
        }
        CohortStatus status;
        if (DRAFT_COURSE_ID.equalsIgnoreCase(courseId)) {
            status = CohortStatus.DRAFT;
        } else if (ARCHIVED_COURSE_ID.equalsIgnoreCase(courseId)) {
            status = CohortStatus.ARCHIVED;
        } else {
            status = CohortStatus.ACTIVE;
        }
        MembershipRole role;
        boolean canRead;
        Boolean canWrite;
        if (UNAUTHORIZED_PROFESSOR_ID.equalsIgnoreCase(userId)
                || UNENROLLED_STUDENT_ID.equalsIgnoreCase(userId)
                || UNENROLLED_COURSE_ID.equalsIgnoreCase(courseId)) {
            role = null;
            canRead = false;
            canWrite = false;
        } else if (READ_ONLY_PROFESSOR_ID.equalsIgnoreCase(userId)) {
            role = MembershipRole.PROFESSOR_READ_ONLY;
            canRead = true;
            canWrite = false;
        } else if (OTHER_COURSE_INSTRUCTOR_ID.equals(userId)) {
            if (OTHER_COURSE_ID.equalsIgnoreCase(courseId)) {
                role = MembershipRole.PROFESSOR;
                canRead = true;
                canWrite = true;
            } else {
                role = null;
                canRead = false;
                canWrite = false;
            }
        } else if (TestUsers.aliasOf(userId).toLowerCase().contains("student")) {
            role = MembershipRole.STUDENT;
            canRead = true;
            canWrite = false;
        } else if (TestUsers.aliasOf(userId).toLowerCase().contains("gestor")) {
            role = MembershipRole.GESTOR;
            canRead = true;
            canWrite = true;
        } else {
            role = MembershipRole.PROFESSOR;
            canRead = true;
            canWrite = true;
        }
        return new CohortMembership(status, role, canRead, canWrite);
    }

    private static boolean enrolled(String courseId, String studentId) {
        if (studentId == null || studentId.isBlank() || courseId == null || courseId.isBlank()) {
            return false;
        }
        if (TIMEOUT_STUDENT_ID.equalsIgnoreCase(studentId) || TIMEOUT_COURSE_ID.equalsIgnoreCase(courseId)) {
            throw new CourseServiceUnavailableException();
        }
        return !UNENROLLED_STUDENT_ID.equalsIgnoreCase(studentId) && !UNENROLLED_COURSE_ID.equalsIgnoreCase(courseId);
    }

    private static boolean teaches(String userId, String courseId) {
        if (userId == null || courseId == null || UNAUTHORIZED_PROFESSOR_ID.equalsIgnoreCase(userId)) {
            return false;
        }
        return !OTHER_COURSE_INSTRUCTOR_ID.equals(userId) || OTHER_COURSE_ID.equalsIgnoreCase(courseId);
    }

    private static boolean writes(String userId, String courseId) {
        return teaches(userId, courseId) && !READ_ONLY_PROFESSOR_ID.equalsIgnoreCase(userId);
    }
}
