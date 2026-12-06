package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.dtos.CohortArchiveConflictCodeDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.NameConflictException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.sql.SQLException;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Verifies that every request binding failure leaves the API through the
 * {@code ErrorResponse} schema declared in the contract, instead of the default
 * Spring Boot error body.
 */
@SpringBootTest
@Transactional
class ApiExceptionHandlerTest {

    private static final String USER_ID = "2db91e4f-a408-4b4f-85ec-a68804984cad";

    private static final String UNREADABLE_BODY = "Request body is malformed or carries an invalid value";

    private static final String UNKNOWN_ROUTE = "No endpoint matches the requested path";

    /**
     * Stable codes the attendance module emits through AttendanceRuleException,
     * kept in sync with {@code services/attendance}: every one of them must be
     * part of the documented {@code CourseErrorCode} enum or a generated client
     * cannot deserialize the problem the API answers with.
     */
    private static final List<String> ATTENDANCE_RULE_CODES = List.of(
            "NOT_IN_ROSTER", "FUTURE_CLASS_DATE", "LABEL_TOO_LONG", "STUDENT_NOT_IN_ROSTER",
            "STATUS_NOT_AVAILABLE", "ALERT_NOT_FOUND", "ALERT_ALREADY_RESOLVED",
            "STUDENT_NOT_IN_ALERT", "NOT_A_QR_CLASS", "CLASS_CLOSED", "INVALID_THRESHOLD_COUNT",
            "INVALID_THRESHOLD_PERCENT", "INVALID_QR_STEP", "MAX_STATUSES_REACHED", "INVALID_COLOR",
            "SYSTEM_STATUS_PROTECTED", "STATUS_HAS_RECORDS", "STATUS_NOT_FOUND", "EMPTY_NAME",
            "NAME_TOO_LONG", "INVALID_LETTER", "INVALID_VALUE", "DUPLICATE_LETTER",
            "LETTER_USED_AS_NEXT_KEY", "INVALID_NEXT_KEY", "RESERVED_NEXT_KEY",
            "NEXT_KEY_USED_BY_STATUS", "ATTENDANCE_ALREADY_SET", "OBSERVATION_TOO_LONG",
            "TAG_NOT_AVAILABLE", "TICKET_INVALID", "TICKET_ALREADY_USED", "TOKEN_EXPIRED");

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private InstitutionRepository institutionRepository;

    @Autowired
    private CourseBaseRepository courseBaseRepository;

    @Autowired
    private CourseCohortRepository courseCohortRepository;

    @Autowired
    private StudentRosterRepository studentRosterRepository;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        studentRosterRepository.deleteAll();
        courseCohortRepository.deleteAll();
        courseBaseRepository.deleteAll();
        institutionRepository.deleteAll();

        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(get("/")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", USER_ID)
                        .header("X-User-Roles", "GESTOR"))
                .build();
    }

    @Test
    void reportsEveryFieldViolationOfAnInvalidBody() throws Exception {
        CourseCohort cohort = seedCohort();

        mockMvc.perform(post("/api/course/course-cohorts/{courseCohortId}/professors",
                        cohort.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status", is(400)))
                .andExpect(jsonPath("$.type", is("https://tpi.utn.frc/errors/validation")))
                .andExpect(jsonPath("$.code", is("VALIDATION_ERROR")))
                .andExpect(jsonPath("$.message", containsString("professorId")))
                .andExpect(jsonPath("$.message", containsString("rol")))
                .andExpect(jsonPath("$.errors[*].field", hasItems("professorId", "rol")))
                .andExpect(jsonPath("$.trace").doesNotExist());
    }

    @Test
    void reportsAMissingFieldOfAnInvalidBodyOnce() throws Exception {
        CourseCohort cohort = seedCohort();

        mockMvc.perform(post("/api/course/course-cohorts/{courseCohortId}/professors",
                        cohort.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rol\": \"PROFESSOR\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type", is("https://tpi.utn.frc/errors/validation")))
                .andExpect(jsonPath("$.code", is("VALIDATION_ERROR")))
                .andExpect(jsonPath("$.message",
                        is("professorId: es obligatorio")))
                .andExpect(jsonPath("$.errors", hasSize(1)))
                .andExpect(jsonPath("$.errors[0].field", is("professorId")))
                .andExpect(jsonPath("$.errors[0].message", is("es obligatorio")));
    }

    @Test
    void reportsAnUnreadableBodyWithoutLeakingTheParserFailure() throws Exception {
        CourseCohort cohort = seedCohort();

        mockMvc.perform(post("/api/course/course-cohorts/{courseCohortId}/professors",
                        cohort.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"professor_id\": \"not-a-valid-uuid\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status", is(400)))
                .andExpect(jsonPath("$.code", is("VALIDATION_ERROR")))
                .andExpect(jsonPath("$.message", is(UNREADABLE_BODY)));
    }

    @Test
    void reportsAnUnknownEnumLiteralAsAnUnreadableBody() throws Exception {
        CourseCohort cohort = seedCohort();

        mockMvc.perform(post("/api/course/course-cohorts/{courseCohortId}/professors",
                        cohort.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "professor_id": "%s",
                                  "rol": "DIRECTOR"
                                }
                                """.formatted(UUID.randomUUID())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("VALIDATION_ERROR")))
                .andExpect(jsonPath("$.message", is(UNREADABLE_BODY)));
    }

    @Test
    void reportsAMissingRequiredParameter() throws Exception {
        mockMvc.perform(get("/api/course/institution"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status", is(400)))
                .andExpect(jsonPath("$.code", is("VALIDATION_ERROR")))
                .andExpect(jsonPath("$.message", is("Missing required parameter: name")));
    }

    @Test
    void reportsTheExpectedTypeOfAMismatchedParameter() throws Exception {
        mockMvc.perform(get("/api/course/course-cohorts/me").param("size", "many"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("VALIDATION_ERROR")))
                .andExpect(jsonPath("$.message", is("Invalid value for size: Integer expected")));
    }

    @Test
    void reportsAnOutOfRangeParameter() throws Exception {
        mockMvc.perform(get("/api/course/course-cohorts/me").param("size", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status", is(400)))
                .andExpect(jsonPath("$.code", is("VALIDATION_ERROR")))
                .andExpect(jsonPath("$.message", containsString("size")));
    }

    @Test
    void namesThePageSizeAboveTheLimitInTheErrors() throws Exception {
        mockMvc.perform(get("/api/course/course-cohorts/me").param("size", "1000"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("VALIDATION_ERROR")))
                .andExpect(jsonPath("$.errors", hasSize(1)))
                .andExpect(jsonPath("$.errors[0].field", containsString("size")));
    }

    @Test
    void answersAUniqueIndexRaceWithAConflict() {
        DataIntegrityViolationException race = new DataIntegrityViolationException("duplicate",
                new org.hibernate.exception.ConstraintViolationException("duplicate",
                        new SQLException("duplicate key", "23505"), "ux_enrollment_active_student"));

        ProblemDetail body = new ApiExceptionHandler().handleDataIntegrityViolation(race,
                new MockHttpServletRequest("POST", "/api/course/enrollments"));

        assertEquals(HttpStatus.CONFLICT.value(), body.getStatus());
        assertEquals("CONFLICT", property(body, "code"));
    }

    @Test
    void keepsAnyOtherConstraintFailureAsAnUnexpectedError() {
        DataIntegrityViolationException bug = new DataIntegrityViolationException("not null",
                new org.hibernate.exception.ConstraintViolationException("not null",
                        new SQLException("null value in column", "23502"), "course_cohort_name_nn"));

        ProblemDetail body = new ApiExceptionHandler().handleDataIntegrityViolation(bug,
                new MockHttpServletRequest("POST", "/api/course/course-cohorts"));

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR.value(), body.getStatus());
    }

    @Test
    void reportsAnUnmappedPathWithTheDocumentedError() throws Exception {
        mockMvc.perform(get("/api/course/does-not-exist"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status", is(404)))
                .andExpect(jsonPath("$.type", is("https://tpi.utn.frc/errors/route-not-found")))
                .andExpect(jsonPath("$.code", is("ROUTE_NOT_FOUND")))
                .andExpect(jsonPath("$.message", is(UNKNOWN_ROUTE)));
    }

    @Test
    void keepsAnsweringBusinessRuleFailuresWithTheDocumentedError() throws Exception {
        mockMvc.perform(get("/api/course/institution").param("name", "UTN Inexistente"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status", is(404)))
                .andExpect(jsonPath("$.code", is("NOT_FOUND")))
                .andExpect(jsonPath("$.message", is("Institution not found")));

        assertEquals(0, institutionRepository.count());
    }

    @Test
    void reportsTheInterpolationParamsOfEveryBodySizeViolation() throws Exception {
        String body = """
                {"institution_id": "%s", "name": "%s"}
                """.formatted(UUID.randomUUID(), "x".repeat(201));

        mockMvc.perform(post("/api/course/course-base")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("VALIDATION_ERROR")))
                .andExpect(jsonPath("$.errors", hasSize(1)))
                .andExpect(jsonPath("$.errors[0].field", is("name")))
                .andExpect(jsonPath("$.errors[0].code", is("VALIDATION_TOO_LONG")))
                .andExpect(jsonPath("$.errors[0].params.min", is(1)))
                .andExpect(jsonPath("$.errors[0].params.max", is(200)));

        mockMvc.perform(post("/api/course/course-base")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"institution_id\": \"%s\", \"name\": \"\"}".formatted(UUID.randomUUID())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field", is("name")))
                .andExpect(jsonPath("$.errors[0].code", is("VALIDATION_TOO_SHORT")))
                .andExpect(jsonPath("$.errors[0].params.min", is(1)))
                .andExpect(jsonPath("$.errors[0].params.max", is(200)));
    }

    @Test
    void keepsEveryAttendanceRuleCodeInsideTheErrorCodeContract() {
        ATTENDANCE_RULE_CODES.forEach(code -> assertDoesNotThrow(
                () -> CourseErrorCodeDto.fromValue(code),
                code + " must be documented in the CourseErrorCode enum of swagger.yaml"));
    }

    @Test
    void keepsEveryNameConflictCodeInsideTheErrorCodeContract() {
        for (NameConflictException.Code code : NameConflictException.Code.values()) {
            assertDoesNotThrow(() -> CourseErrorCodeDto.fromValue(code.name()),
                    code + " must be documented in the CourseErrorCode enum of swagger.yaml");
        }
    }

    @Test
    void keepsEveryCohortArchiveConflictCodeInsideTheErrorCodeContract() {
        for (CohortArchiveConflictCodeDto code : CohortArchiveConflictCodeDto.values()) {
            assertDoesNotThrow(() -> CourseErrorCodeDto.fromValue(code.name()),
                    code + " must be documented in the CourseErrorCode enum of swagger.yaml");
        }
    }

    @Test
    void serializesACourseExceptionWithItsCodeParamsAndDetail() {
        MockHttpServletRequest request =
                new MockHttpServletRequest("GET", "/api/course/course-cohorts");
        request.addHeader(IdentityHeaders.REQUEST_ID, "req-42");
        CourseException rejection = new CourseException(HttpStatus.CONFLICT,
                CourseErrorCodeDto.COURSE_COHORT_FULL, Map.of("maxStudents", 30),
                "The cohort already reached its student limit");

        ProblemDetail body = new ApiExceptionHandler().handleCourseException(rejection, request);

        assertEquals(HttpStatus.CONFLICT.value(), body.getStatus());
        assertEquals("COURSE_COHORT_FULL", property(body, "code"));
        assertEquals(Map.of("maxStudents", 30), property(body, "params"));
        assertEquals("The cohort already reached its student limit", body.getDetail());
        assertEquals("The cohort already reached its student limit", property(body, "message"));
        assertEquals("req-42", property(body, "request_id"));
    }

    @Test
    void acceptsACourseExceptionWhoseParamsCarryNullValues() {
        Map<String, Object> params = new HashMap<>();
        params.put("allowed", null);
        CourseException rejection = new CourseException(HttpStatus.BAD_REQUEST,
                CourseErrorCodeDto.VALIDATION_ERROR, params, "The value is invalid");

        assertEquals(params, rejection.getParams());
        assertEquals(params, property(new ApiExceptionHandler().handleCourseException(rejection,
                new MockHttpServletRequest("POST", "/api/course/course-base")), "params"));
    }

    @Test
    void buildsACourseExceptionWithoutParamsThroughTheShortConstructor() {
        CourseException rejection = new CourseException(HttpStatus.CONFLICT,
                CourseErrorCodeDto.COURSE_SECTION_LOCKED, "The section is locked");

        assertEquals(Map.of(), rejection.getParams());

        ProblemDetail body = new ApiExceptionHandler().handleCourseException(rejection,
                new MockHttpServletRequest("PATCH", "/api/course/course-sections"));

        assertEquals("COURSE_SECTION_LOCKED", property(body, "code"));
        assertEquals(Map.of(), property(body, "params"));
        assertEquals("The section is locked", body.getDetail());
    }

    @Test
    void handlesCohortActivationRejectionsWithSpecificCodes() {
        MockHttpServletRequest request = new MockHttpServletRequest("PATCH", "/api/course/course-cohorts/activate");

        CourseException notDraft = new CourseException(HttpStatus.CONFLICT,
                CourseErrorCodeDto.COURSE_COHORT_NOT_DRAFT, Map.of("status", "ACTIVE"),
                "Only a DRAFT Course Cohort can be activated");
        ProblemDetail body1 = new ApiExceptionHandler().handleCourseException(notDraft, request);
        assertEquals(HttpStatus.CONFLICT.value(), body1.getStatus());
        assertEquals("COURSE_COHORT_NOT_DRAFT", property(body1, "code"));
        assertEquals(Map.of("status", "ACTIVE"), property(body1, "params"));

        CourseException rosterEmpty = new CourseException(HttpStatus.CONFLICT,
                CourseErrorCodeDto.COURSE_COHORT_ROSTER_EMPTY,
                "Course Cohort requires at least one active roster entry");
        ProblemDetail body2 = new ApiExceptionHandler().handleCourseException(rosterEmpty, request);
        assertEquals(HttpStatus.CONFLICT.value(), body2.getStatus());
        assertEquals("COURSE_COHORT_ROSTER_EMPTY", property(body2, "code"));

        CourseException calibrationNotApproved = new CourseException(HttpStatus.CONFLICT,
                CourseErrorCodeDto.COURSE_COHORT_CALIBRATION_NOT_APPROVED, Map.of("calibrationStatus", "PENDING"),
                "Course Cohort calibration must be APPROVED");
        ProblemDetail body3 = new ApiExceptionHandler().handleCourseException(calibrationNotApproved, request);
        assertEquals(HttpStatus.CONFLICT.value(), body3.getStatus());
        assertEquals("COURSE_COHORT_CALIBRATION_NOT_APPROVED", property(body3, "code"));
        assertEquals(Map.of("calibrationStatus", "PENDING"), property(body3, "params"));
    }

    private static Object property(ProblemDetail body, String name) {
        return body.getProperties().get(name);
    }

    private CourseCohort seedCohort() {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase courseBase = courseBaseRepository.save(
                TestOrganization.courseBase(institution, "Programación IV", "Descripción"));
        return courseCohortRepository.save(
                new CourseCohort(courseBase, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 7, 31)));
    }
}
