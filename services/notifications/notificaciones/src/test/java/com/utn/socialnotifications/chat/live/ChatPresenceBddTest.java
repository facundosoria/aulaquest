package com.utn.socialnotifications.chat.live;

import static org.mockito.ArgumentMatchers.any;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.utn.socialnotifications.chat.channel.CourseChannelProvisioningService;
import com.utn.socialnotifications.chat.conversation.ConversationKeys;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.chat.directory.global.DirectoryPerson;
import com.utn.socialnotifications.chat.directory.global.DirectoryPersonRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.security.IdentityHeaders;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

/**
 * Acceptance of online presence (HU3/18, T05), over HTTP.
 *
 * <p>Everything that decides <em>what the caller may know</em> runs for real: the global directory,
 * the course projection, the channel membership and both endpoints. The chat is global, so every
 * student and professor the directory lists shows presence, whatever course they are in. What is stubbed is
 * only <em>who happens to be connected</em>, because that lives in Redis and Redis is not part of
 * the test context.</p>
 *
 * <p>Two things are therefore covered elsewhere and not here. That a renewal writes a key with a
 * 60 s expiry is asserted by {@code ChatUserPresenceTest}: the window cannot be waited out in a
 * test, so the third scenario of the story is expressed as "Bruno stopped renewing, so Ana no
 * longer sees him", which is the observable half. That an outage degrades to no data is asserted by
 * {@code ChatRedisOutageTest} against a throwing template.</p>
 *
 * <p>Not transactional: provisioning a course channel runs in its own transaction and only sees
 * committed projection rows. Every scenario uses fresh identifiers.</p>
 */
@SpringBootTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@DisplayName("HU3/18 — Presencia online")
@SuppressWarnings({"PMD.CommentSize", "PMD.TooManyMethods"})
class ChatPresenceBddTest {

    /** Endpoint for the presence of people. */
    private static final String PRESENCE_URL = "/api/notifications/chat/presence";

    private final UUID ana = UUID.randomUUID();
    private final UUID bruno = UUID.randomUUID();
    private final UUID sofia = UUID.randomUUID();
    private final UUID profe = UUID.randomUUID();
    private final UUID outsider = UUID.randomUUID();

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private CourseChannelProvisioningService provisioning;

    @Autowired
    private CourseProjectionRepository courseRepository;

    @Autowired
    private CourseMembershipProjectionRepository membershipRepository;

    @Autowired
    private ChatChannelRepository channelRepository;

    @Autowired
    private ChatChannelMemberRepository channelMemberRepository;

    @Autowired
    private DirectoryPersonRepository directoryRepository;

    @MockitoBean
    private ChatUserPresence presence;

    private MockMvc mockMvc;

    /** Courses this scenario created, to take them back out. */
    private final List<UUID> createdCourses = new ArrayList<>();

    /** Channels this scenario provisioned. */
    private final List<UUID> createdChannels = new ArrayList<>();

    /** Memberships this scenario created, kept by reference so a deactivated one is deleted too. */
    private final List<CourseMembershipProjection> createdMemberships = new ArrayList<>();

    /** People this scenario put in the global directory. */
    private final Set<UUID> listedPeople = new LinkedHashSet<>();

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
        nobodyOnline();
    }

    @Test
    @DisplayName("Escenario 1: Bruno abre la aplicación y Ana ve su punto verde")
    void scenario1BrunoOpensTheApplication() throws Exception {
        final UUID course = activeCourse();
        enroll(course, ana, ParticipantRole.STUDENT);
        enroll(course, bruno, ParticipantRole.STUDENT);
        online(bruno);

        expectStatus(ana, bruno, "ONLINE");
    }

    @Test
    @DisplayName("Escenario 2: un grupal de 30 con 5 conectados muestra 5")
    void scenario2AGroupOfThirtyWithFiveConnected() throws Exception {
        final UUID course = activeCourse();
        enroll(course, ana, ParticipantRole.STUDENT);
        final List<UUID> connected = new ArrayList<>();
        for (int member = 0; member < 29; member++) {
            final UUID classmate = UUID.randomUUID();
            enroll(course, classmate, ParticipantRole.STUDENT);
            if (connected.size() < 5) {
                connected.add(classmate);
            }
        }
        final UUID channel = provisionGroup(course);
        online(connected.toArray(new UUID[0]));

        mockMvc.perform(countRequest(ana, channel))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(true))
                .andExpect(jsonPath("$.online").value(5));
    }

    @Test
    @DisplayName("Escenario 3: Bruno deja de dar señal y su punto verde desaparece")
    void scenario3BrunoStopsRenewing() throws Exception {
        final UUID course = activeCourse();
        enroll(course, ana, ParticipantRole.STUDENT);
        enroll(course, bruno, ParticipantRole.STUDENT);
        online(bruno);
        expectStatus(ana, bruno, "ONLINE");

        // His key expired, which is what closing the application leads to.
        nobodyOnline();

        expectStatus(ana, bruno, "OFFLINE");
    }

    @Test
    @DisplayName("CA3: alguien que no es del chat no puede consultar su presencia")
    void ca3AnOutsiderCannotReadTheChatPresence() throws Exception {
        final UUID course = activeCourse();
        enroll(course, ana, ParticipantRole.STUDENT);
        enroll(course, bruno, ParticipantRole.STUDENT);
        final UUID channel = provisionGroup(course);
        online(ana, bruno);

        mockMvc.perform(countRequest(outsider, channel))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false));
    }

    @Test
    @DisplayName("Alguien de otro curso también se ve, porque el chat es global")
    void somebodyFromAnotherCourseIsVisibleToo() throws Exception {
        final UUID mine = activeCourse();
        final UUID theirs = activeCourse();
        enroll(mine, ana, ParticipantRole.STUDENT);
        enroll(theirs, sofia, ParticipantRole.STUDENT);
        online(sofia);

        expectStatus(ana, sofia, "ONLINE");
    }

    @Test
    @DisplayName("Alguien sin ningún curso también se ve si está en el directorio")
    void somebodyWithNoCourseIsVisibleIfListed() throws Exception {
        list(ana, "STUDENT");
        list(sofia, "PROFESSOR");

        expectStatus(ana, sofia, "OFFLINE");
    }

    @Test
    @DisplayName("Un admin no habla en el chat, así que no muestra presencia")
    void anAdminShowsNoPresence() throws Exception {
        list(ana, "STUDENT");
        list(outsider, "ADMIN");
        online(outsider);

        expectStatus(ana, outsider, "UNKNOWN");
    }

    @Test
    @DisplayName("Quien no está en el directorio no se reporta como desconectado")
    void somebodyNotListedIsNotReportedOffline() throws Exception {
        list(ana, "STUDENT");

        expectStatus(ana, outsider, "UNKNOWN");
    }

    @Test
    @DisplayName("Un docente ve la presencia de su alumno")
    void aTeacherSeesTheirStudent() throws Exception {
        final UUID course = activeCourse();
        enroll(course, profe, ParticipantRole.PROFESSOR);
        enroll(course, bruno, ParticipantRole.STUDENT);
        online(bruno);

        expectStatus(profe, bruno, "ONLINE");
    }

    @Test
    @DisplayName("Y el alumno ve la del docente")
    void andTheStudentSeesTheTeacher() throws Exception {
        final UUID course = activeCourse();
        enroll(course, profe, ParticipantRole.PROFESSOR);
        enroll(course, bruno, ParticipantRole.STUDENT);
        online(profe);

        expectStatus(bruno, profe, "ONLINE");
    }

    @Test
    @DisplayName("Una cuenta desactivada deja de mostrar presencia")
    void aDeactivatedAccountStopsShowingPresence() throws Exception {
        final UUID course = activeCourse();
        enroll(course, ana, ParticipantRole.STUDENT);
        enroll(course, bruno, ParticipantRole.STUDENT);
        online(bruno);
        expectStatus(ana, bruno, "ONLINE");

        final DirectoryPerson deactivated = directoryRepository.findById(bruno).orElseThrow();
        deactivated.deactivate(Instant.now());
        directoryRepository.saveAndFlush(deactivated);

        expectStatus(ana, bruno, "UNKNOWN");
    }

    @Test
    @DisplayName("Quien dejó el curso sigue mostrando presencia, porque el chat es global")
    void somebodyWhoLeftTheCourseStillShowsPresence() throws Exception {
        final UUID course = activeCourse();
        enroll(course, ana, ParticipantRole.STUDENT);
        final CourseMembershipProjection leaving = enroll(course, bruno, ParticipantRole.STUDENT);
        online(bruno);
        expectStatus(ana, bruno, "ONLINE");

        leaving.deactivate(Instant.now());
        membershipRepository.saveAndFlush(leaving);

        expectStatus(ana, bruno, "ONLINE");
    }

    @Test
    @DisplayName("El contador cuenta a quien está conectado mirando otro chat")
    void theCounterCountsSomebodyLookingAtAnotherChat() throws Exception {
        final UUID course = activeCourse();
        enroll(course, ana, ParticipantRole.STUDENT);
        enroll(course, bruno, ParticipantRole.STUDENT);
        final UUID channel = provisionGroup(course);
        // Bruno never subscribed to this room; being online is enough, which is the whole point of
        // a global presence and what the per-channel one could not answer.
        online(bruno);

        mockMvc.perform(countRequest(ana, channel))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.online").value(1));
    }

    @Test
    @DisplayName("El contador no cuenta a los conectados de otro curso")
    void theCounterIgnoresOtherCourses() throws Exception {
        final UUID mine = activeCourse();
        final UUID theirs = activeCourse();
        enroll(mine, ana, ParticipantRole.STUDENT);
        enroll(theirs, sofia, ParticipantRole.STUDENT);
        final UUID channel = provisionGroup(mine);
        online(ana, sofia);

        mockMvc.perform(countRequest(ana, channel))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.online").value(1));
    }

    @Test
    @DisplayName("Quien salió del canal pero sigue en el curso igual cuenta")
    void somebodyOutOfTheChannelButStillInTheCourseStillCounts() throws Exception {
        final UUID course = activeCourse();
        enroll(course, ana, ParticipantRole.STUDENT);
        final UUID channel = provisionGroup(course);
        // Enrolled after the room was provisioned, so they are in the course and not in the room.
        enroll(course, bruno, ParticipantRole.STUDENT);
        online(bruno);

        // The line under the title counts the course, not the room.
        mockMvc.perform(countRequest(ana, channel))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.online").value(1));
    }

    @Test
    @DisplayName("Preguntar por uno mismo funciona")
    void askingAboutYourselfWorks() throws Exception {
        final UUID course = activeCourse();
        enroll(course, ana, ParticipantRole.STUDENT);
        online(ana);

        expectStatus(ana, ana, "ONLINE");
    }

    @Test
    @DisplayName("Sin datos de presencia no se muestra indicador en ningún lado")
    void withNoPresenceDataNoIndicatorAnywhere() throws Exception {
        final UUID course = activeCourse();
        enroll(course, ana, ParticipantRole.STUDENT);
        enroll(course, bruno, ParticipantRole.STUDENT);
        final UUID channel = provisionGroup(course);
        Mockito.doReturn(Optional.empty()).when(presence).onlineAmong(any());

        expectStatus(ana, bruno, "UNKNOWN");
        mockMvc.perform(countRequest(ana, channel))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false))
                .andExpect(jsonPath("$.online").value(0));
    }

    private void expectStatus(final UUID caller, final UUID about, final String expected) throws Exception {
        mockMvc.perform(get(PRESENCE_URL).param("userIds", about.toString())
                        .header(IdentityHeaders.USER_ID, caller).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].user_id").value(about.toString()))
                .andExpect(jsonPath("$[0].status").value(expected));
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder countRequest(
            final UUID caller, final UUID channelId) {
        return get("/api/notifications/chat/channels/" + channelId + "/presence/count")
                .header(IdentityHeaders.USER_ID, caller).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString());
    }

    @AfterEach
    void cleanUp() {
        // This suite commits, so it has to take its rows back out: other suites assert on global
        // counts and would read these as their own.
        for (final UUID channel : createdChannels) {
            channelMemberRepository.deleteAll(channelMemberRepository.findByChannelIdAndLeftAtIsNull(channel));
            channelRepository.deleteById(channel);
        }
        membershipRepository.deleteAll(createdMemberships);
        for (final UUID course : createdCourses) {
            courseRepository.deleteById(course);
        }
        directoryRepository.deleteAllById(listedPeople);
    }

    private UUID activeCourse() {
        final UUID courseId = UUID.randomUUID();
        courseRepository.saveAndFlush(new CourseProjection(courseId, Organizations.ORG_A, CourseStatus.ACTIVE, Instant.now()));
        createdCourses.add(courseId);
        return courseId;
    }

    private CourseMembershipProjection enroll(final UUID courseId, final UUID userId,
                                              final ParticipantRole role) {
        final CourseMembershipProjection saved = membershipRepository.saveAndFlush(
                new CourseMembershipProjection(courseId, userId, role, Instant.now()));
        createdMemberships.add(saved);
        list(userId, role.name());
        return saved;
    }

    /**
     * Puts somebody in the global directory as an active account.
     *
     * @param userId person.
     * @param role platform role.
     */
    private void list(final UUID userId, final String role) {
        final DirectoryPerson person = new DirectoryPerson(userId);
        person.apply("Nombre", "Apellido", role, DirectoryPerson.ACTIVE, Instant.now());
        directoryRepository.saveAndFlush(person);
        listedPeople.add(userId);
    }

    private UUID provisionGroup(final UUID courseId) {
        provisioning.provision(courseId);
        final UUID channelId = channelRepository.findByPairKey(ConversationKeys.group(courseId)).orElseThrow().getId();
        createdChannels.add(channelId);
        return channelId;
    }

    /**
     * Makes exactly these people connected, answering like the real presence does.
     *
     * @param connected people with the application open.
     */
    private void online(final UUID... connected) {
        final Set<UUID> up = new LinkedHashSet<>(List.of(connected));
        Mockito.doAnswer(invocation -> {
            final Collection<UUID> asked = invocation.getArgument(0);
            return Optional.of(asked.stream().filter(up::contains).collect(Collectors.toSet()));
        }).when(presence).onlineAmong(any());
    }

    private void nobodyOnline() {
        online();
    }
}
