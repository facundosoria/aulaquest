package com.utn.socialnotifications.chat.retention.service;

import com.utn.socialnotifications.chat.channel.ChannelAccessDeniedException;
import com.utn.socialnotifications.chat.conversation.ConversationNotFoundException;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.retention.dto.ChannelRetentionResponse;
import com.utn.socialnotifications.chat.retention.model.ChannelRetention;
import com.utn.socialnotifications.chat.retention.model.ChatChannelRetentionAccessAudit;
import com.utn.socialnotifications.chat.retention.repository.ChannelRetentionRepository;
import com.utn.socialnotifications.chat.retention.repository.ChatChannelRetentionAccessAuditRepository;
import com.utn.socialnotifications.common.security.NotificationPermissionChecker;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Implementation of {@link RetentionAccessService} enforcing role and course-link authorization
 * rules for retained academic channels (HU 5/2 - T06).
 */
@Service
@Transactional
@SuppressWarnings({"PMD.CommentSize", "checkstyle:DesignForExtension"})
public class RetentionAccessServiceImpl implements RetentionAccessService {

    /** Logger for security audit tracing. */
    private static final Logger SECURITY_LOGGER = LoggerFactory.getLogger("SECURITY.RETENTION");

    /** Chat channel repository. */
    private final ChatChannelRepository channelRepository;

    /** Channel retention repository. */
    private final ChannelRetentionRepository channelRetentionRepository;

    /** Course membership projection repository. */
    private final CourseMembershipProjectionRepository courseMembershipRepository;

    /** Access audit repository. */
    private final ChatChannelRetentionAccessAuditRepository accessAuditRepository;

    /** Permission evaluator used for administrator access to retained histories. */
    private NotificationPermissionChecker permissionChecker;

    /**
     * Constructs the retention access service.
     *
     * @param chanRepo channel repository.
     * @param retRepo retention repository.
     * @param membRepo course membership projection repository.
     * @param auditRepo access audit repository.
     */
    public RetentionAccessServiceImpl(
            final ChatChannelRepository chanRepo,
            final ChannelRetentionRepository retRepo,
            final CourseMembershipProjectionRepository membRepo,
            final ChatChannelRetentionAccessAuditRepository auditRepo) {
        this.channelRepository = Objects.requireNonNull(chanRepo, "chanRepo must not be null");
        this.channelRetentionRepository = Objects.requireNonNull(retRepo, "retRepo must not be null");
        this.courseMembershipRepository = Objects.requireNonNull(membRepo, "membRepo must not be null");
        this.accessAuditRepository = Objects.requireNonNull(auditRepo, "auditRepo must not be null");
    }

    /**
     * Wires the authorization starter adapter.
     *
     * @param checker permission checker.
     */
    @Autowired(required = false)
    public void setPermissionChecker(final NotificationPermissionChecker checker) {
        this.permissionChecker = checker;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isChannelRetained(final UUID channelId) {
        return channelId != null && channelRetentionRepository.existsById(channelId);
    }

    @Override
    public void validateAndAuditHistoryAccess(final UUID channelId, final UUID userId, final String userRoles) {
        Objects.requireNonNull(channelId, "channelId must not be null");
        Objects.requireNonNull(userId, "userId must not be null");

        final ChatChannel channel = channelRepository.findById(channelId)
                .orElseThrow(ConversationNotFoundException::new);

        final Optional<ChannelRetention> retentionOpt = channelRetentionRepository.findById(channelId);
        if (retentionOpt.isEmpty() && !channel.isArchived()) {
            return;
        }

        // Channel is under retention: only ADMIN or professors linked to the course may access (BR-01, BR-02)
        if (!isAuthorizedForRetainedChannel(channel, userId)) {
            SECURITY_LOGGER.warn(
                    "SECURITY REJECTION: Unauthorized history access attempt on retained channel {} by user {} (roles: {})",
                    channelId, userId, userRoles
            );
            throw new ChannelAccessDeniedException();
        }

        // Trace access (BR-03)
        final Instant now = Instant.now();
        accessAuditRepository.save(new ChatChannelRetentionAccessAudit(
                UUID.randomUUID(), channelId, userId, userRoles, now
        ));
        SECURITY_LOGGER.info(
                "AUDIT ACCESS: User {} (roles: {}) read retained message history of channel {} at {}",
                userId, userRoles, channelId, now
        );
    }

    @Override
    @Transactional(readOnly = true)
    public ChannelRetentionResponse getRetentionStatus(final UUID channelId, final UUID userId, final String userRoles) {
        Objects.requireNonNull(channelId, "channelId must not be null");
        Objects.requireNonNull(userId, "userId must not be null");

        final boolean admin = hasAdminRetentionPermission();

        final Optional<ChatChannel> channelOpt = channelRepository.findById(channelId);
        if (channelOpt.isEmpty()) {
            if (!admin) {
                // Hide existence from unauthorized callers
                throw new ChannelAccessDeniedException();
            }
            throw new ConversationNotFoundException();
        }

        final ChatChannel channel = channelOpt.get();
        if (!isAuthorizedForRetainedChannel(channel, userId)) {
            throw new ChannelAccessDeniedException();
        }

        final ChannelRetention retention = channelRetentionRepository.findById(channelId)
                .orElseThrow(ConversationNotFoundException::new);

        return ChannelRetentionResponse.from(retention);
    }

    private boolean isAuthorizedForRetainedChannel(final ChatChannel channel, final UUID userId) {
        if (hasAdminRetentionPermission()) {
            return true;
        }

        final UUID courseId = channel.getCourseId();
        if (courseId == null) {
            return false;
        }

        // Check if user is a professor of this specific course (BR-01)
        final Optional<CourseMembershipProjection> membership =
                courseMembershipRepository.findByCourseIdAndUserId(courseId, userId);

        return membership.isPresent() && membership.get().getRole() == ParticipantRole.PROFESSOR;
    }

    private boolean hasAdminRetentionPermission() {
        return permissionChecker != null
                && permissionChecker.hasPermission("notifications.retention.read", "ADMIN");
    }
}
