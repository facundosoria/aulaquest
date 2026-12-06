package com.utn.socialnotifications.chat.directory.global;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.conversation.ConversationKeys;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.chat.live.ChatUserPresence;
import com.utn.socialnotifications.chat.live.UserPresenceStatus;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.request.MessageRequest;
import com.utn.socialnotifications.chat.request.MessageRequestFolder;
import com.utn.socialnotifications.chat.request.MessageRequestRepository;
import com.utn.socialnotifications.chat.request.MessageRequestStatus;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

class GlobalDirectoryServiceTest {

    private static final Instant AT = Instant.parse("2026-10-22T10:00:00Z");
    private static final UUID ME = UUID.randomUUID();
    private static final UUID COURSE = UUID.randomUUID();

    private DirectoryPersonRepository people;
    private CourseMembershipProjectionRepository memberships;
    private CourseProjectionRepository courses;
    private ChatUserPresence presence;
    private ChatChannelRepository channels;
    private MessageRequestRepository requests;
    private GlobalDirectoryService service;

    @BeforeEach
    void setUp() {
        people = mock(DirectoryPersonRepository.class);
        memberships = mock(CourseMembershipProjectionRepository.class);
        courses = mock(CourseProjectionRepository.class);
        presence = mock(ChatUserPresence.class);
        channels = mock(ChatChannelRepository.class);
        requests = mock(MessageRequestRepository.class);
        when(presence.onlineAmong(any())).thenReturn(Optional.of(Set.of()));
        when(channels.findDirectsOfMember(any(), any())).thenReturn(List.of());
        when(requests.findByRequesterIdAndChannelIdIn(any(), any())).thenReturn(List.of());
        service = new GlobalDirectoryService(people, memberships, courses, presence, channels, requests);
    }

    @Test
    void tellsTheStateOfTheRequestTheCallerSent() {
        final DirectoryPerson waiting = person("Ana", "Gómez");
        final DirectoryPerson stranger = person("Luis", "Pérez");
        final ChatChannel room = mock(ChatChannel.class);
        final UUID roomId = UUID.randomUUID();
        when(room.getId()).thenReturn(roomId);
        when(room.getPairKey()).thenReturn(ConversationKeys.direct(RoomKind.DIRECT, null, ME, waiting.getUserId()));
        final MessageRequest sent = mock(MessageRequest.class);
        when(sent.getChannelId()).thenReturn(roomId);
        when(sent.getStatus()).thenReturn(MessageRequestStatus.PENDING);
        when(people.findListed(ME, "{}", PageRequest.of(0, 20)))
                .thenReturn(new PageImpl<>(List.of(waiting, stranger), PageRequest.of(0, 20), 2));
        when(memberships.findVisiblePeerIds(any(), any())).thenReturn(List.of());
        when(channels.findDirectsOfMember(any(), any())).thenReturn(List.of(room));
        when(requests.findByRequesterIdAndChannelIdIn(ME, List.of(roomId))).thenReturn(List.of(sent));

        final DirectoryPersonPage page = service.list(ME, null, null, 0, 20);

        assertEquals(MessageRequestStatus.PENDING, page.content().get(0).requestStatus());
        assertEquals(null, page.content().get(1).requestStatus());
    }

    @Test
    void tellsTheFolderOfTheRequestThatWaitsForTheCaller() {
        final DirectoryPerson asker = person("Ana", "Gómez");
        final DirectoryPerson stranger = person("Luis", "Pérez");
        final MessageRequest incoming = mock(MessageRequest.class);
        when(incoming.getRequesterId()).thenReturn(asker.getUserId());
        when(incoming.getFolder()).thenReturn(MessageRequestFolder.SPAM);
        when(people.findListed(ME, "{}", PageRequest.of(0, 20)))
                .thenReturn(new PageImpl<>(List.of(asker, stranger), PageRequest.of(0, 20), 2));
        when(memberships.findVisiblePeerIds(any(), any())).thenReturn(List.of());
        when(requests.findVisibleToRecipientFrom(ME, List.of(asker.getUserId(), stranger.getUserId())))
                .thenReturn(List.of(incoming));

        final DirectoryPersonPage page = service.list(ME, null, null, 0, 20);

        assertEquals(MessageRequestFolder.SPAM, page.content().get(0).incomingRequestFolder());
        assertEquals(null, page.content().get(1).incomingRequestFolder());
    }

    @Test
    void withoutRoomsItAsksNoRequests() {
        when(people.findListed(ME, "{}", PageRequest.of(0, 20)))
                .thenReturn(new PageImpl<>(List.of(person("Ana", "Gómez"))));
        when(memberships.findVisiblePeerIds(any(), any())).thenReturn(List.of());

        service.list(ME, null, null, 0, 20);

        verify(requests, never()).findByRequesterIdAndChannelIdIn(any(), any());
    }

    @Test
    void tellsWhichPeopleTheCallerAlreadyHasADirectRoomWith() {
        final DirectoryPerson talked = person("Ana", "Gómez");
        final DirectoryPerson stranger = person("Luis", "Pérez");
        final ChatChannel room = mock(ChatChannel.class);
        final UUID roomId = UUID.randomUUID();
        when(room.getId()).thenReturn(roomId);
        when(room.getPairKey()).thenReturn(ConversationKeys.direct(RoomKind.DIRECT, null, ME, talked.getUserId()));
        when(people.findListed(ME, "{}", PageRequest.of(0, 20)))
                .thenReturn(new PageImpl<>(List.of(talked, stranger), PageRequest.of(0, 20), 2));
        when(memberships.findVisiblePeerIds(any(), any())).thenReturn(List.of());
        when(channels.findDirectsOfMember(any(), any())).thenReturn(List.of(room));

        final DirectoryPersonPage page = service.list(ME, null, null, 0, 20);

        assertEquals(roomId, page.content().get(0).conversationId());
        assertEquals(null, page.content().get(1).conversationId());
    }

    @Test
    void anEmptyPageDoesNotLookForDirectRooms() {
        when(people.findListed(ME, "{}", PageRequest.of(0, 20))).thenReturn(new PageImpl<>(List.of()));

        service.list(ME, null, null, 0, 20);

        verify(channels, never()).findDirectsOfMember(any(), any());
    }

    @Test
    void listsEverybodyAndMarksWhoSharesACourse() {
        final DirectoryPerson classmate = person("Ana", "Gómez");
        final DirectoryPerson stranger = person("Luis", "Pérez");
        when(people.findListed(ME, "{gomez}", PageRequest.of(0, 20)))
                .thenReturn(new PageImpl<>(List.of(classmate, stranger), PageRequest.of(0, 20), 2));
        when(memberships.findVisiblePeerIds(ME, List.of(classmate.getUserId(), stranger.getUserId())))
                .thenReturn(List.of(classmate.getUserId()));
        when(presence.onlineAmong(List.of(classmate.getUserId(), stranger.getUserId())))
                .thenReturn(Optional.of(Set.of(stranger.getUserId())));

        final DirectoryPersonPage page = service.list(ME, null, "Gómez", 0, 20);

        assertEquals(2, page.totalElements());
        assertEquals("Ana Gómez", page.content().get(0).fullName());
        assertTrue(page.content().get(0).sharesCourse());
        assertFalse(page.content().get(1).sharesCourse());
        assertEquals(UserPresenceStatus.OFFLINE, page.content().get(0).presence());
        assertEquals(UserPresenceStatus.ONLINE, page.content().get(1).presence());
    }

    @Test
    void withoutPresenceDataEverybodyReadsUnknown() {
        final DirectoryPerson ana = person("Ana", "Gómez");
        when(people.findListed(ME, "{}", PageRequest.of(0, 20))).thenReturn(new PageImpl<>(List.of(ana)));
        when(memberships.findVisiblePeerIds(any(), any())).thenReturn(List.of());
        when(presence.onlineAmong(any())).thenReturn(Optional.empty());

        assertEquals(UserPresenceStatus.UNKNOWN, service.list(ME, null, null, 0, 20).content().get(0).presence());
    }

    @Test
    void anEmptyPageDoesNotAskForSharedCourses() {
        when(people.findListed(ME, "{}", PageRequest.of(0, 20))).thenReturn(new PageImpl<>(List.of()));

        assertEquals(0, service.list(ME, null, null, 0, 20).content().size());

        verify(memberships, never()).findVisiblePeerIds(any(), any());
    }

    @Test
    void narrowsToACourseTheCallerIsIn() {
        when(memberships.findByCourseIdAndUserId(COURSE, ME))
                .thenReturn(Optional.of(membership(COURSE, ParticipantRole.STUDENT, true)));
        when(people.findListedInCourse(ME, COURSE, "{}", PageRequest.of(1, 10))).thenReturn(new PageImpl<>(List.of()));

        service.list(ME, COURSE, "  ", 1, 10);

        verify(people).findListedInCourse(ME, COURSE, "{}", PageRequest.of(1, 10));
    }

    @Test
    void refusesACourseTheCallerLeftOrNeverJoined() {
        when(memberships.findByCourseIdAndUserId(COURSE, ME))
                .thenReturn(Optional.of(membership(COURSE, ParticipantRole.STUDENT, false)));

        assertThrows(NotCourseMemberException.class, () -> service.list(ME, COURSE, null, 0, 20));
        assertThrows(NotCourseMemberException.class, () -> service.list(ME, UUID.randomUUID(), null, 0, 20));
        verify(people, never()).findListedInCourse(any(), any(), any(), any());
    }

    @Test
    void listsOnlyTheCallersActiveCoursesByName() {
        final UUID algebra = UUID.randomUUID();
        final UUID archived = UUID.randomUUID();
        final UUID unnamed = UUID.randomUUID();
        when(memberships.findByUserIdAndActiveTrue(ME)).thenReturn(List.of(
                membership(COURSE, ParticipantRole.PROFESSOR, true),
                membership(algebra, ParticipantRole.STUDENT, true),
                membership(archived, ParticipantRole.STUDENT, true),
                membership(unnamed, ParticipantRole.STUDENT, true)));
        when(courses.findAllById(Set.of(COURSE, algebra, archived, unnamed))).thenReturn(List.of(
                course(COURSE, "Programación III", CourseStatus.ACTIVE),
                course(algebra, "Álgebra", CourseStatus.ACTIVE),
                course(archived, "Física", CourseStatus.ARCHIVED),
                course(unnamed, null, CourseStatus.ACTIVE)));

        final List<DirectoryCourseResponse> mine = service.courses(ME);

        assertEquals(List.of(
                new DirectoryCourseResponse(algebra, "Álgebra", "STUDENT"),
                new DirectoryCourseResponse(COURSE, "Programación III", "PROFESSOR"),
                new DirectoryCourseResponse(unnamed, null, "STUDENT")), mine);
    }

    private static DirectoryPerson person(final String first, final String last) {
        final DirectoryPerson person = new DirectoryPerson(UUID.randomUUID());
        person.apply(first, last, "STUDENT", "ACTIVE", AT);
        return person;
    }

    private static CourseMembershipProjection membership(final UUID courseId, final ParticipantRole role,
                                                         final boolean active) {
        final CourseMembershipProjection membership = new CourseMembershipProjection(courseId, ME, role, AT);
        if (!active) {
            membership.deactivate(AT);
        }
        return membership;
    }

    private static CourseProjection course(final UUID id, final String name, final CourseStatus status) {
        final CourseProjection course = new CourseProjection(id, UUID.randomUUID(), status, AT);
        if (name != null) {
            course.rememberName(name, AT);
        }
        return course;
    }

    @Test
    void namesThePeopleItKnowsInTheOrderAskedOnce() {
        final DirectoryPerson professor = person("Profesor 1", "Demo");
        final DirectoryPerson student = person("Ana", "Gómez");
        final UUID unknown = UUID.randomUUID();
        when(people.findByUserIdInAndRoleIn(List.of(student.getUserId(), unknown, professor.getUserId()),
                List.of("STUDENT", "PROFESSOR"))).thenReturn(List.of(professor, student));

        final List<DirectoryNameResponse> names = service.names(
                List.of(student.getUserId(), unknown, professor.getUserId(), student.getUserId()));

        assertThat(names).extracting(DirectoryNameResponse::fullName).containsExactly("Ana Gómez", "Profesor 1 Demo");
    }

    @Test
    void namingNobodyAsksNothing() {
        assertThat(service.names(List.of())).isEmpty();
        verifyNoInteractions(people);
    }
}
