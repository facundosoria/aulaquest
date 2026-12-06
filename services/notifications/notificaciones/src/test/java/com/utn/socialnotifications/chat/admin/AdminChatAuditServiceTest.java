package com.utn.socialnotifications.chat.admin;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

/**
 * Persistence of the admin support audit trail (HU3/5, T06).
 */
@SpringBootTest
@Transactional
@DisplayName("HU3/5 / T06 — Admin chat audit")
class AdminChatAuditServiceTest {

    @Autowired
    private AdminChatAuditService audit;

    @Autowired
    private ChatAdminAuditRepository repository;

    @Test
    @DisplayName("An administrative action leaves an immutable row with its metadata")
    void recordsAnAdministrativeAction() {
        UUID admin = UUID.randomUUID();
        UUID recipient = UUID.randomUUID();
        UUID channel = UUID.randomUUID();

        audit.record(admin, recipient, channel, "soporte");

        assertThat(repository.findAll()).hasSize(1);
        ChatAdminAudit row = repository.findAll().get(0);
        assertThat(row.getAdminUserId()).isEqualTo(admin);
        assertThat(row.getRecipientUserId()).isEqualTo(recipient);
        assertThat(row.getChannelId()).isEqualTo(channel);
        assertThat(row.getReason()).isEqualTo("soporte");
        assertThat(row.getCreatedAt()).isNotNull();
    }
}
