package com.utn.socialnotifications.notifications.channels.mail.core;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.notifications.channels.mail.catalog.MailingProperties;
import com.utn.socialnotifications.notifications.channels.mail.catalog.RetryPolicyClass;
import com.utn.socialnotifications.notifications.channels.mail.catalog.TemplateCatalog;
import com.utn.socialnotifications.notifications.channels.mail.catalog.TemplateDefinition;
import com.utn.socialnotifications.notifications.channels.mail.dto.MailRequestedPayload;
import com.utn.socialnotifications.notifications.channels.mail.entities.FailureReason;
import com.utn.socialnotifications.notifications.channels.mail.entities.MailLog;
import com.utn.socialnotifications.notifications.channels.mail.ratelimit.MailRateLimiter;
import com.utn.socialnotifications.notifications.channels.mail.ratelimit.RateLimitResult;
import com.utn.socialnotifications.notifications.channels.mail.repositories.MailLogRepository;
import com.utn.socialnotifications.notifications.channels.mail.transport.MailTransportFactory;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.PropertySourcesPlaceholdersResolver;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.context.support.ReloadableResourceBundleMessageSource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

/**
 * Pins the three mail types Users publishes for the backup address and the Google link (issue 131).
 * The configuration is read from the real {@code application.yml}, so a typo there fails here.
 */
class SecondaryEmailMailTemplatesTest {

    private static final String CHANGE_CODE = "EMAIL_SECONDARY_EMAIL_CHANGE_CODE";
    private static final String GOOGLE_CODE = "EMAIL_GOOGLE_LINK_CODE";
    private static final String VERIFICATION = "EMAIL_SECONDARY_EMAIL_VERIFICATION";
    private static final Locale ES_AR = Locale.forLanguageTag("es-AR");

    private final MailingProperties properties = realProperties();

    @Test
    void theCatalogAcceptsTheRealConfigurationWithTheThreeTypes() {
        ReloadableResourceBundleMessageSource messages = messages();

        TemplateCatalog catalog = new TemplateCatalog(properties, messages);

        assertDoesNotThrow(catalog::afterPropertiesSet);
        assertTrue(catalog.resolve(CHANGE_CODE).isPresent());
        assertTrue(catalog.resolve(GOOGLE_CODE).isPresent());
        assertTrue(catalog.resolve(VERIFICATION).isPresent());
    }

    @Test
    void eachTypeDeclaresTheFileSubjectVariablesAndRetryPolicyOfTheContract() {
        assertDefinition(CHANGE_CODE, "secondary-email-change-code.html",
                "email.secondary.change.code.subject", List.of("firstNames", "code", "correo"),
                RetryPolicyClass.SHORT);
        assertDefinition(GOOGLE_CODE, "google-link-code.html",
                "email.google.link.code.subject", List.of("firstNames", "code", "correo"),
                RetryPolicyClass.SHORT);
        assertDefinition(VERIFICATION, "secondary-email-verification.html",
                "email.secondary.verification.subject", List.of("firstNames", "enlace"),
                RetryPolicyClass.STANDARD);
    }

    @Test
    void theSubjectsResolveAndAreDifferentFromEachOther() {
        ReloadableResourceBundleMessageSource messages = messages();

        String change = messages.getMessage("email.secondary.change.code.subject", null, ES_AR);
        String google = messages.getMessage("email.google.link.code.subject", null, ES_AR);
        String verification = messages.getMessage("email.secondary.verification.subject", null, ES_AR);

        assertFalse(change.isBlank());
        assertFalse(google.isBlank());
        assertFalse(verification.isBlank());
        assertEquals(3, List.of(change, google, verification).stream().distinct().count());
    }

    @Test
    void theChangeCodeMailShowsTheCodeAndTheAddressBeingStored() {
        String html = render(CHANGE_CODE, Map.of("firstNames", "Ana", "code", "481920",
                "correo", "usuario178@example.com"));

        assertTrue(html.contains("Ana"));
        assertTrue(html.contains("481920"));
        assertTrue(html.contains("usuario178@example.com"));
        assertTrue(html.toLowerCase(ES_AR).contains("respaldo"));
    }

    @Test
    void theGoogleLinkMailShowsTheCodeAndTheGoogleAddress() {
        String html = render(GOOGLE_CODE, Map.of("firstNames", "Ana", "code", "481920",
                "correo", "usuario112@example.com"));

        assertTrue(html.contains("Ana"));
        assertTrue(html.contains("481920"));
        assertTrue(html.contains("usuario112@example.com"));
        assertTrue(html.contains("Google"));
    }

    @Test
    void theVerificationMailLinksToTheTokenUrl() {
        String html = render(VERIFICATION, Map.of("firstNames", "Ana",
                "enlace", "https://app.example/secondary-email?token=abc123"));

        assertTrue(html.contains("Ana"));
        assertTrue(html.contains("href=\"https://app.example/secondary-email?token=abc123\""));
        assertFalse(html.contains("href=\"#\""));
    }

    @Test
    void theAddressIsEscapedSoItCannotInjectMarkup() {
        String hostile = "<script>alert(1)</script>@x.com";

        String change = render(CHANGE_CODE, Map.of("firstNames", "Ana", "code", "481920", "correo", hostile));
        String google = render(GOOGLE_CODE, Map.of("firstNames", "Ana", "code", "481920", "correo", hostile));

        for (String html : List.of(change, google)) {
            assertTrue(html.contains("&lt;script&gt;"));
            assertFalse(html.contains("<script>"));
        }
    }

    @Test
    void aMissingRequiredVariableIsRejectedAsInvalidRequest() {
        for (String eventType : List.of(CHANGE_CODE, GOOGLE_CODE, VERIFICATION)) {
            TemplateDefinition definition = properties.templates().get(eventType);
            for (String missing : definition.requiredVariables()) {
                Map<String, Object> variables = new HashMap<>();
                definition.requiredVariables().forEach(name -> variables.put(name, "value"));
                variables.remove(missing);

                DispatchOutcome outcome = dispatch(eventType, definition, variables);

                assertEquals(DispatchOutcome.Type.TERMINAL, outcome.type());
                assertEquals(FailureReason.INVALID_REQUEST, outcome.reason());
                assertEquals("Missing variable: " + missing, outcome.error());
            }
        }
    }

    private void assertDefinition(final String eventType, final String file, final String subjectKey,
                                  final List<String> variables, final RetryPolicyClass retry) {
        TemplateDefinition definition = properties.templates().get(eventType);
        assertTrue(definition != null, eventType + " is not registered in app.mailing.templates");
        assertEquals(file, definition.file());
        assertEquals(subjectKey, definition.subjectKey());
        assertEquals(variables, definition.requiredVariables());
        assertEquals(retry, definition.retryPolicy());
    }

    private DispatchOutcome dispatch(final String eventType, final TemplateDefinition definition,
                                     final Map<String, Object> variables) {
        MailLogRepository repository = mock(MailLogRepository.class);
        TemplateCatalog catalog = mock(TemplateCatalog.class);
        MailRateLimiter rateLimiter = mock(MailRateLimiter.class);
        UUID eventId = UUID.randomUUID();
        when(catalog.resolve(eventType)).thenReturn(Optional.of(definition));
        when(repository.findByEventId(eventId)).thenReturn(Optional.empty());
        when(repository.save(any(MailLog.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(rateLimiter.check(any(String.class), any(String.class))).thenReturn(RateLimitResult.accepted());
        MailDispatchService service = new MailDispatchService(repository, catalog, mock(TemplateRenderer.class),
                mock(MailTransportFactory.class), rateLimiter, mock(MailOutcomeRecorder.class));

        return service.dispatch(new EventEnvelope<>(eventId, eventType, 1, Instant.now(),
                "tema-01-users-service", new MailRequestedPayload("usuario122@example.com", variables)),
                DeliveryOrigin.MAIN_TOPIC);
    }

    private String render(final String eventType, final Map<String, Object> variables) {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setTemplateMode(TemplateMode.HTML);
        resolver.setCharacterEncoding("UTF-8");
        SpringTemplateEngine engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);
        return engine.process(properties.templates().get(eventType).file(), new Context(ES_AR, variables));
    }

    private static ReloadableResourceBundleMessageSource messages() {
        ReloadableResourceBundleMessageSource messages = new ReloadableResourceBundleMessageSource();
        messages.setBasename("classpath:messages");
        messages.setDefaultEncoding("UTF-8");
        return messages;
    }

    private static MailingProperties realProperties() {
        try {
            List<PropertySource<?>> loaded = new YamlPropertySourceLoader()
                    .load("application", new ClassPathResource("application.yml"));
            MutablePropertySources sources = new MutablePropertySources();
            loaded.forEach(sources::addLast);
            Binder binder = new Binder(ConfigurationPropertySources.from(sources),
                    new PropertySourcesPlaceholdersResolver(sources));
            return binder.bind("app.mailing", MailingProperties.class).get();
        } catch (java.io.IOException exception) {
            throw new IllegalStateException("Could not read application.yml", exception);
        }
    }
}
