package com.utn.socialnotifications.notifications.externalgroup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.chat.support.ChatPostgresIntegrationTest;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The invitation centre against PostgreSQL with the Flyway chain: V94 matches the entity, a new invite
 * rings the students once and opens the invitations tab, and each group is answered on its own.
 */
@SuppressWarnings("PMD.CommentSize")
class ExternalGroupInvitationPostgresIntegrationTest extends ChatPostgresIntegrationTest {

    private final UUID course = UUID.randomUUID();
    private final UUID professor = UUID.randomUUID();
    private final UUID ana = UUID.randomUUID();
    private final UUID bruno = UUID.randomUUID();

    @Autowired
    private CourseExternalGroupService groups;

    @Autowired
    private ExternalGroupInvitationService invitations;

    @Autowired
    private ExternalInvitationDecisionRepository decisions;

    @Autowired
    private CourseExternalGroupRepository groupRepository;

    @Autowired
    private CourseProjectionRepository courses;

    @Autowired
    private CourseMembershipProjectionRepository memberships;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        CourseProjection projection = new CourseProjection(course, Organizations.ORG_A, CourseStatus.ACTIVE, Instant.now());
        projection.rememberName("Programación II", Instant.now());
        courses.save(projection);
        memberships.save(new CourseMembershipProjection(course, professor, ParticipantRole.PROFESSOR, Instant.now()));
        memberships.save(new CourseMembershipProjection(course, ana, ParticipantRole.STUDENT, Instant.now()));
        memberships.save(new CourseMembershipProjection(course, bruno, ParticipantRole.STUDENT, Instant.now()));
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM user_notifications WHERE user_id IN (?, ?, ?)", ana, bruno, professor);
        jdbc.update("DELETE FROM course_external_invitation_decision WHERE course_id = ?", course);
        groupRepository.deleteById(course);
        memberships.deleteAll(memberships.findByCourseIdAndActiveTrue(course));
        courses.deleteById(course);
    }

    @Test
    void aNewInviteRingsEveryStudentOnceAndEachGroupIsAnsweredApart() {
        groups.update(course, professor, new UpdateExternalGroupRequest("https://t.me/+curso", "https://discord.gg/curso"));

        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM user_notifications
                 WHERE user_id = ? AND notification_type = 'EXTERNAL_GROUP_INVITATION'
                   AND target_url = '/notifications?tab=invitations'
                """, Integer.class, ana)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_notifications WHERE user_id = ?", Integer.class,
                professor)).isZero();
        assertThat(invitations.pending(ana)).extracting(ExternalInvitationResponse::channel)
                .containsExactly(ExternalGroupChannel.TELEGRAM, ExternalGroupChannel.DISCORD);

        assertThat(invitations.accept(ana, course, ExternalGroupChannel.TELEGRAM).inviteUrl())
                .isEqualTo("https://t.me/+curso");
        invitations.decline(ana, course, ExternalGroupChannel.DISCORD);

        assertThat(invitations.pending(ana)).isEmpty();
        assertThat(invitations.pending(bruno)).hasSize(2);

        groups.update(course, professor, new UpdateExternalGroupRequest(null, "https://discord.gg/nuevo"));

        assertThat(invitations.pending(ana)).extracting(ExternalInvitationResponse::inviteUrl)
                .containsExactly("https://discord.gg/nuevo");
    }

    @Test
    void aPausedGroupIsNotOfferedAndTheCategoryIsSeeded() {
        groups.update(course, professor, new UpdateExternalGroupRequest(null, "https://discord.gg/curso"));
        groups.closeCampaign(course, professor);

        assertThat(invitations.pending(ana)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT category_code FROM notification_type_category "
                + "WHERE notification_type = 'EXTERNAL_GROUP_INVITATION'", String.class)).isEqualTo("COURSES");
        assertThat(invitations.managedCourses(professor)).extracting(ManagedCourseResponse::courseName)
                .contains("Programación II");
    }

    @Test
    void aStudentAnswersAnInviteOnlyOnce() {
        decisions.saveAndFlush(new ExternalInvitationDecision(UUID.randomUUID(), ana, course,
                ExternalGroupChannel.TELEGRAM, "https://t.me/+curso", ExternalInvitationDecision.Decision.DECLINED,
                Instant.now()));

        assertThatThrownBy(() -> decisions.saveAndFlush(new ExternalInvitationDecision(UUID.randomUUID(), ana, course,
                ExternalGroupChannel.TELEGRAM, "https://t.me/+curso", ExternalInvitationDecision.Decision.ACCEPTED,
                Instant.now())))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(decisions.findByUserIdAndCourseIdIn(ana, List.of(course))).hasSize(1);
    }
}
