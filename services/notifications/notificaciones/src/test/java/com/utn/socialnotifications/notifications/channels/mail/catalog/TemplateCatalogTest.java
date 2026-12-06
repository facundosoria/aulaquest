package com.utn.socialnotifications.notifications.channels.mail.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.context.MessageSource;
import org.springframework.context.NoSuchMessageException;

class TemplateCatalogTest {

    private final MessageSource messages = mock(MessageSource.class);

    private MailingProperties properties(final Map<String, TemplateDefinition> templates) {
        return new MailingProperties("smtp", "no-reply@tup.local", 30, null, null, templates);
    }

    @Test
    void resolvesTemplateByEventType() {
        TemplateDefinition definition =
                new TemplateDefinition("code-2fa.html", "email.2fa.subject", List.of("firstNames"),
                        RetryPolicyClass.SHORT);
        TemplateCatalog catalog = new TemplateCatalog(
                properties(Map.of("EMAIL_2FA", definition)), messages);

        Optional<TemplateDefinition> resolved = catalog.resolve("EMAIL_2FA");

        assertTrue(resolved.isPresent());
        assertEquals(definition, resolved.get());
    }

    @Test
    void resolvesEmptyForUnknownEventType() {
        TemplateCatalog catalog = new TemplateCatalog(properties(Map.of()), messages);
        assertTrue(catalog.resolve("UNKNOWN_EVENT").isEmpty());
    }

    @Test
    void validatesFromAddressOnStartup() {
        MailingProperties blank = new MailingProperties("smtp", "  ", 30, null, null, Map.of());
        TemplateCatalog catalog = new TemplateCatalog(blank, messages);

        assertThrows(IllegalStateException.class, catalog::afterPropertiesSet);
    }

    @Test
    void validatesThatTemplateFileExists() {
        TemplateDefinition missing = new TemplateDefinition("missing.html", "email.2fa.subject",
                List.of("firstNames"), RetryPolicyClass.SHORT);
        TemplateCatalog catalog = new TemplateCatalog(
                properties(Map.of("EMAIL_2FA", missing)), messages);

        assertThrows(IllegalStateException.class, catalog::afterPropertiesSet);
    }

    @Test
    void validatesThatRequiredVariablesAreNotEmpty() {
        TemplateDefinition empty = new TemplateDefinition("code-2fa.html", "email.2fa.subject",
                List.of(), RetryPolicyClass.SHORT);
        TemplateCatalog catalog = new TemplateCatalog(
                properties(Map.of("EMAIL_2FA", empty)), messages);

        assertThrows(IllegalStateException.class, catalog::afterPropertiesSet);
    }

    @Test
    void validatesThatSubjectKeyExists() {
        when(messages.getMessage("email.2fa.subject", null, Locale.forLanguageTag("es-AR")))
                .thenThrow(new NoSuchMessageException("email.2fa.subject"));
        TemplateDefinition definition =
                new TemplateDefinition("code-2fa.html", "email.2fa.subject", List.of("firstNames"),
                        RetryPolicyClass.SHORT);
        TemplateCatalog catalog = new TemplateCatalog(
                properties(Map.of("EMAIL_2FA", definition)), messages);

        assertThrows(IllegalStateException.class, catalog::afterPropertiesSet);
    }

    @Test
    void validatesAllTemplatesOnStartup() {
        when(messages.getMessage("email.2fa.subject", null, Locale.forLanguageTag("es-AR")))
                .thenReturn("Subject");
        TemplateDefinition definition =
                new TemplateDefinition("code-2fa.html", "email.2fa.subject", List.of("firstNames"),
                        RetryPolicyClass.SHORT);
        TemplateCatalog catalog = new TemplateCatalog(
                properties(Map.of("EMAIL_2FA", definition)), messages);

        catalog.afterPropertiesSet();
    }
}