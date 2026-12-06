package com.utn.socialnotifications.chat.live;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.chat.directory.global.DirectoryPerson;
import com.utn.socialnotifications.chat.directory.global.DirectoryPersonRepository;
import com.utn.socialnotifications.chat.security.IdentityHeaders;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

/**
 * The batch presence endpoint over HTTP (HU3/18, T02).
 *
 * <p>The visibility rule runs against the real global directory; the presence itself is stubbed,
 * because Redis is not part of the test context and the point here is what the endpoint answers for
 * each kind of person, not how the key was read.</p>
 */
@SpringBootTest
@Transactional
@DisplayName("HU3/18 / T02 — Presence endpoint")
class ChatUserPresenceHttpTest {

    /** Endpoint under test. */
    private static final String PRESENCE_URL = "/api/notifications/chat/presence";

    private final UUID ana = UUID.randomUUID();
    private final UUID bruno = UUID.randomUUID();
    private final UUID stranger = UUID.randomUUID();
    private final UUID admin = UUID.randomUUID();

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private CourseProjectionRepository courseRepository;

    @Autowired
    private CourseMembershipProjectionRepository membershipRepository;

    @Autowired
    private DirectoryPersonRepository directoryRepository;

    @MockitoBean
    private ChatUserPresence presence;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
        final UUID shared = UUID.randomUUID();
        final UUID other = UUID.randomUUID();
        courseRepository.saveAndFlush(new CourseProjection(shared, Organizations.ORG_A, CourseStatus.ACTIVE, Instant.now()));
        courseRepository.saveAndFlush(new CourseProjection(other, Organizations.ORG_A, CourseStatus.ACTIVE, Instant.now()));
        enroll(shared, ana);
        enroll(shared, bruno);
        enroll(other, stranger);
        list(ana, "STUDENT");
        list(bruno, "STUDENT");
        list(stranger, "STUDENT");
        list(admin, "ADMIN");
    }

    @Test
    @DisplayName("Anybody of the directory shows their state, shared course or not, and an admin reads unknown")
    void anybodyOfTheDirectoryShowsTheirStateAndAnAdminReadsUnknown() throws Exception {
        when(presence.onlineAmong(any())).thenReturn(Optional.of(Set.of(bruno, admin)));

        mockMvc.perform(get(PRESENCE_URL).param("userIds", ids(bruno, stranger, admin))
                        .header(IdentityHeaders.USER_ID, ana).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].user_id").value(bruno.toString()))
                .andExpect(jsonPath("$[0].status").value("ONLINE"))
                .andExpect(jsonPath("$[1].user_id").value(stranger.toString()))
                .andExpect(jsonPath("$[1].status").value("OFFLINE"))
                .andExpect(jsonPath("$[2].user_id").value(admin.toString()))
                .andExpect(jsonPath("$[2].status").value("UNKNOWN"));
    }

    @Test
    @DisplayName("A classmate who is not connected reads offline")
    void aClassmateWhoIsNotConnectedReadsOffline() throws Exception {
        when(presence.onlineAmong(any())).thenReturn(Optional.of(Set.of()));

        mockMvc.perform(get(PRESENCE_URL).param("userIds", ids(bruno))
                        .header(IdentityHeaders.USER_ID, ana).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("OFFLINE"));
    }

    @Test
    @DisplayName("With presence unavailable even a classmate reads unknown")
    void withPresenceUnavailableEvenAClassmateReadsUnknown() throws Exception {
        when(presence.onlineAmong(any())).thenReturn(Optional.empty());

        mockMvc.perform(get(PRESENCE_URL).param("userIds", ids(bruno))
                        .header(IdentityHeaders.USER_ID, ana).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("UNKNOWN"));
    }

    @Test
    @DisplayName("Asking about more than the cap is refused")
    void askingAboutMoreThanTheCapIsRefused() throws Exception {
        final StringJoiner tooMany = new StringJoiner(",");
        for (int person = 0; person <= ChatUserPresenceService.MAX_USER_IDS; person++) {
            tooMany.add(UUID.randomUUID().toString());
        }

        mockMvc.perform(get(PRESENCE_URL).param("userIds", tooMany.toString())
                        .header(IdentityHeaders.USER_ID, ana).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString()))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Without the identity header there is nobody to answer for")
    void withoutTheIdentityHeaderThereIsNobodyToAnswerFor() throws Exception {
        mockMvc.perform(get(PRESENCE_URL).param("userIds", ids(bruno)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Asking about nobody answers an empty list")
    void askingAboutNobodyAnswersAnEmptyList() throws Exception {
        mockMvc.perform(get(PRESENCE_URL).header(IdentityHeaders.USER_ID, ana).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
    }

    private void enroll(final UUID courseId, final UUID userId) {
        membershipRepository.saveAndFlush(
                new CourseMembershipProjection(courseId, userId, ParticipantRole.STUDENT, Instant.now()));
    }

    private void list(final UUID userId, final String role) {
        final DirectoryPerson person = new DirectoryPerson(userId);
        person.apply("Nombre", "Apellido", role, DirectoryPerson.ACTIVE, Instant.now());
        directoryRepository.saveAndFlush(person);
    }

    private String ids(final UUID... userIds) {
        final StringJoiner joined = new StringJoiner(",");
        for (final UUID userId : userIds) {
            joined.add(userId.toString());
        }
        return joined.toString();
    }
}
