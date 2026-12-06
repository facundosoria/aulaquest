package com.utn.socialnotifications.notifications.channels.mail.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.junit.jupiter.api.Test;

class MailingPropertiesTest {

    @Test
    void defaultsTemplatesToEmptyWhenNull() {
        MailingProperties properties = new MailingProperties(null, null, 30, null, null, null);
        assertNotNull(properties.templates());
        assertTrue(properties.templates().isEmpty());
    }

    @Test
    void defaultsProducersToEmptyWhenNull() {
        MailingProperties.RateLimitProperties ratelimit = new MailingProperties.RateLimitProperties(1, 1, null);
        assertNotNull(ratelimit.producers());
        assertTrue(ratelimit.producers().isEmpty());
    }

    @Test
    void keepsProvidedValues() {
        MailingProperties.RateLimitProperties ratelimit =
                new MailingProperties.RateLimitProperties(10, 2, Map.of("producer-a", 3));
        MailingProperties properties = new MailingProperties("smtp", "no-reply@tup.local", 45, ratelimit, null, Map.of());

        assertEquals("smtp", properties.transport());
        assertEquals("no-reply@tup.local", properties.from());
        assertEquals(45, properties.retentionDays());
        assertEquals(10, properties.ratelimit().perProducerPerMinute());
        assertEquals(2, properties.ratelimit().perRecipientPer10Min());
        assertEquals(3, properties.ratelimit().producers().get("producer-a"));
    }
}