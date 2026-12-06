package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.clients.UsersDirectoryClient;
import ar.edu.utn.frc.tup.p4.clients.UsersProfileClient;
import ar.edu.utn.frc.tup.p4.dtos.external.UserBatchRosterResponseDto;
import ar.edu.utn.frc.tup.p4.entities.CohortGroup;
import ar.edu.utn.frc.tup.p4.entities.CohortGroupMember;
import ar.edu.utn.frc.tup.p4.dtos.external.UserRosterByIdDto;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.entities.InvitationStatus;
import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.repositories.CohortGroupMemberRepository;
import ar.edu.utn.frc.tup.p4.repositories.CohortGroupRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentWithdrawalRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The search, filters and orders the participants and invitations lists apply in the
 * server, run against the real queries; Users is replaced by mocks.
 */
@SpringBootTest
class ParticipantsServerSearchIntegrationTest {

    private static final String PARTICIPANTS = "/api/course/course-cohorts/{cohortId}/participants";
    private static final String STUDENTS = "/api/course/course-cohorts/{cohortId}/students";

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private InstitutionRepository institutionRepository;

    @Autowired
    private CourseBaseRepository courseBaseRepository;

    @Autowired
    private CourseCohortRepository cohortRepository;

    @Autowired
    private CourseCohortProfessorRepository professorRepository;

    @Autowired
    private EnrollmentRepository enrollmentRepository;

    @Autowired
    private EnrollmentWithdrawalRepository withdrawalRepository;

    @Autowired
    private StudentRosterRepository rosterRepository;

    @Autowired
    private CohortGroupRepository groupRepository;

    @Autowired
    private CohortGroupMemberRepository memberRepository;

    @MockitoBean
    private UsersDirectoryClient directoryClient;

    @MockitoBean
    private UsersProfileClient profileClient;

    private MockMvc mockMvc;

    private CourseCohort cohort;

    @BeforeEach
    void setUp() {
        clean();
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(post("/")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", UUID.randomUUID().toString())
                        .header("X-User-Roles", "GESTOR")
                        .header(OrganizationScope.HEADER, TestOrganization.ID.toString()))
                .build();
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase base = courseBaseRepository.save(TestOrganization.courseBase(institution, "Base", "Desc"));
        cohort = cohortRepository.save(new CourseCohort(base, LocalDate.now(), LocalDate.now().plusMonths(4)));
    }

    @AfterEach
    void clean() {
        memberRepository.deleteAll();
        groupRepository.deleteAll();
        withdrawalRepository.deleteAll();
        enrollmentRepository.deleteAll();
        rosterRepository.deleteAll();
        professorRepository.deleteAll();
        cohortRepository.deleteAll();
        courseBaseRepository.deleteAll();
        institutionRepository.deleteAll();
    }

    private Enrollment student(String email, EnrollmentStatus status) {
        UUID studentId = UUID.randomUUID();
        rosterRepository.save(StudentRoster.builder()
                .courseCohort(cohort)
                .studentId(studentId)
                .institutionalEmail(email)
                .invitationStatus(InvitationStatus.ENROLLED)
                .active(true)
                .build());
        return enrollmentRepository.save(Enrollment.builder()
                .courseCohort(cohort)
                .studentId(studentId)
                .institutionalEmail(email)
                .enrollmentType("ROSTER_MATCH")
                .status(status)
                .active(true)
                .build());
    }

    private void pendingRosterEntry(String email, InvitationStatus status) {
        rosterRepository.save(StudentRoster.builder()
                .courseCohort(cohort)
                .institutionalEmail(email)
                .invitationStatus(status)
                .active(true)
                .build());
    }

    private void inGroup(Enrollment enrollment) {
        CohortGroup group = new CohortGroup();
        group.setName("Grupo 1");
        group.setCourseCohort(cohort);
        group.setActive(true);
        groupRepository.save(group);
        memberRepository.save(CohortGroupMember.builder()
                .cohortGroup(group).enrollment(enrollment).active(true).build());
    }

    private static UserBatchRosterResponseDto account(String email, String first, String last, Instant login) {
        return new UserBatchRosterResponseDto(UUID.randomUUID(), email, first, last, first + " " + last,
                "STUDENT", "ACTIVE", login, "REGISTERED");
    }

    @Test
    void statusesGroupAndSearchByNameFilterBeforeCounting() throws Exception {
        Enrollment grouped = student("grouped@test.com", EnrollmentStatus.VALIDATED);
        inGroup(grouped);
        student("ana@test.com", EnrollmentStatus.VALIDATED);
        student("rejected@test.com", EnrollmentStatus.REJECTED);
        pendingRosterEntry("pending@test.com", InvitationStatus.SENT);
        professorRepository.save(new CourseCohortProfessor(cohort, UUID.randomUUID(), CohortProfessorRole.PROFESSOR));

        // Active and pending, which is what the list shows without a status filter.
        mockMvc.perform(get(PARTICIPANTS + "?status=PENDING,VALIDATED,ACTIVE", cohort.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements", is(4)));
        // Repeated parameters mean the same; without a group the teaching staff stays.
        mockMvc.perform(get(PARTICIPANTS + "?status=VALIDATED&status=ACTIVE&without_group=true", cohort.getId()))
                .andExpect(jsonPath("$.total_elements", is(2)));
        // Users answers that Ana's account is the one called "Ana López"; the roster has no names.
        when(directoryClient.search(eq("lópez"), any()))
                .thenReturn(new UsersDirectoryClient.Matches(List.of("ana@test.com"), List.of()));
        mockMvc.perform(get(PARTICIPANTS + "?search=lópez", cohort.getId()))
                .andExpect(jsonPath("$.total_elements", is(1)))
                .andExpect(jsonPath("$.content[0].email", is("ana@test.com")));
        mockMvc.perform(get(PARTICIPANTS + "?status=NOPE", cohort.getId()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void nameAndConnectionOrdersUseTheAccountsOfUsersAndPaginateTheOrderedList() throws Exception {
        student("zapata@test.com", EnrollmentStatus.VALIDATED);
        student("alonso@test.com", EnrollmentStatus.VALIDATED);
        student("nobody@test.com", EnrollmentStatus.VALIDATED);
        when(profileClient.fetchProfilesByEmails(anyList(), any())).thenReturn(List.of(
                account("zapata@test.com", "Pedro", "Zapata", Instant.parse("2026-11-10T10:00:00Z")),
                account("alonso@test.com", "Ana", "Alonso", Instant.parse("2026-11-01T10:00:00Z"))));

        mockMvc.perform(get(PARTICIPANTS + "?sort=NAME&size=2", cohort.getId()))
                .andExpect(jsonPath("$.total_elements", is(3)))
                .andExpect(jsonPath("$.content[*].email", contains("alonso@test.com", "zapata@test.com")));
        mockMvc.perform(get(PARTICIPANTS + "?sort=NAME&size=2&page=1", cohort.getId()))
                .andExpect(jsonPath("$.content[*].email", contains("nobody@test.com")));
        mockMvc.perform(get(PARTICIPANTS + "?sort=NEWEST_CONNECTION&size=1", cohort.getId()))
                .andExpect(jsonPath("$.content[0].email", is("zapata@test.com")));
        mockMvc.perform(get(PARTICIPANTS + "?sort=AGE", cohort.getId()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void staffWithoutAStoredEmailIsFoundByTheNameOfItsAccountAndShowsTheEmailOfUsers() throws Exception {
        student("ana@test.com", EnrollmentStatus.VALIDATED);
        UUID professorId = UUID.randomUUID();
        // Assigned before Courses stored the email: the row carries none.
        professorRepository.save(new CourseCohortProfessor(cohort, professorId, CohortProfessorRole.PROFESSOR));
        when(directoryClient.search(eq("garcía"), any())).thenReturn(
                new UsersDirectoryClient.Matches(List.of("garcia@test.com"), List.of(professorId)));
        when(profileClient.fetchRosterByIds(anyCollection(), any())).thenReturn(List.of(
                new UserRosterByIdDto(professorId, true, "Luis", "García", "garcia@test.com", null)));

        mockMvc.perform(get(PARTICIPANTS + "?search=garcía", cohort.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements", is(1)))
                .andExpect(jsonPath("$.content[0].user_id", is(professorId.toString())))
                .andExpect(jsonPath("$.content[0].email", is("garcia@test.com")))
                .andExpect(jsonPath("$.content[0].first_name", is("Luis")));
        mockMvc.perform(get(PARTICIPANTS + "?role=PROFESSOR", cohort.getId()))
                .andExpect(jsonPath("$.content[0].email", is("garcia@test.com")));
    }

    @Test
    void invitationsListFindsAnEntryByTheNameOfItsAccount() throws Exception {
        pendingRosterEntry("ana@test.com", InvitationStatus.SENT);
        pendingRosterEntry("luis@test.com", InvitationStatus.SENT);
        pendingRosterEntry("eva@test.com", InvitationStatus.FAILED);
        when(directoryClient.search(eq("ana"), any())).thenReturn(
                new UsersDirectoryClient.Matches(List.of("ana@test.com", "eva@test.com"), List.of()));
        when(profileClient.fetchProfilesByEmails(anyList(), any())).thenReturn(List.of(
                account("ana@test.com", "Ana", "López", null)));

        mockMvc.perform(get(STUDENTS + "?search=ana", cohort.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(2)));
        mockMvc.perform(get(STUDENTS + "?search=ana&invitationStatus=SENT", cohort.getId()))
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].first_name", is("Ana")))
                .andExpect(jsonPath("$.content[0].last_name", is("López")));
    }
}
