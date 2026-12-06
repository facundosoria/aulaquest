package com.utn.socialnotifications.chat.admin;

import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Records the audit trail of the administrative support messaging (HU3/5, T06).
 *
 * <p>Every opening of a support channel and every message an ADMIN writes leaves an immutable row and
 * a structured log line. The origin is read from the current HTTP request when there is one; a message
 * sent over WebSocket leaves it null, which the story accepts.</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class AdminChatAuditService {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AdminChatAuditService.class);

    /** Audit rows. */
    private final ChatAdminAuditRepository repository;

    /**
     * Creates the service.
     *
     * @param auditRepository audit repository.
     */
    public AdminChatAuditService(final ChatAdminAuditRepository auditRepository) {
        this.repository = auditRepository;
    }

    /**
     * Records one administrative support action.
     *
     * @param adminUserId the ADMIN who acted.
     * @param recipientUserId the user contacted.
     * @param channelId the support channel.
     * @param reason the motive of contact, possibly null.
     */
    @Transactional
    public void record(final UUID adminUserId, final UUID recipientUserId, final UUID channelId, final String reason) {
        final String ip = clientIp();
        repository.save(new ChatAdminAudit(UUID.randomUUID(), adminUserId, recipientUserId, channelId, reason,
                Instant.now(), ip));
        LOGGER.info("admin chat audit admin={} recipient={} channel={} reason={} ip={}",
                adminUserId, recipientUserId, channelId, reason, ip);
    }

    /**
     * Resolves the origin of the current request, when there is one.
     *
     * @return the remote address, or null outside an HTTP request.
     */
    private String clientIp() {
        final RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes instanceof ServletRequestAttributes servlet) {
            return servlet.getRequest().getRemoteAddr();
        }
        return null;
    }
}
