package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDate;
import java.util.UUID;

import static org.hamcrest.Matchers.matchesPattern;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Invitation code tests that deliberately run WITHOUT {@code @Transactional}.
 *
 * <p>A transactional test keeps the Hibernate session open for the whole test,
 * which hides {@code LazyInitializationException} raised when a controller maps
 * an entity after the transaction closed. This class reproduces the production
 * setup, where {@code spring.jpa.open-in-view} is disabled.</p>
 */
@SpringBootTest(properties = "spring.jpa.open-in-view=false")
class InvitationCodeApiControllerTest {

    private static final String PROFESSOR_ID = "99999999-9999-9999-9999-999999999999";

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private EnrollmentRepository enrollmentRepository;

    @Autowired
    private StudentRosterRepository studentRosterRepository;

    @Autowired
    private CourseCohortProfessorRepository courseCohortProfessorRepository;

    @Autowired
    private CourseCohortRepository courseCohortRepository;

    @Autowired
    private CourseBaseRepository courseBaseRepository;

    @Autowired
    private InstitutionRepository institutionRepository;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(post("/")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", PROFESSOR_ID)
                        .header("X-User-Roles", "PROFESSOR"))
                .build();
        cleanDatabase();
    }

    @AfterEach
    void tearDown() {
        cleanDatabase();
    }

    private void cleanDatabase() {
        enrollmentRepository.deleteAll();
        studentRosterRepository.deleteAll();
        courseCohortProfessorRepository.deleteAll();
        courseCohortRepository.deleteAll();
        courseBaseRepository.deleteAll();
        institutionRepository.deleteAll();
    }

    private CourseCohort persistCohortWithProfessor(CohortStatus status) {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase courseBase = courseBaseRepository.save(
                TestOrganization.courseBase(institution, "Programacion IV", "Descripcion"));
        CourseCohort cohort = new CourseCohort(courseBase, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 7, 31));
        cohort.setStatus(status);
        cohort.setInvitationCode("CODIGOPREVIO");
        CourseCohort saved = courseCohortRepository.save(cohort);
        courseCohortProfessorRepository.save(CourseCohortProfessor.builder()
                .courseCohort(saved)
                .professorId(UUID.fromString(PROFESSOR_ID))
                .role(CohortProfessorRole.PROFESSOR)
                .active(true)
                .build());
        return saved;
    }

    private CourseCohort persistOtherActiveCohort(String invitationCode) {
        CourseBase courseBase = courseBaseRepository.findAll().getFirst();
        CourseCohort other = new CourseCohort(courseBase, LocalDate.of(2026, 8, 1), LocalDate.of(2026, 11, 30));
        other.setStatus(CohortStatus.ACTIVE);
        other.setInvitationCode(invitationCode);
        return courseCohortRepository.save(other);
    }

    private String storedCode(UUID cohortId) {
        return courseCohortRepository.findById(cohortId).orElseThrow().getInvitationCode();
    }

    private static String codeBody(String code) {
        return "{\"invitation_code\":\"" + code + "\"}";
    }

    private ResultActions putCode(UUID cohortId, String body) throws Exception {
        return mockMvc.perform(put(invitationCodePath(cohortId))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private String invitationCodePath(UUID cohortId) {
        return "/api/course/course-cohorts/" + cohortId + "/invitation-code";
    }

    @Test
    void generatesAnInvitationCodeWithoutAnOpenSession() throws Exception {
        CourseCohort cohort = persistCohortWithProfessor(CohortStatus.ACTIVE);

        mockMvc.perform(post(invitationCodePath(cohort.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(cohort.getId().toString()))
                .andExpect(jsonPath("$.invitation_code",
                        matchesPattern("[ABCDEFGHJKLMNPQRSTUVWXYZ23456789]{10}")));

        assertNotNull(courseCohortRepository.findById(cohort.getId())
                .orElseThrow().getInvitationCode());
    }

    @Test
    void rejectsACohortThatNeverHadAnInvitationCode() throws Exception {
        CourseCohort cohort = persistCohortWithProfessor(CohortStatus.DRAFT);
        cohort.setInvitationCode(null);
        courseCohortRepository.save(cohort);

        mockMvc.perform(post(invitationCodePath(cohort.getId())))
                .andExpect(status().isConflict());
    }

    @Test
    void rejectsAnArchivedCohortWithoutAnOpenSession() throws Exception {
        CourseCohort cohort = persistCohortWithProfessor(CohortStatus.ARCHIVED);

        mockMvc.perform(post(invitationCodePath(cohort.getId())))
                .andExpect(status().isConflict());
    }

    // --- Codigo manual: camino feliz ---

    @Test
    void setsACustomCodeTrimmedAndUpperCased() throws Exception {
        CourseCohort cohort = persistCohortWithProfessor(CohortStatus.ACTIVE);

        putCode(cohort.getId(), codeBody("  mi-Codigo_26 "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(cohort.getId().toString()))
                .andExpect(jsonPath("$.invitation_code").value("MI-CODIGO_26"));

        assertEquals("MI-CODIGO_26", storedCode(cohort.getId()));
    }

    @Test
    void aGestorWithoutAssignmentCannotSetACustomCode() throws Exception {
        CourseCohort cohort = persistCohortWithProfessor(CohortStatus.ACTIVE);
        UUID gestorId = UUID.randomUUID();

        mockMvc.perform(put(invitationCodePath(cohort.getId()))
                        .header("X-User-Id", gestorId.toString())
                        .header("X-User-Roles", "GESTOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(codeBody("GESTOR-01")))
                .andExpect(status().isForbidden());

        courseCohortProfessorRepository.save(CourseCohortProfessor.builder()
                .courseCohort(cohort)
                .professorId(gestorId)
                .role(CohortProfessorRole.GESTOR)
                .active(true)
                .build());

        mockMvc.perform(put(invitationCodePath(cohort.getId()))
                        .header("X-User-Id", gestorId.toString())
                        .header("X-User-Roles", "GESTOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(codeBody("GESTOR-01")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.invitation_code").value("GESTOR-01"));
    }

    // --- Codigo manual: casos inversos ---

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "MI CODIGO", "A&B", "A/B", "A#B", "\u00f1andu", "A\u200BB"})
    void rejectsACodeWithAnInvalidFormat(String code) throws Exception {
        CourseCohort cohort = persistCohortWithProfessor(CohortStatus.ACTIVE);

        putCode(cohort.getId(), codeBody(code))
                .andExpect(status().isBadRequest());

        assertEquals("CODIGOPREVIO", storedCode(cohort.getId()));
    }

    @Test
    void rejectsACodeLongerThanTwentyCharacters() throws Exception {
        CourseCohort cohort = persistCohortWithProfessor(CohortStatus.ACTIVE);

        putCode(cohort.getId(), codeBody("A".repeat(21)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsTwentyOneCharactersEvenWhenPaddedWithSpaces() throws Exception {
        CourseCohort cohort = persistCohortWithProfessor(CohortStatus.ACTIVE);

        putCode(cohort.getId(), codeBody("  " + "C".repeat(21) + "  "))
                .andExpect(status().isBadRequest());

        assertEquals("CODIGOPREVIO", storedCode(cohort.getId()));
    }

    @Test
    void rejectsABodyWithoutTheCode() throws Exception {
        CourseCohort cohort = persistCohortWithProfessor(CohortStatus.ACTIVE);

        putCode(cohort.getId(), "{}")
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsACodeAnotherActiveCohortUses() throws Exception {
        CourseCohort cohort = persistCohortWithProfessor(CohortStatus.ACTIVE);
        persistOtherActiveCohort("OCUPADO-01");

        putCode(cohort.getId(), codeBody("ocupado-01"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message")
                        .value("The invitation code is already in use by another Course Cohort"));

        assertEquals("CODIGOPREVIO", storedCode(cohort.getId()));
    }

    @Test
    void rejectsACustomCodeOnAnArchivedCohort() throws Exception {
        CourseCohort cohort = persistCohortWithProfessor(CohortStatus.ARCHIVED);

        putCode(cohort.getId(), codeBody("NUEVO-01"))
                .andExpect(status().isConflict());
    }

    @Test
    void rejectsACustomCodeBeforeTheCohortIsActivated() throws Exception {
        CourseCohort cohort = persistCohortWithProfessor(CohortStatus.DRAFT);
        cohort.setInvitationCode(null);
        courseCohortRepository.save(cohort);

        putCode(cohort.getId(), codeBody("NUEVO-01"))
                .andExpect(status().isConflict());
    }

    @Test
    void aStudentCannotSetOrRegenerateTheCode() throws Exception {
        CourseCohort cohort = persistCohortWithProfessor(CohortStatus.ACTIVE);
        String studentId = UUID.randomUUID().toString();

        mockMvc.perform(put(invitationCodePath(cohort.getId()))
                        .header("X-User-Id", studentId)
                        .header("X-User-Roles", "STUDENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(codeBody("ALUMNO-01")))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(invitationCodePath(cohort.getId()))
                        .header("X-User-Id", studentId)
                        .header("X-User-Roles", "STUDENT"))
                .andExpect(status().isForbidden());

        assertEquals("CODIGOPREVIO", storedCode(cohort.getId()));
    }

    // --- Codigo manual: casos borde ---

    @Test
    void acceptsTheOneAndTwentyCharacterLimits() throws Exception {
        CourseCohort cohort = persistCohortWithProfessor(CohortStatus.ACTIVE);

        putCode(cohort.getId(), codeBody("x"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.invitation_code").value("X"));
        putCode(cohort.getId(), codeBody("b".repeat(20)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.invitation_code").value("B".repeat(20)));
    }

    @Test
    void acceptsTwentyCharactersPaddedWithSpaces() throws Exception {
        CourseCohort cohort = persistCohortWithProfessor(CohortStatus.ACTIVE);

        putCode(cohort.getId(), codeBody("   " + "d".repeat(20) + "   "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.invitation_code").value("D".repeat(20)));

        assertEquals("D".repeat(20), storedCode(cohort.getId()));
    }

    @Test
    void resendingTheCurrentCodeInAnotherCaseIsAccepted() throws Exception {
        CourseCohort cohort = persistCohortWithProfessor(CohortStatus.ACTIVE);

        putCode(cohort.getId(), codeBody("codigoprevio"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.invitation_code").value("CODIGOPREVIO"));
    }

    @Test
    void regeneratingReplacesACustomCodeWithARandomOne() throws Exception {
        CourseCohort cohort = persistCohortWithProfessor(CohortStatus.ACTIVE);
        putCode(cohort.getId(), codeBody("MANUAL-01")).andExpect(status().isOk());

        mockMvc.perform(post(invitationCodePath(cohort.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.invitation_code",
                        matchesPattern("[ABCDEFGHJKLMNPQRSTUVWXYZ23456789]{10}")));
    }
}
