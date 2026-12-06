package com.utn.socialnotifications.chat.retention.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.channel.ChannelAccessDeniedException;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.RetentionClass;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.support.ChatFixtures;
import com.utn.socialnotifications.chat.retention.dto.ChannelRetentionResponse;
import com.utn.socialnotifications.chat.retention.model.ChannelRetention;
import com.utn.socialnotifications.chat.retention.model.ChannelRetentionType;
import com.utn.socialnotifications.chat.retention.model.ChatChannelRetentionAccessAudit;
import com.utn.socialnotifications.chat.retention.model.RetentionStatus;
import com.utn.socialnotifications.chat.retention.repository.ChannelRetentionRepository;
import com.utn.socialnotifications.chat.retention.repository.ChatChannelRetentionAccessAuditRepository;
import com.utn.socialnotifications.common.security.NotificationPermissionChecker;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * Unit tests verifying role-based and course-linked access control and audit tracing (HU 5/2 - T06).
 */
@DisplayName("HU 5/2 / T06 — Retention access and audit service unit tests")
@SuppressWarnings({"PMD.CommentSize", "PMD.TooManyMethods", "PMD.AvoidDuplicateLiterals"})
class RetentionAccessServiceTest {

    private ChatChannelRepository channelRepository;
    private ChannelRetentionRepository channelRetentionRepository;
    private CourseMembershipProjectionRepository courseMembershipRepository;
    private ChatChannelRetentionAccessAuditRepository accessAuditRepository;
    private NotificationPermissionChecker permissionChecker;

    private RetentionAccessServiceImpl service;

    private UUID channelId;
    private UUID courseId;
    private UUID adminUserId;
    private UUID courseProfUserId;
    private UUID outsiderProfUserId;
    private UUID studentUserId;

    private ChatChannel academicChannel;
    private ChannelRetention retention;

    @BeforeEach
    void setUp() {
        channelRepository = mock(ChatChannelRepository.class);
        channelRetentionRepository = mock(ChannelRetentionRepository.class);
        courseMembershipRepository = mock(CourseMembershipProjectionRepository.class);
        accessAuditRepository = mock(ChatChannelRetentionAccessAuditRepository.class);
        permissionChecker = mock(NotificationPermissionChecker.class);

        service = new RetentionAccessServiceImpl(
                channelRepository,
                channelRetentionRepository,
                courseMembershipRepository,
                accessAuditRepository
        );
        service.setPermissionChecker(permissionChecker);

        channelId = UUID.randomUUID();
        courseId = UUID.randomUUID();
        adminUserId = UUID.randomUUID();
        courseProfUserId = UUID.randomUUID();
        outsiderProfUserId = UUID.randomUUID();
        studentUserId = UUID.randomUUID();

        academicChannel = ChatFixtures.courseChannel(
                channelId, "academic-channel", courseId
        );

        final Instant now = Instant.parse("2026-10-15T12:00:00Z");
        final Instant expiresAt = now.plusSeconds(86400 * 365 * 5);
        retention = new ChannelRetention(
                channelId,
                courseId,
                ChannelRetentionType.STUDENT_TEACHER,
                now,
                expiresAt,
                "P5Y",
                RetentionClass.ACADEMIC
        );

        when(channelRepository.findById(channelId)).thenReturn(Optional.of(academicChannel));
        when(channelRetentionRepository.findById(channelId)).thenReturn(Optional.of(retention));
        when(channelRetentionRepository.existsById(channelId)).thenReturn(true);

        // Course professor membership
        final CourseMembershipProjection profMembership = new CourseMembershipProjection(
                courseId, courseProfUserId, ParticipantRole.PROFESSOR, now
        );
        when(courseMembershipRepository.findByCourseIdAndUserId(courseId, courseProfUserId))
                .thenReturn(Optional.of(profMembership));

        // Student membership
        final CourseMembershipProjection studentMembership = new CourseMembershipProjection(
                courseId, studentUserId, ParticipantRole.STUDENT, now
        );
        when(courseMembershipRepository.findByCourseIdAndUserId(courseId, studentUserId))
                .thenReturn(Optional.of(studentMembership));

        // Outsider professor (no membership in this course)
        when(courseMembershipRepository.findByCourseIdAndUserId(courseId, outsiderProfUserId))
                .thenReturn(Optional.empty());
    }

    @Test
    @DisplayName("ADMIN can read retained history and leaves audit trace (BR-03)")
    void adminCanAccessRetainedHistoryAndLeavesAudit() {
        when(permissionChecker.hasPermission("notifications.retention.read", "ADMIN")).thenReturn(true);
        service.validateAndAuditHistoryAccess(channelId, adminUserId, "ADMIN");

        final ArgumentCaptor<ChatChannelRetentionAccessAudit> auditCaptor =
                ArgumentCaptor.forClass(ChatChannelRetentionAccessAudit.class);
        verify(accessAuditRepository).save(auditCaptor.capture());

        final ChatChannelRetentionAccessAudit audit = auditCaptor.getValue();
        assertThat(audit.getChannelId()).isEqualTo(channelId);
        assertThat(audit.getUserId()).isEqualTo(adminUserId);
        assertThat(audit.getUserRoles()).isEqualTo("ADMIN");
        assertThat(audit.getAccessedAt()).isNotNull();
    }

    @Test
    @DisplayName("An ADMIN role header alone does not authorize retained history")
    void adminRoleHeaderDoesNotReplaceThePermission() {
        assertThatThrownBy(() -> service.validateAndAuditHistoryAccess(channelId, adminUserId, "ADMIN"))
                .isInstanceOf(ChannelAccessDeniedException.class);

        verify(permissionChecker).hasPermission("notifications.retention.read", "ADMIN");
        verify(accessAuditRepository, never()).save(any());
    }

    @Test
    @DisplayName("Course professor can read retained history and leaves audit trace (BR-01, BR-03)")
    void courseProfessorCanAccessRetainedHistoryAndLeavesAudit() {
        service.validateAndAuditHistoryAccess(channelId, courseProfUserId, "PROFESSOR");

        final ArgumentCaptor<ChatChannelRetentionAccessAudit> auditCaptor =
                ArgumentCaptor.forClass(ChatChannelRetentionAccessAudit.class);
        verify(accessAuditRepository).save(auditCaptor.capture());

        final ChatChannelRetentionAccessAudit audit = auditCaptor.getValue();
        assertThat(audit.getChannelId()).isEqualTo(channelId);
        assertThat(audit.getUserId()).isEqualTo(courseProfUserId);
        assertThat(audit.getUserRoles()).isEqualTo("PROFESSOR");
        assertThat(audit.getAccessedAt()).isNotNull();
    }

    @Test
    @DisplayName("Outsider professor is denied access with 403 (BR-01) and no audit row saved")
    void outsiderProfessorIsForbiddenFromReadingRetainedHistory() {
        assertThatThrownBy(() -> service.validateAndAuditHistoryAccess(channelId, outsiderProfUserId, "PROFESSOR"))
                .isInstanceOf(ChannelAccessDeniedException.class);

        verify(accessAuditRepository, never()).save(any());
    }

    @Test
    @DisplayName("Student is denied access with 403 even if participant (BR-02) and no audit row saved")
    void studentIsForbiddenFromReadingRetainedHistoryEvenIfWasParticipant() {
        assertThatThrownBy(() -> service.validateAndAuditHistoryAccess(channelId, studentUserId, "STUDENT"))
                .isInstanceOf(ChannelAccessDeniedException.class);

        verify(accessAuditRepository, never()).save(any());
    }

    @Test
    @DisplayName("GET retention status returns dates and state for ADMIN")
    void getRetentionStatusAdminReceivesStatusAndDates() {
        when(permissionChecker.hasPermission("notifications.retention.read", "ADMIN")).thenReturn(true);
        final ChannelRetentionResponse response = service.getRetentionStatus(channelId, adminUserId, "ADMIN");

        assertThat(response.channelId()).isEqualTo(channelId);
        assertThat(response.courseId()).isEqualTo(courseId);
        assertThat(response.retentionStatus()).isEqualTo(RetentionStatus.VIGENTE);
        assertThat(response.retentionPeriod()).isEqualTo("P5Y");
        assertThat(response.retentionExpiresAt()).isNotNull();
        assertThat(response.warningSent()).isFalse();
    }

    @Test
    @DisplayName("GET retention status returns dates and state for course professor")
    void getRetentionStatusCourseProfessorReceivesStatusAndDates() {
        final ChannelRetentionResponse response = service.getRetentionStatus(channelId, courseProfUserId, "PROFESSOR");

        assertThat(response.channelId()).isEqualTo(channelId);
        assertThat(response.courseId()).isEqualTo(courseId);
        assertThat(response.retentionStatus()).isEqualTo(RetentionStatus.VIGENTE);
    }

    @Test
    @DisplayName("GET retention status returns 403 for student without leaking channel existence")
    void getRetentionStatusStudentReceivesForbiddenWithoutRevealingChannel() {
        assertThatThrownBy(() -> service.getRetentionStatus(channelId, studentUserId, "STUDENT"))
                .isInstanceOf(ChannelAccessDeniedException.class);
    }

    @Test
    @DisplayName("GET retention status returns 403 for outsider professor without leaking channel existence")
    void getRetentionStatusOutsiderProfessorReceivesForbiddenWithoutRevealingChannel() {
        assertThatThrownBy(() -> service.getRetentionStatus(channelId, outsiderProfUserId, "PROFESSOR"))
                .isInstanceOf(ChannelAccessDeniedException.class);
    }
}
