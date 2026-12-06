package com.utn.socialnotifications.notifications.externalgroup;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.common.text.TextLimiter;
import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.model.NotificationOwner;
import com.utn.socialnotifications.notifications.model.UserNotification;
import com.utn.socialnotifications.notifications.preference.service.NotificationPreferenceService;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import com.utn.socialnotifications.notifications.service.UserNotificationService;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Invitations of the students to the Telegram group and the Discord server of their courses.
 *
 * <p>Nothing is copied per student: an invitation is the current invite of a course group, offered
 * to every active student of the course who has not answered that same invite. So a student who
 * enrols later sees it too, and a paused, deleted or emptied group stops being offered at once.
 * Accepting or declining is recorded against the invite; a new link is a new invitation.
 * When an invite changes, the students who have not answered it get a bell notice that opens the
 * invitations tab.</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class ExternalGroupInvitationService implements ExternalInvitationAnnouncer {

    /** Notification type of the bell notice; its category is seeded in V94. */
    public static final String NOTIFICATION_TYPE = "EXTERNAL_GROUP_INVITATION";

    /** Where the bell notice takes the student: the invitations tab of the notification centre. */
    public static final String INVITATIONS_URL = "/notifications?tab=invitations";

    /** Body of the bell notice. */
    static final String NOTICE_BODY = "Aceptala o rechazala desde el centro de invitaciones.";

    /** Order of the pending invitations: newest first, then course, then Telegram before Discord. */
    private static final Comparator<ExternalInvitationResponse> NEWEST_FIRST =
            Comparator.comparing(ExternalInvitationResponse::invitedAt,
                            Comparator.nullsLast(Comparator.reverseOrder()))
                    .thenComparing(ExternalInvitationResponse::courseId)
                    .thenComparing(ExternalInvitationResponse::channel);

    /** Course groups. */
    private final CourseExternalGroupRepository groups;

    /** Answers. */
    private final ExternalInvitationDecisionRepository decisions;

    /** Who belongs to which course, and with what role. */
    private final CourseMembershipProjectionRepository memberships;

    /** Course names and states. */
    private final CourseProjectionRepository courses;

    /** Bell rows. */
    private final UserNotificationRepository notifications;

    /** Live bell. */
    private final UserNotificationService bell;

    /** Category preferences of the bell; {@code null} lets everything through. */
    private final NotificationPreferenceService preferences;

    /** Clock. */
    private final Clock clock;

    /**
     * Creates the service with the system clock.
     *
     * @param groupRepository course groups.
     * @param decisionRepository answers.
     * @param membershipRepository course memberships.
     * @param courseRepository course names and states.
     * @param notificationRepository bell rows.
     * @param notificationService live bell.
     * @param preferenceService category preferences of the bell.
     */
    @Autowired
    @SuppressWarnings("checkstyle:ParameterNumber")
    public ExternalGroupInvitationService(final CourseExternalGroupRepository groupRepository,
                                          final ExternalInvitationDecisionRepository decisionRepository,
                                          final CourseMembershipProjectionRepository membershipRepository,
                                          final CourseProjectionRepository courseRepository,
                                          final UserNotificationRepository notificationRepository,
                                          final UserNotificationService notificationService,
                                          final NotificationPreferenceService preferenceService) {
        this(groupRepository, decisionRepository, membershipRepository, courseRepository,
                notificationRepository, notificationService, preferenceService, Clock.systemUTC());
    }

    /**
     * Creates the service with a custom clock.
     *
     * @param groupRepository course groups.
     * @param decisionRepository answers.
     * @param membershipRepository course memberships.
     * @param courseRepository course names and states.
     * @param notificationRepository bell rows.
     * @param notificationService live bell.
     * @param preferenceService category preferences of the bell, or {@code null}.
     * @param timeSource clock.
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    ExternalGroupInvitationService(final CourseExternalGroupRepository groupRepository,
                                   final ExternalInvitationDecisionRepository decisionRepository,
                                   final CourseMembershipProjectionRepository membershipRepository,
                                   final CourseProjectionRepository courseRepository,
                                   final UserNotificationRepository notificationRepository,
                                   final UserNotificationService notificationService,
                                   final NotificationPreferenceService preferenceService,
                                   final Clock timeSource) {
        this.groups = groupRepository;
        this.decisions = decisionRepository;
        this.memberships = membershipRepository;
        this.courses = courseRepository;
        this.notifications = notificationRepository;
        this.bell = notificationService;
        this.preferences = preferenceService;
        this.clock = timeSource;
    }

    /**
     * Invites the student has not answered, one per course group.
     *
     * @param studentId caller.
     * @return pending invitations, newest first.
     */
    @Transactional(readOnly = true)
    public List<ExternalInvitationResponse> pending(final UUID studentId) {
        final Map<UUID, CourseProjection> active = activeCourses(coursesWithRole(studentId, ParticipantRole.STUDENT));
        if (active.isEmpty()) {
            return List.of();
        }
        final Set<String> answered = decisions.findByUserIdAndCourseIdIn(studentId, active.keySet()).stream()
                .map(decision -> key(decision.getCourseId(), decision.getChannel(), decision.getInviteUrl()))
                .collect(Collectors.toSet());
        final List<ExternalInvitationResponse> pending = new ArrayList<>();
        for (CourseExternalGroup group : groups.findAllById(active.keySet())) {
            final ExternalGroupView view = ExternalGroupView.from(group);
            final CourseProjection course = active.get(group.getCourseId());
            for (ExternalGroupChannel channel : ExternalGroupChannel.values()) {
                final String invite = channel.inviteOf(view);
                if (invite != null && !answered.contains(key(group.getCourseId(), channel, invite))) {
                    pending.add(new ExternalInvitationResponse(group.getCourseId(), course.getDisplayName(),
                            channel, invite, group.getUpdatedAt()));
                }
            }
        }
        pending.sort(NEWEST_FIRST);
        return pending;
    }

    /**
     * Accepts an invite: records it and returns the link to open.
     *
     * @param studentId caller.
     * @param courseId course of the group.
     * @param channel group.
     * @return the invite to open.
     * @throws ApiException 403 when the caller is not a student of the course, 404 when the group has no
     *         invite to offer.
     */
    @Transactional
    public ExternalInvitationAcceptedResponse accept(final UUID studentId, final UUID courseId,
                                                     final ExternalGroupChannel channel) {
        return new ExternalInvitationAcceptedResponse(
                decide(studentId, courseId, channel, ExternalInvitationDecision.Decision.ACCEPTED));
    }

    /**
     * Declines an invite. The student is not asked again until the professor publishes another link.
     *
     * @param studentId caller.
     * @param courseId course of the group.
     * @param channel group.
     * @throws ApiException 403 when the caller is not a student of the course, 404 when the group has no
     *         invite to offer.
     */
    @Transactional
    public void decline(final UUID studentId, final UUID courseId, final ExternalGroupChannel channel) {
        decide(studentId, courseId, channel, ExternalInvitationDecision.Decision.DECLINED);
    }

    /**
     * Courses the professor teaches, with the state of their groups, for the invitation manager.
     *
     * @param professorId caller.
     * @return the active courses, by name.
     */
    @Transactional(readOnly = true)
    public List<ManagedCourseResponse> managedCourses(final UUID professorId) {
        final Map<UUID, CourseProjection> active = activeCourses(coursesWithRole(professorId, ParticipantRole.PROFESSOR));
        final Map<UUID, CourseExternalGroup> configured = groups.findAllById(active.keySet()).stream()
                .collect(Collectors.toMap(CourseExternalGroup::getCourseId, Function.identity()));
        return active.values().stream()
                .map(course -> new ManagedCourseResponse(course.getCourseId(), course.getDisplayName(),
                        Optional.ofNullable(configured.get(course.getCourseId()))
                                .map(ExternalGroupView::from)
                                .orElseGet(ExternalGroupView::empty)))
                .sorted(Comparator.comparing(ManagedCourseResponse::courseName,
                                Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))
                        .thenComparing(ManagedCourseResponse::courseId))
                .toList();
    }

    /**
     * Rings the students who have not answered each invite that changed. Runs inside the transaction
     * that saved the group; the bell delivers after it commits.
     *
     * @param group course groups after the change.
     * @param before public view before the change.
     */
    @Override
    public void announce(final CourseExternalGroup group, final ExternalGroupView before) {
        final ExternalGroupView after = ExternalGroupView.from(group);
        final List<ExternalGroupChannel> changed = new ArrayList<>();
        for (ExternalGroupChannel channel : ExternalGroupChannel.values()) {
            final String invite = channel.inviteOf(after);
            if (invite != null && !invite.equals(channel.inviteOf(before))) {
                changed.add(channel);
            }
        }
        if (changed.isEmpty()) {
            return;
        }
        final UUID courseId = group.getCourseId();
        final Optional<CourseProjection> course = courses.findById(courseId)
                .filter(found -> found.getStatus() == CourseStatus.ACTIVE);
        if (course.isEmpty()) {
            return;
        }
        final List<UUID> students = memberships.findByCourseIdAndActiveTrue(courseId).stream()
                .filter(membership -> membership.getRole() == ParticipantRole.STUDENT)
                .map(CourseMembershipProjection::getUserId)
                .distinct()
                .toList();
        for (ExternalGroupChannel channel : changed) {
            final String invite = channel.inviteOf(after);
            final Set<UUID> answered = decisions.findByCourseIdAndChannelAndInviteUrl(courseId, channel, invite)
                    .stream().map(ExternalInvitationDecision::getUserId).collect(Collectors.toSet());
            final String title = TextLimiter.truncate(title(channel, course.get().getDisplayName()),
                    UserNotification.TITLE_LENGTH);
            for (UUID student : students) {
                if (!answered.contains(student) && allows(student)) {
                    ring(student, course.get().getOrganizationId(), title);
                }
            }
        }
    }

    private String decide(final UUID studentId, final UUID courseId, final ExternalGroupChannel channel,
                          final ExternalInvitationDecision.Decision decision) {
        requireStudent(studentId, courseId);
        final String invite = groups.findById(courseId)
                .map(ExternalGroupView::from)
                .map(channel::inviteOf)
                .orElseThrow(ApiException::externalInvitationNotFound);
        final boolean alreadyAnswered = decisions
                .findByUserIdAndCourseIdAndChannelAndInviteUrl(studentId, courseId, channel, invite)
                .isPresent();
        if (!alreadyAnswered) {
            decisions.save(new ExternalInvitationDecision(UUID.randomUUID(), studentId, courseId, channel,
                    invite, decision, clock.instant()));
        }
        return invite;
    }

    private void requireStudent(final UUID studentId, final UUID courseId) {
        final boolean student = memberships.findByCourseIdAndUserId(courseId, studentId)
                .filter(CourseMembershipProjection::isActive)
                .map(membership -> membership.getRole() == ParticipantRole.STUDENT)
                .orElse(false);
        if (!student) {
            throw ApiException.notACourseMember();
        }
    }

    private Set<UUID> coursesWithRole(final UUID userId, final ParticipantRole role) {
        final Set<UUID> ids = new HashSet<>();
        for (CourseMembershipProjection membership : memberships.findByUserIdAndActiveTrue(userId)) {
            if (membership.getRole() == role) {
                ids.add(membership.getCourseId());
            }
        }
        return ids;
    }

    private Map<UUID, CourseProjection> activeCourses(final Set<UUID> courseIds) {
        if (courseIds.isEmpty()) {
            return Map.of();
        }
        return courses.findAllById(courseIds).stream()
                .filter(course -> course.getStatus() == CourseStatus.ACTIVE)
                .collect(Collectors.toMap(CourseProjection::getCourseId, Function.identity()));
    }

    private boolean allows(final UUID recipientId) {
        return preferences == null || preferences.isCategoryEnabled(recipientId, NOTIFICATION_TYPE);
    }

    private void ring(final UUID recipientId, final UUID organizationId, final String title) {
        final Instant now = clock.instant();
        final UserNotification notice = UserNotification.forEventScoped(UUID.randomUUID(),
                new NotificationOwner(recipientId, organizationId), title,
                NOTICE_BODY, INVITATIONS_URL, now, NOTIFICATION_TYPE);
        notifications.save(notice);
        bell.publishReceived(notice);
    }

    private static String title(final ExternalGroupChannel channel, final String courseName) {
        final String group = channel == ExternalGroupChannel.TELEGRAM
                ? "al grupo de Telegram" : "al servidor de Discord";
        final String course = courseName == null || courseName.isBlank() ? "tu curso" : courseName.trim();
        return "Te invitaron " + group + " de " + course;
    }

    private static String key(final UUID courseId, final ExternalGroupChannel channel, final String invite) {
        return courseId + "|" + channel + "|" + invite;
    }
}
