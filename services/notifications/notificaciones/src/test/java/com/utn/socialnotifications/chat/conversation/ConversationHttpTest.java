package com.utn.socialnotifications.chat.conversation;

import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.controller.ConversationController;
import com.utn.socialnotifications.chat.controller.ConversationExceptionHandler;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.chat.directory.DirectoryLookup;
import com.utn.socialnotifications.chat.directory.UserDirectoryPort;
import com.utn.socialnotifications.chat.dto.CourseBody;
import com.utn.socialnotifications.chat.dto.DirectoryRequest;
import com.utn.socialnotifications.chat.dto.OpenConversationRequest;
import com.utn.socialnotifications.chat.dto.PersonBody;
import com.utn.socialnotifications.chat.roster.CourseRosterEntry;
import com.utn.socialnotifications.chat.roster.CourseRosterProjector;
import com.utn.socialnotifications.chat.roster.CourseRosterRepository;
import com.utn.socialnotifications.chat.roster.RosterPhase;
import com.utn.socialnotifications.chat.support.WireMockMvc;
import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Transactional
class ConversationHttpTest {

    private static final UUID ADA = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final UUID BEA = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
    private static final UUID CAL = UUID.fromString("ffffffff-ffff-ffff-ffff-ffffffffffff");
    private static final UUID TEO = UUID.fromString("cccccccc-cccc-cccc-cccc-cccccccccccc");
    private static final UUID ANA = UUID.fromString("dddddddd-dddd-dddd-dddd-dddddddddddd");
    private static final UUID GUY = UUID.fromString("eeeeeeee-eeee-eeee-eeee-eeeeeeeeeeee");
    private static final UUID COURSE = UUID.fromString("11111111-1111-1111-1111-111111111111");

    @Autowired
    private ConversationController conversationController;

    @Autowired
    private ConversationExceptionHandler conversationExceptionHandler;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CourseProjectionRepository courseProjectionRepository;

    @Autowired
    private CourseMembershipProjectionRepository membershipProjectionRepository;

    @Autowired
    private CourseRosterProjector roster;

    @Autowired
    private CourseRosterRepository rosterRows;

    @MockitoBean
    private UserDirectoryPort directoryPort;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        when(directoryPort.lookup(any(), any())).thenReturn(
                new DirectoryLookup(ADA, "STUDENT", "ACTIVE", "Ada", "Lovelace", "Ada Lovelace"));
        mockMvc = WireMockMvc.standalone(conversationController)
                .setControllerAdvice(conversationExceptionHandler)
                .build();
        // The teacher-student open validates the link against the projection (HU3/4), so the course
        // and the two memberships have to be projected for it to succeed.
        courseProjectionRepository.saveAndFlush(new CourseProjection(COURSE, Organizations.ORG_A, CourseStatus.ACTIVE, Instant.now()));
        membershipProjectionRepository.saveAndFlush(
                new CourseMembershipProjection(COURSE, ADA, ParticipantRole.STUDENT, Instant.now()));
        membershipProjectionRepository.saveAndFlush(
                new CourseMembershipProjection(COURSE, TEO, ParticipantRole.PROFESSOR, Instant.now()));
    }

    @Test
    void openingEitherSideReturnsTheSameRoom() throws Exception {
        String first = open(student(ADA), student(BEA), course(CoursePhase.ACTIVE));
        String second = open(student(BEA), student(ADA), course(CoursePhase.ACTIVE));

        org.junit.jupiter.api.Assertions.assertEquals(first, second);
    }

    @Test
    void aStudentAndTheirTeacherShareOneRoomWhoeverOpensIt() throws Exception {
        String byTheStudent = open(student(ADA), teacher(TEO), course(CoursePhase.ACTIVE));
        String byTheTeacher = open(teacher(TEO), student(ADA), course(CoursePhase.ACTIVE));

        org.junit.jupiter.api.Assertions.assertEquals(byTheStudent, byTheTeacher);
    }

    @Test
    void aPairThePolicyDoesNotAllowIsRefused() throws Exception {
        mockMvc.perform(post("/api/notifications/chat/conversations")
                        .header("X-Organization-Id", Organizations.ORG_A.toString())
                        .header("X-User-Id", ADA.toString()).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new OpenConversationRequest(
                                student(ADA), new PersonBody(GUY, ParticipantRole.GESTOR), null, null))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NOTIFICATIONS_CHAT_CONVERSATION_NOT_ALLOWED"));
    }

    @Test
    void aMemberListsWhoIsInTheRoomAndAStrangerCannot() throws Exception {
        String roomId = open(student(ADA), student(BEA), course(CoursePhase.ACTIVE));

        mockMvc.perform(get("/api/notifications/chat/conversations/" + roomId + "/members")
                        .header("X-User-Id", ADA.toString()).header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header("X-Organization-Id", Organizations.ORG_A.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$", hasItems(ADA.toString(), BEA.toString())));
        mockMvc.perform(get("/api/notifications/chat/conversations/" + roomId + "/members")
                        .header("X-User-Id", CAL.toString()).header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header("X-Organization-Id", Organizations.ORG_A.toString()))
                .andExpect(status().isForbidden());
    }

    @Test
    void askingOneselfIsNotEligible() throws Exception {
        mockMvc.perform(get("/api/notifications/chat/eligibility/" + ADA)
                        .header("X-User-Id", ADA.toString()).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eligible").value(false))
                .andExpect(jsonPath("$.shared_active_course_id").value(nullValue()));
    }

    @Test
    void aFabricatedCourseDoesNotRevealAClassmate() throws Exception {
        DirectoryRequest invented = new DirectoryRequest(
                student(ADA),
                List.of(student(ADA), student(CAL), teacher(TEO)),
                List.of(course(CoursePhase.ACTIVE)));

        mockMvc.perform(post("/api/notifications/chat/directory")
                        .header("X-User-Id", ADA.toString()).header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(invented)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.kind == 'STUDENT_PAIR')]").doesNotExist())
                .andExpect(jsonPath("$[?(@.kind == 'STUDENT_TEACHER')]").exists());
    }

    @Test
    void theDirectoryOffersClassmatesAndHidesThemOnceTheCourseIsInactive() throws Exception {
        roster.enrollActive(COURSE, ADA);
        roster.enrollActive(COURSE, BEA);
        DirectoryRequest active = new DirectoryRequest(
                student(ADA),
                List.of(student(ADA), student(BEA), teacher(TEO)),
                List.of(course(CoursePhase.ACTIVE)));
        mockMvc.perform(post("/api/notifications/chat/directory")
                        .header("X-User-Id", ADA.toString()).header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(active)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.kind == 'STUDENT_PAIR')]").exists())
                .andExpect(jsonPath("$[?(@.kind == 'GROUP')]").exists());

        for (CourseRosterEntry entry : rosterRows.findByCourseCohortId(COURSE)) {
            entry.setPhase(RosterPhase.ARCHIVED);
        }
        DirectoryRequest inactive = new DirectoryRequest(
                student(ADA),
                List.of(student(ADA), student(BEA), teacher(TEO)),
                List.of(course(CoursePhase.INACTIVE)));
        mockMvc.perform(post("/api/notifications/chat/directory")
                        .header("X-User-Id", ADA.toString()).header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(inactive)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.kind == 'STUDENT_PAIR')]").doesNotExist())
                .andExpect(jsonPath("$[?(@.kind == 'STUDENT_TEACHER')]").exists());
    }

    private String open(final PersonBody actor, final PersonBody peer, final CourseBody course) throws Exception {
        return open(actor, peer, course, null);
    }

    private String open(final PersonBody actor, final PersonBody peer, final CourseBody course, final String reason)
            throws Exception {
        if (actor.role() == ParticipantRole.STUDENT && peer.role() == ParticipantRole.STUDENT
                && course != null && course.phase() == CoursePhase.ACTIVE) {
            roster.enrollActive(course.id(), actor.id());
            roster.enrollActive(course.id(), peer.id());
        }
        var request = post("/api/notifications/chat/conversations")
                        .header("X-Organization-Id", Organizations.ORG_A.toString())
                        .header("X-User-Id", actor.id().toString())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ROLES, actor.role().name());
        MvcResult result = mockMvc.perform(request.contentType(MediaType.APPLICATION_JSON)
                        .content(json(new OpenConversationRequest(actor, peer, course, reason))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private PersonBody student(final UUID id) {
        return new PersonBody(id, ParticipantRole.STUDENT);
    }

    private PersonBody teacher(final UUID id) {
        return new PersonBody(id, ParticipantRole.PROFESSOR);
    }

    private CourseBody course(final CoursePhase phase) {
        return new CourseBody(COURSE, phase, List.of(ADA, BEA, CAL), List.of(TEO));
    }

    private String json(final Object body) throws Exception {
        return objectMapper.writeValueAsString(body);
    }
}
