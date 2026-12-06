package com.utn.socialnotifications.chat.directory.global;

import com.utn.socialnotifications.chat.conversation.ConversationKeys;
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
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Global chat directory: every student and professor, optionally narrowed to one course of the
 * caller, and the caller's courses for the filter chips.
 *
 * <p>Nobody is hidden for not sharing a course: the search finds any student or professor. Whether
 * the caller shares an active course with each person travels as {@code shares_course}, because it
 * decides later whether a first message is a request or goes to spam.</p>
 *
 * <p>Each person also carries their presence, read for the whole page in one call: online or
 * offline, or unknown when the presence could not be read (HU3/18).</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class GlobalDirectoryService {

    /** By name without accents or case, courses without a name last, then by id so the order is stable. */
    private static final Comparator<DirectoryCourseResponse> COURSE_ORDER = Comparator
            .comparing((DirectoryCourseResponse course) -> course.name() == null ? null
                    : SearchText.normalize(course.name()), Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(DirectoryCourseResponse::courseId);

    /** Roles the chat names: students and professors. */
    private static final List<String> NAMED_ROLES = List.of("STUDENT", "PROFESSOR");

    /** Local copy of the people. */
    private final DirectoryPersonRepository people;

    /** Course memberships. */
    private final CourseMembershipProjectionRepository memberships;

    /** Course states and names. */
    private final CourseProjectionRepository coursesRepository;

    /** Who has the application open. */
    private final ChatUserPresence presence;

    /** Chat rooms, to tell who the caller already talks to. */
    private final ChatChannelRepository channels;

    /** Message requests, to tell how the ones the caller sent stand. */
    private final MessageRequestRepository requests;

    /**
     * Creates the service.
     *
     * @param personRepository local copy of the people.
     * @param membershipRepository course memberships.
     * @param courseRepository course states and names.
     * @param userPresence who has the application open.
     * @param channelRepository chat rooms.
     * @param requestRepository message requests.
     */
    public GlobalDirectoryService(final DirectoryPersonRepository personRepository,
                                  final CourseMembershipProjectionRepository membershipRepository,
                                  final CourseProjectionRepository courseRepository,
                                  final ChatUserPresence userPresence,
                                  final ChatChannelRepository channelRepository,
                                  final MessageRequestRepository requestRepository) {
        this.requests = requestRepository;
        this.people = personRepository;
        this.memberships = membershipRepository;
        this.coursesRepository = courseRepository;
        this.presence = userPresence;
        this.channels = channelRepository;
    }

    /**
     * Lists one page of the directory.
     *
     * @param actor caller.
     * @param courseId course to narrow to, or {@code null} for everybody.
     * @param term search term, may be blank.
     * @param page zero-based page.
     * @param size page size, already capped.
     * @return the page.
     * @throws NotCourseMemberException when the caller is not an active member of {@code courseId}.
     */
    @Transactional(readOnly = true)
    public DirectoryPersonPage list(final UUID actor, final UUID courseId, final String term, final int page,
                                    final int size) {
        final String words = SearchText.arrayLiteral(SearchText.tokens(term));
        final PageRequest request = PageRequest.of(page, size);
        final Page<DirectoryPerson> found;
        if (courseId == null) {
            found = people.findListed(actor, words, request);
        } else {
            requireMember(actor, courseId);
            found = people.findListedInCourse(actor, courseId, words, request);
        }
        final List<UUID> ids = found.getContent().stream().map(DirectoryPerson::getUserId).toList();
        final Set<UUID> sharing = sharingCourse(actor, ids);
        final Optional<Set<UUID>> online = presence.onlineAmong(ids);
        final Map<UUID, UUID> rooms = directRooms(actor, ids);
        final Map<UUID, MessageRequestStatus> sent = sentRequests(actor, rooms);
        final Map<UUID, MessageRequestFolder> incoming = incomingRequests(actor, ids);
        final List<DirectoryPersonResponse> content = found.getContent().stream()
                .map(person -> DirectoryPersonResponse.of(person, sharing.contains(person.getUserId()),
                        presenceOf(person.getUserId(), online), rooms.get(person.getUserId()),
                        sent.get(person.getUserId()), incoming.get(person.getUserId())))
                .toList();
        return new DirectoryPersonPage(content, found.getNumber(), found.getSize(), found.getTotalElements(),
                found.getTotalPages());
    }

    /**
     * Names of some people, in the order asked, skipping the ones the chat does not name.
     *
     * @param userIds people to name; repeated ids are answered once.
     * @return their names and roles.
     */
    @Transactional(readOnly = true)
    public List<DirectoryNameResponse> names(final List<UUID> userIds) {
        final List<UUID> distinct = userIds.stream().distinct().toList();
        if (distinct.isEmpty()) {
            return List.of();
        }
        final Map<UUID, DirectoryPerson> found = people.findByUserIdInAndRoleIn(distinct, NAMED_ROLES).stream()
                .collect(Collectors.toMap(DirectoryPerson::getUserId, Function.identity()));
        return distinct.stream().map(found::get).filter(Objects::nonNull)
                .map(DirectoryNameResponse::of).toList();
    }

    /**
     * Lists the active courses the caller is an active member of, for the filter chips.
     *
     * @param actor caller.
     * @return the courses, by name.
     */
    @Transactional(readOnly = true)
    public List<DirectoryCourseResponse> courses(final UUID actor) {
        final Map<UUID, CourseMembershipProjection> mine = memberships.findByUserIdAndActiveTrue(actor).stream()
                .collect(Collectors.toMap(CourseMembershipProjection::getCourseId, Function.identity(),
                        (first, second) -> first));
        return coursesRepository.findAllById(mine.keySet()).stream()
                .filter(course -> course.getStatus() == CourseStatus.ACTIVE)
                .map(course -> toResponse(course, mine.get(course.getCourseId())))
                .sorted(COURSE_ORDER)
                .toList();
    }

    private void requireMember(final UUID actor, final UUID courseId) {
        final boolean member = memberships.findByCourseIdAndUserId(courseId, actor)
                .map(CourseMembershipProjection::isActive)
                .orElse(false);
        if (!member) {
            throw new NotCourseMemberException();
        }
    }

    private Set<UUID> sharingCourse(final UUID actor, final List<UUID> ids) {
        if (ids.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(memberships.findVisiblePeerIds(actor, ids));
    }

    /**
     * Finds the direct room the actor belongs to with each person.
     *
     * @param actor caller.
     * @param ids people on the page.
     * @return room identifier keyed by person; people without a room are absent.
     */
    private Map<UUID, UUID> directRooms(final UUID actor, final List<UUID> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        final Map<String, UUID> peerByKey = ids.stream().collect(Collectors.toMap(
                id -> ConversationKeys.direct(RoomKind.DIRECT, null, actor, id), Function.identity(),
                (first, second) -> first));
        final Map<UUID, UUID> rooms = new HashMap<>();
        for (final ChatChannel channel : channels.findDirectsOfMember(actor, peerByKey.keySet())) {
            final UUID peer = peerByKey.get(channel.getPairKey());
            if (peer != null) {
                rooms.put(peer, channel.getId());
            }
        }
        return rooms;
    }

    /**
     * Finds the state of the request the actor sent to each person they share a room with.
     *
     * @param actor caller.
     * @param rooms room identifier keyed by person.
     * @return request state keyed by person; people the actor sent nothing to are absent.
     */
    private Map<UUID, MessageRequestStatus> sentRequests(final UUID actor, final Map<UUID, UUID> rooms) {
        if (rooms.isEmpty()) {
            return Map.of();
        }
        final Map<UUID, UUID> peerByRoom = new HashMap<>();
        rooms.forEach((peer, room) -> peerByRoom.put(room, peer));
        final Map<UUID, MessageRequestStatus> sent = new HashMap<>();
        for (final MessageRequest request : requests.findByRequesterIdAndChannelIdIn(actor,
                List.copyOf(rooms.values()))) {
            sent.put(peerByRoom.get(request.getChannelId()), request.getStatus());
        }
        return sent;
    }

    /**
     * Finds the folder of the request each person sent the actor that is waiting for an answer. The actor
     * does not belong to that room yet, so this cannot go through their rooms.
     *
     * @param actor caller.
     * @param ids people of the page.
     * @return folder keyed by person; people with no request the actor can see are absent.
     */
    private Map<UUID, MessageRequestFolder> incomingRequests(final UUID actor, final List<UUID> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return requests.findVisibleToRecipientFrom(actor, ids).stream()
                .collect(Collectors.toMap(MessageRequest::getRequesterId, MessageRequest::getFolder));
    }

    private static UserPresenceStatus presenceOf(final UUID userId, final Optional<Set<UUID>> online) {
        if (online.isEmpty()) {
            return UserPresenceStatus.UNKNOWN;
        }
        return online.get().contains(userId) ? UserPresenceStatus.ONLINE : UserPresenceStatus.OFFLINE;
    }

    private static DirectoryCourseResponse toResponse(final CourseProjection course,
                                                      final CourseMembershipProjection membership) {
        return new DirectoryCourseResponse(course.getCourseId(), course.getDisplayName(),
                membership.getRole().name());
    }
}
