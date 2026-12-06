package com.utn.socialnotifications.notifications.externalgroup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.model.UserNotification;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import com.utn.socialnotifications.notifications.service.UserNotificationService;
import com.utn.socialnotifications.support.Organizations;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ExternalGroupInvitationServiceTest {

    private static final Instant NOW = Instant.parse("2026-10-24T12:00:00Z");
    private static final String TELEGRAM = "https://t.me/+curso";
    private static final String DISCORD = "https://discord.gg/curso";

    private final CourseExternalGroupRepository groups = mock(CourseExternalGroupRepository.class);
    private final ExternalInvitationDecisionRepository decisions = mock(ExternalInvitationDecisionRepository.class);
    private final CourseMembershipProjectionRepository memberships = mock(CourseMembershipProjectionRepository.class);
    private final CourseProjectionRepository courses = mock(CourseProjectionRepository.class);
    private final UserNotificationRepository notifications = mock(UserNotificationRepository.class);
    private final UserNotificationService bell = mock(UserNotificationService.class);
    private final UUID courseId = UUID.randomUUID();
    private final UUID student = UUID.randomUUID();
    private final UUID professor = UUID.randomUUID();
    private ExternalGroupInvitationService service;
    private CourseExternalGroup group;

    @BeforeEach
    void setUp() {
        service = new ExternalGroupInvitationService(groups, decisions, memberships, courses, notifications, bell,
                null, Clock.fixed(NOW, ZoneOffset.UTC));
        CourseProjection course = new CourseProjection(courseId, Organizations.ORG_A, CourseStatus.ACTIVE, NOW);
        course.rememberName("Programación II", NOW);
        when(courses.findAllById(any())).thenReturn(List.of(course));
        when(courses.findById(courseId)).thenReturn(Optional.of(course));
        CourseMembershipProjection membership = new CourseMembershipProjection(courseId, student,
                ParticipantRole.STUDENT, NOW);
        CourseMembershipProjection teaching = new CourseMembershipProjection(courseId, professor,
                ParticipantRole.PROFESSOR, NOW);
        when(memberships.findByUserIdAndActiveTrue(student)).thenReturn(List.of(membership));
        when(memberships.findByUserIdAndActiveTrue(professor)).thenReturn(List.of(teaching));
        when(memberships.findByCourseIdAndUserId(courseId, student)).thenReturn(Optional.of(membership));
        when(memberships.findByCourseIdAndUserId(courseId, professor)).thenReturn(Optional.of(teaching));
        when(memberships.findByCourseIdAndActiveTrue(courseId)).thenReturn(List.of(membership, teaching));
        group = new CourseExternalGroup(courseId, professor, NOW);
        group.setTelegramInviteUrl(TELEGRAM);
        group.setDiscordInviteUrl(DISCORD);
        when(groups.findAllById(any())).thenReturn(List.of(group));
        when(groups.findById(courseId)).thenReturn(Optional.of(group));
    }

    @Test
    void eachGroupIsItsOwnInvitation() {
        List<ExternalInvitationResponse> pending = service.pending(student);

        assertThat(pending).extracting(ExternalInvitationResponse::channel)
                .containsExactly(ExternalGroupChannel.TELEGRAM, ExternalGroupChannel.DISCORD);
        assertThat(pending).allSatisfy(invitation -> {
            assertThat(invitation.courseName()).isEqualTo("Programación II");
            assertThat(invitation.courseId()).isEqualTo(courseId);
        });
    }

    @Test
    void anAnsweredInviteIsNoLongerOffered() {
        when(decisions.findByUserIdAndCourseIdIn(any(), any())).thenReturn(List.of(decision(TELEGRAM)));

        assertThat(service.pending(student)).extracting(ExternalInvitationResponse::channel)
                .containsExactly(ExternalGroupChannel.DISCORD);
    }

    @Test
    void anAnswerToAnOldLinkDoesNotCoverTheNewOne() {
        when(decisions.findByUserIdAndCourseIdIn(any(), any())).thenReturn(List.of(decision("https://t.me/+viejo")));

        assertThat(service.pending(student)).hasSize(2);
    }

    @Test
    void aPausedGroupOffersNothing() {
        group.setStatus("CLOSED");

        assertThat(service.pending(student)).isEmpty();
    }

    @Test
    void aProfessorGetsNoInvitationsOfTheCoursesTheyTeach() {
        assertThat(service.pending(professor)).isEmpty();
    }

    @Test
    void acceptingRecordsTheAnswerAndReturnsTheLink() {
        ExternalInvitationAcceptedResponse accepted = service.accept(student, courseId, ExternalGroupChannel.TELEGRAM);

        assertThat(accepted.inviteUrl()).isEqualTo(TELEGRAM);
        ArgumentCaptor<ExternalInvitationDecision> saved = ArgumentCaptor.forClass(ExternalInvitationDecision.class);
        verify(decisions).save(saved.capture());
        assertThat(saved.getValue().getDecision()).isEqualTo(ExternalInvitationDecision.Decision.ACCEPTED);
        assertThat(saved.getValue().getInviteUrl()).isEqualTo(TELEGRAM);
        assertThat(saved.getValue().getDecidedAt()).isEqualTo(NOW);
    }

    @Test
    void decliningTwiceKeepsTheFirstAnswer() {
        when(decisions.findByUserIdAndCourseIdAndChannelAndInviteUrl(student, courseId, ExternalGroupChannel.DISCORD,
                DISCORD)).thenReturn(Optional.of(decision(DISCORD)));

        service.decline(student, courseId, ExternalGroupChannel.DISCORD);

        verify(decisions, never()).save(any());
    }

    @Test
    void onlyAStudentOfTheCourseMayAnswer() {
        assertThatThrownBy(() -> service.decline(professor, courseId, ExternalGroupChannel.TELEGRAM))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.accept(UUID.randomUUID(), courseId, ExternalGroupChannel.TELEGRAM))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void aGroupWithoutInviteCannotBeAnswered() {
        group.setDiscordInviteUrl(null);

        assertThatThrownBy(() -> service.accept(student, courseId, ExternalGroupChannel.DISCORD))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("no invite");
    }

    @Test
    void aNewInviteRingsTheStudentsWhoHaveNotAnsweredIt() {
        ExternalGroupView before = new ExternalGroupView(TELEGRAM, null, true, false);

        service.announce(group, before);

        ArgumentCaptor<UserNotification> rung = ArgumentCaptor.forClass(UserNotification.class);
        verify(notifications, times(1)).save(rung.capture());
        assertThat(rung.getValue().getUserId()).isEqualTo(student);
        assertThat(rung.getValue().getTitle()).isEqualTo("Te invitaron al servidor de Discord de Programación II");
        assertThat(rung.getValue().getTargetUrl()).isEqualTo(ExternalGroupInvitationService.INVITATIONS_URL);
        assertThat(rung.getValue().getNotificationType()).isEqualTo(ExternalGroupInvitationService.NOTIFICATION_TYPE);
        verify(bell).publishReceived(rung.getValue());
    }

    @Test
    void reopeningDoesNotRingWhoAlreadyAnswered() {
        when(decisions.findByCourseIdAndChannelAndInviteUrl(courseId, ExternalGroupChannel.TELEGRAM, TELEGRAM))
                .thenReturn(List.of(decision(TELEGRAM)));
        when(decisions.findByCourseIdAndChannelAndInviteUrl(courseId, ExternalGroupChannel.DISCORD, DISCORD))
                .thenReturn(List.of(decision(DISCORD)));

        service.announce(group, ExternalGroupView.empty());

        verify(notifications, never()).save(any());
    }

    @Test
    void anUnchangedOrRemovedInviteRingsNobody() {
        service.announce(group, new ExternalGroupView(TELEGRAM, DISCORD, true, true));
        group.setStatus("CLOSED");
        service.announce(group, ExternalGroupView.empty());

        verify(notifications, never()).save(any());
    }

    @Test
    void theProfessorSeesTheCoursesTheyTeachWithTheirGroups() {
        List<ManagedCourseResponse> managed = service.managedCourses(professor);

        assertThat(managed).singleElement().satisfies(course -> {
            assertThat(course.courseName()).isEqualTo("Programación II");
            assertThat(course.groups().telegramJoinUrl()).isEqualTo(TELEGRAM);
        });
        assertThat(service.managedCourses(student)).isEmpty();
    }

    private ExternalInvitationDecision decision(final String invite) {
        ExternalGroupChannel channel = invite.contains("discord") ? ExternalGroupChannel.DISCORD
                : ExternalGroupChannel.TELEGRAM;
        return new ExternalInvitationDecision(UUID.randomUUID(), student, courseId, channel, invite,
                ExternalInvitationDecision.Decision.DECLINED, NOW);
    }
}
