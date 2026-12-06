package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.clients.UsersProfileClient;
import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.dtos.CreateCourseCohortRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.external.UserBatchRosterResponseDto;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.entities.InvitationStatus;
import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CohortInvitationsRequested;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CourseCohortService;
import ar.edu.utn.frc.tup.p4.services.invitation.CohortInvitationsDispatcher;
import ar.edu.utn.frc.tup.p4.services.studentRoster.StudentRosterEntryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The panel the professor follows the invitations of a cohort from, through the real endpoints. */
@SpringBootTest
@RecordApplicationEvents
class InvitationsApiControllerTest {

    private static final UUID GESTOR_ID = UUID.randomUUID();

    private static final UUID PROFESSOR_ID = UUID.randomUUID();

    private static final UUID UNATTACHED_ID = UUID.randomUUID();

    private static final String BASE = "/api/course/course-cohorts/{cohortId}";

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private CourseBaseRepository courseBaseRepository;

    @Autowired
    private InstitutionRepository institutionRepository;

    @Autowired
    private StudentRosterRepository rosterRepository;

    @Autowired
    private CourseCohortRepository cohortRepository;

    @Autowired
    private CourseCohortService courseCohortService;

    @Autowired
    private ApplicationEvents events;

    @MockitoBean
    private CohortInvitationsDispatcher dispatcher;

    @MockitoBean
    private UsersProfileClient usersProfileClient;

    @BeforeEach
    void cleanDatabase() {
        rosterRepository.deleteAll();
        cohortRepository.deleteAll();
        courseBaseRepository.deleteAll();
        institutionRepository.deleteAll();
    }

    private MockMvc mvc(UUID userId, String... roles) {
        return MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(post("/")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", userId.toString())
                        .header("X-User-Roles", String.join(",", roles)))
                .build();
    }

    private MockMvc gestor() {
        return mvc(GESTOR_ID, "GESTOR");
    }

    private UUID cohort(CohortStatus status) {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase base = courseBaseRepository.save(TestOrganization.courseBase(institution, "Programacion IV", "Desc"));
        CourseCohort created = courseCohortService.create(new CreateCourseCohortRequestDto()
                .courseBaseId(base.getId())
                .professorId(PROFESSOR_ID)
                .startDate(LocalDate.now().plusDays(1))
                .endDate(LocalDate.now().plusMonths(4)));
        created.setStatus(status);
        return cohortRepository.save(created).getId();
    }

    private StudentRoster entry(UUID cohortId, String email, InvitationStatus status,
                                Consumer<StudentRoster> customize) {
        StudentRoster row = StudentRoster.builder()
                .courseCohort(CourseCohort.builder().id(cohortId).build())
                .institutionalEmail(email)
                .invitationStatus(status)
                .createdUser(GESTOR_ID)
                .active(true)
                .build();
        customize.accept(row);
        return rosterRepository.save(row);
    }

    private StudentRoster entry(UUID cohortId, String email, InvitationStatus status) {
        return entry(cohortId, email, status, row -> { });
    }

    private List<CohortInvitationsRequested> requests() {
        return events.stream(CohortInvitationsRequested.class).toList();
    }

    // --- summary ------------------------------------------------------------

    @Test
    void summaryCountsEveryStatusIncludingTheEmptyOnes() throws Exception {
        UUID cohortId = cohort(CohortStatus.ACTIVE);
        entry(cohortId, "a@test.com", InvitationStatus.SENT);
        entry(cohortId, "b@test.com", InvitationStatus.SENT);
        entry(cohortId, "c@test.com", InvitationStatus.FAILED);

        gestor().perform(get(BASE + "/invitations/summary", cohortId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.counts.SENT").value(2))
                .andExpect(jsonPath("$.counts.FAILED").value(1))
                .andExpect(jsonPath("$.counts.QUEUED").value(0))
                .andExpect(jsonPath("$.counts.PENDING_SEND").value(0))
                .andExpect(jsonPath("$.registration_alert_days").value(7));
    }

    @Test
    void summaryCountsWhoDidNotFinishAfterTheAlertDaysAndTheExpiredLinks() throws Exception {
        UUID cohortId = cohort(CohortStatus.ACTIVE);
        Instant now = Instant.now();
        entry(cohortId, "old@test.com", InvitationStatus.SENT, row -> row.setLastSentAt(now.minus(8, ChronoUnit.DAYS)));
        entry(cohortId, "new@test.com", InvitationStatus.SENT, row -> row.setLastSentAt(now.minus(1, ChronoUnit.DAYS)));
        entry(cohortId, "reg@test.com", InvitationStatus.REGISTERED,
                row -> row.setInvitedAt(now.minus(10, ChronoUnit.DAYS)));
        entry(cohortId, "exp@test.com", InvitationStatus.QUEUED, row -> {
            row.setInvitedAt(now.minus(1, ChronoUnit.HOURS));
            row.setLinkExpiresAt(now.minus(1, ChronoUnit.MINUTES));
        });
        entry(cohortId, "done@test.com", InvitationStatus.ENROLLED, row -> row.setLastSentAt(now.minus(30, ChronoUnit.DAYS)));

        gestor().perform(get(BASE + "/invitations/summary", cohortId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unfinished_after_alert_days").value(2))
                .andExpect(jsonPath("$.expired_count").value(1));
    }

    // --- report -------------------------------------------------------------

    @Test
    void reportListsOnlyFailedAndBouncedByDefaultOrderedByEmail() throws Exception {
        UUID cohortId = cohort(CohortStatus.ACTIVE);
        entry(cohortId, "zeta@test.com", InvitationStatus.BOUNCED, row -> row.setBounceReason("no such mailbox"));
        entry(cohortId, "alfa@test.com", InvitationStatus.FAILED, row -> row.setBounceReason("relay 550"));
        entry(cohortId, "ok@test.com", InvitationStatus.SENT);

        gestor().perform(get(BASE + "/invitations/report", cohortId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.content[0].institutional_email").value("alfa@test.com"))
                .andExpect(jsonPath("$.content[0].invitation_status").value("FAILED"))
                .andExpect(jsonPath("$.content[0].reason").value("relay 550"))
                .andExpect(jsonPath("$.content[1].institutional_email").value("zeta@test.com"));
    }

    @Test
    void reportAcceptsOtherStatusesAsACommaSeparatedList() throws Exception {
        UUID cohortId = cohort(CohortStatus.ACTIVE);
        entry(cohortId, "a@test.com", InvitationStatus.SENT);
        entry(cohortId, "b@test.com", InvitationStatus.LOCKED);
        entry(cohortId, "c@test.com", InvitationStatus.FAILED);

        gestor().perform(get(BASE + "/invitations/report?status=SENT,LOCKED", cohortId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(2)));
    }

    @Test
    void reportRejectsAnUnknownStatus() throws Exception {
        UUID cohortId = cohort(CohortStatus.ACTIVE);

        gestor().perform(get(BASE + "/invitations/report?status=MAYBE", cohortId))
                .andExpect(status().isBadRequest());
    }

    @Test
    void csvReportCarriesTheColumnsAndDefusesAFormulaInTheReason() throws Exception {
        UUID cohortId = cohort(CohortStatus.ACTIVE);
        entry(cohortId, "a@test.com", InvitationStatus.FAILED, row -> row.setBounceReason("=HYPERLINK(\"x\")"));
        entry(cohortId, "b@test.com", InvitationStatus.BOUNCED, row -> {
            row.setBounceReason("mailbox full, try later");
            row.setSendAttempts(2);
        });

        // Only a@test.com has an account: b@test.com keeps its name cells empty.
        when(usersProfileClient.fetchProfilesByEmails(anyList(), any())).thenReturn(List.of(
                new UserBatchRosterResponseDto(UUID.randomUUID(), "A@test.com", "Ana", "López, Pérez",
                        "Ana López, Pérez", "STUDENT", "ACTIVE", null, "REGISTERED")));

        gestor().perform(get(BASE + "/invitations/report/csv", cohortId))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/csv"))
                .andExpect(header().string("Content-Disposition",
                        containsString("invitation-report-" + cohortId + ".csv")))
                .andExpect(content().string(containsString(
                        "institutional_email,first_name,last_name,status,reason,failed_at,send_attempts")))
                .andExpect(content().string(containsString(
                        "a@test.com,Ana,\"López, Pérez\",FAILED,\"'=HYPERLINK(\"\"x\"\")\",,0")))
                .andExpect(content().string(containsString(
                        "b@test.com,,,BOUNCED,\"mailbox full, try later\",,2")));
    }

    @Test
    void csvReportGoesWithoutNamesWhenUsersDoesNotAnswer() throws Exception {
        UUID cohortId = cohort(CohortStatus.ACTIVE);
        entry(cohortId, "a@test.com", InvitationStatus.FAILED);
        when(usersProfileClient.fetchProfilesByEmails(anyList(), any()))
                .thenThrow(new IllegalStateException("users down"));

        gestor().perform(get(BASE + "/invitations/report/csv", cohortId))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("a@test.com,,,FAILED,,,0")));
    }

    // --- send ---------------------------------------------------------------

    @Test
    void sendInvitesTheEntriesNobodyInvitedYetOfAnActiveCohort() throws Exception {
        UUID cohortId = cohort(CohortStatus.ACTIVE);
        StudentRoster first = entry(cohortId, "a@test.com", InvitationStatus.NOT_INVITED);
        entry(cohortId, "b@test.com", InvitationStatus.NOT_INVITED);
        entry(cohortId, "c@test.com", InvitationStatus.SENT);

        gestor().perform(post(BASE + "/invitations/send", cohortId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.invited").value(2));

        assertEquals(1, requests().size());
        assertEquals(2, requests().get(0).entries().size());
        assertEquals(InvitationStatus.PENDING_SEND,
                rosterRepository.findById(first.getId()).orElseThrow().getInvitationStatus());
        gestor().perform(post(BASE + "/invitations/send", cohortId))
                .andExpect(jsonPath("$.invited").value(0));
    }

    @Test
    void sendIsRejectedForACohortThatIsNotActive() throws Exception {
        UUID cohortId = cohort(CohortStatus.DRAFT);
        entry(cohortId, "a@test.com", InvitationStatus.NOT_INVITED);

        gestor().perform(post(BASE + "/invitations/send", cohortId))
                .andExpect(status().isConflict());

        assertEquals(0, requests().size());
    }

    // --- resend -------------------------------------------------------------

    private String resendBody(UUID... ids) {
        StringBuilder json = new StringBuilder("{\"roster_entry_ids\":[");
        for (int index = 0; index < ids.length; index++) {
            json.append(index == 0 ? "" : ",").append('"').append(ids[index]).append('"');
        }
        return json.append("]}").toString();
    }

    @Test
    void resendInvitesAgainTheEligibleEntriesAndExplainsTheOthers() throws Exception {
        UUID cohortId = cohort(CohortStatus.ACTIVE);
        StudentRoster sent = entry(cohortId, "a@test.com", InvitationStatus.SENT);
        StudentRoster enrolled = entry(cohortId, "b@test.com", InvitationStatus.ENROLLED);
        StudentRoster inFlight = entry(cohortId, "c@test.com", InvitationStatus.PENDING_SEND);
        UUID stranger = UUID.randomUUID();

        gestor().perform(post(BASE + "/invitations/resend", cohortId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(resendBody(sent.getId(), enrolled.getId(), inFlight.getId(), stranger)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resent").value(1))
                .andExpect(jsonPath("$.rejected", hasSize(3)));

        assertEquals(1, requests().size());
        assertEquals(true, requests().get(0).resend());
        assertEquals(sent.getId(), requests().get(0).entries().get(0).rosterEntryId());
        StudentRoster saved = rosterRepository.findById(sent.getId()).orElseThrow();
        assertEquals(InvitationStatus.PENDING_SEND, saved.getInvitationStatus());
        assertEquals(true, saved.isLastBatchResend());
    }

    @Test
    void resendClearsThePreviousFailureAndTheAlert() throws Exception {
        UUID cohortId = cohort(CohortStatus.ACTIVE);
        StudentRoster bounced = entry(cohortId, "a@test.com", InvitationStatus.BOUNCED, row -> {
            row.setBounceReason("no such mailbox");
            row.setBouncedAt(Instant.now());
            row.setAlertedAt(Instant.now());
        });

        gestor().perform(post(BASE + "/invitations/resend", cohortId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(resendBody(bounced.getId())))
                .andExpect(status().isOk());

        StudentRoster saved = rosterRepository.findById(bounced.getId()).orElseThrow();
        assertEquals(null, saved.getBounceReason());
        assertEquals(null, saved.getBouncedAt());
        assertEquals(null, saved.getAlertedAt());
    }

    @Test
    void resendIsRejectedWhenNoneOfTheEntriesCanBeInvitedAgain() throws Exception {
        UUID cohortId = cohort(CohortStatus.ACTIVE);
        StudentRoster enrolled = entry(cohortId, "a@test.com", InvitationStatus.ENROLLED);

        gestor().perform(post(BASE + "/invitations/resend", cohortId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(resendBody(enrolled.getId())))
                .andExpect(status().isConflict());

        assertEquals(0, requests().size());
    }

    @Test
    void resendIsRejectedForACohortThatIsNotActive() throws Exception {
        UUID cohortId = cohort(CohortStatus.DRAFT);
        StudentRoster sent = entry(cohortId, "a@test.com", InvitationStatus.SENT);

        gestor().perform(post(BASE + "/invitations/resend", cohortId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(resendBody(sent.getId())))
                .andExpect(status().isConflict());
    }

    @Test
    void resendRejectsAnEmptyList() throws Exception {
        UUID cohortId = cohort(CohortStatus.ACTIVE);

        gestor().perform(post(BASE + "/invitations/resend", cohortId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(resendBody()))
                .andExpect(status().isBadRequest());
    }

    // --- permissions --------------------------------------------------------

    @Test
    void aProfessorOfTheCohortCanUseThePanel() throws Exception {
        UUID cohortId = cohort(CohortStatus.ACTIVE);

        mvc(PROFESSOR_ID, "PROFESSOR").perform(get(BASE + "/invitations/summary", cohortId))
                .andExpect(status().isOk());
    }

    @Test
    void aProfessorWithoutAssignmentIsRefusedEverywhereWithTheSameGenericError() throws Exception {
        UUID cohortId = cohort(CohortStatus.ACTIVE);
        MockMvc stranger = mvc(UNATTACHED_ID, "PROFESSOR");

        stranger.perform(get(BASE + "/invitations/summary", cohortId)).andExpect(status().isForbidden());
        stranger.perform(get(BASE + "/invitations/report", cohortId)).andExpect(status().isForbidden());
        stranger.perform(get(BASE + "/invitations/report/csv", cohortId)).andExpect(status().isForbidden());
        stranger.perform(post(BASE + "/invitations/send", cohortId)).andExpect(status().isForbidden());
        stranger.perform(post(BASE + "/invitations/resend", cohortId)
                        .contentType(MediaType.APPLICATION_JSON).content(resendBody(UUID.randomUUID())))
                .andExpect(status().isForbidden());
    }

    @Test
    void aStudentCannotUseThePanel() throws Exception {
        UUID cohortId = cohort(CohortStatus.ACTIVE);

        mvc(UUID.randomUUID(), "STUDENT").perform(get(BASE + "/invitations/summary", cohortId))
                .andExpect(status().isForbidden());
    }

    @Test
    void theCohortThatDoesNotExistGetsTheSameForbiddenAsOneWithoutAccess() throws Exception {
        gestor().perform(get(BASE + "/invitations/summary", UUID.randomUUID()))
                .andExpect(status().isForbidden());
    }

    // --- roster listing -----------------------------------------------------

    @Test
    void theRosterListingShowsTheInvitationStateAndFiltersByIt() throws Exception {
        UUID cohortId = cohort(CohortStatus.ACTIVE);
        Instant now = Instant.now();
        entry(cohortId, "a@test.com", InvitationStatus.BOUNCED, row -> {
            row.setBounceReason("no such mailbox");
            row.setSendAttempts(2);
        });
        entry(cohortId, "b@test.com", InvitationStatus.QUEUED, row -> row.setLinkExpiresAt(now.minus(1, ChronoUnit.HOURS)));
        entry(cohortId, "c@test.com", InvitationStatus.NOT_INVITED);

        gestor().perform(get(BASE + "/students?invitationStatus=BOUNCED", cohortId)
                        .header(OrganizationScope.HEADER, TestOrganization.ID.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.content[0].institutional_email").value("a@test.com"))
                .andExpect(jsonPath("$.content[0].invitation_status").value("BOUNCED"))
                .andExpect(jsonPath("$.content[0].bounce_reason").value("no such mailbox"))
                .andExpect(jsonPath("$.content[0].send_attempts").value(2))
                .andExpect(jsonPath("$.content[0].id").exists());
        gestor().perform(get(BASE + "/students?invitationStatus=QUEUED&search=B@", cohortId)
                        .header(OrganizationScope.HEADER, TestOrganization.ID.toString()))
                .andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.content[0].link_expired").value(true));
        gestor().perform(get(BASE + "/students", cohortId)
                        .header(OrganizationScope.HEADER, TestOrganization.ID.toString()))
                .andExpect(jsonPath("$.total_elements").value(3));
    }

    // --- adding one email ---------------------------------------------------

    private String entryBody(String email) {
        return "{\"institutional_email\":\"" + email + "\"}";
    }

    @Test
    void addingAnEmailStoresItNormalizedAndLeavesItNotInvitedInADraft() throws Exception {
        UUID cohortId = cohort(CohortStatus.DRAFT);

        gestor().perform(post(BASE + "/student-roster/entries", cohortId)
                        .contentType(MediaType.APPLICATION_JSON).content(entryBody("  Ana@Test.com ")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.institutional_email").value("ana@test.com"))
                .andExpect(jsonPath("$.invitation_status").value("NOT_INVITED"))
                .andExpect(jsonPath("$.id").exists());

        assertEquals(0, requests().size());
    }

    @Test
    void addingAnEmailToAnActiveCohortInvitesItAtOnce() throws Exception {
        UUID cohortId = cohort(CohortStatus.ACTIVE);

        gestor().perform(post(BASE + "/student-roster/entries", cohortId)
                        .contentType(MediaType.APPLICATION_JSON).content(entryBody("ana@test.com")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.invitation_status").value("PENDING_SEND"));

        assertEquals(1, requests().size());
        assertEquals("ana@test.com", requests().get(0).entries().get(0).email());
    }

    @Test
    void addingAnEmailAlreadyInTheRosterIsABadRequestEvenIfTheCaseDiffers() throws Exception {
        UUID cohortId = cohort(CohortStatus.DRAFT);
        entry(cohortId, "Ana@Test.com", InvitationStatus.NOT_INVITED);

        gestor().perform(post(BASE + "/student-roster/entries", cohortId)
                        .contentType(MediaType.APPLICATION_JSON).content(entryBody("ana@test.com")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value(StudentRosterEntryService.EXISTING_EMAIL_MESSAGE));
    }

    @Test
    void addingSomethingThatIsNotAnEmailIsABadRequest() throws Exception {
        UUID cohortId = cohort(CohortStatus.DRAFT);

        gestor().perform(post(BASE + "/student-roster/entries", cohortId)
                        .contentType(MediaType.APPLICATION_JSON).content(entryBody("not-an-email")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void addingAnEmailAboveTheCapacityOfTheCohortIsRejected() throws Exception {
        UUID cohortId = cohort(CohortStatus.DRAFT);
        List<StudentRoster> rows = new ArrayList<>();
        for (int index = 0; index < 350; index++) {
            rows.add(StudentRoster.builder()
                    .courseCohort(CourseCohort.builder().id(cohortId).build())
                    .institutionalEmail("alumno" + index + "@test.com").active(true).build());
        }
        rosterRepository.saveAll(rows);

        gestor().perform(post(BASE + "/student-roster/entries", cohortId)
                        .contentType(MediaType.APPLICATION_JSON).content(entryBody("uno@test.com")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void addingAnEmailRequiresManagingTheCohort() throws Exception {
        UUID cohortId = cohort(CohortStatus.DRAFT);

        mvc(UNATTACHED_ID, "PROFESSOR").perform(post(BASE + "/student-roster/entries", cohortId)
                        .contentType(MediaType.APPLICATION_JSON).content(entryBody("ana@test.com")))
                .andExpect(status().isForbidden());
    }
}
