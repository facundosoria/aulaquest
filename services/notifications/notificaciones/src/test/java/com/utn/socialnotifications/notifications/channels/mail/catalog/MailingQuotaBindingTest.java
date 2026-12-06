package com.utn.socialnotifications.notifications.channels.mail.catalog;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

class MailingQuotaBindingTest {

    @Test
    void usersProducerOverrideIsAtLeastFiveHundred() throws Exception {
        String yaml = new String(new ClassPathResource("application.yml").getInputStream().readAllBytes(),
                StandardCharsets.UTF_8);
        assertTrue(yaml.contains("[tema-01-users-service]"));
        assertTrue(yaml.contains("MAIL_USERS_PER_MINUTE:500"));
    }
}
