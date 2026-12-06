package com.utn.socialnotifications.notifications.channels.mail.core;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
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
import com.utn.socialnotifications.notifications.channels.mail.transport.MailTransport;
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
 * Pins the EMAIL_ADMIN_MFA_EMERGENCY_USED mail type required by HU-9245 AC3.
 *
 * <p>Users publishes one individual event per eligible ADMIN on {@code notifications.events}
 * when any administrator logs in via MFA emergency recovery. The feature flag
 * {@code users.admin-emergency-recovery.notifications-enabled} in tpi-users must be enabled
 * once this template is deployed.</p>
 *
 * <p>The configuration is read from the real {@code application.yml}, so any typo there fails
 * immediately here — consistent with other mail template test classes in this package.</p>
 */
class AdminMfaEmergencyUsedMailTemplateTest {

    private static final String EVENT_TYPE = "EMAIL_ADMIN_MFA_EMERGENCY_USED";
    private static final Locale ES_AR = Locale.forLanguageTag("es-AR");

    private final MailingProperties properties = realProperties();

    // -------------------------------------------------------------------------
    // Catalog registration
    // -------------------------------------------------------------------------

    @Test
    void theCatalogAcceptsTheRealConfigurationWithTheEmailType() {
        ReloadableResourceBundleMessageSource messages = messages();

        TemplateCatalog catalog = new TemplateCatalog(properties, messages);

        assertDoesNotThrow(catalog::afterPropertiesSet);
        assertTrue(catalog.resolve(EVENT_TYPE).isPresent(),
                EVENT_TYPE + " must be registered in app.mailing.templates");
    }

    @Test
    void theTypeDeclaresTheCorrectFileSubjectVariablesAndRetryPolicy() {
        TemplateDefinition definition = properties.templates().get(EVENT_TYPE);

        assertTrue(definition != null, EVENT_TYPE + " is not registered in app.mailing.templates");
        assertTrue(definition.file().equals("admin-mfa-emergency-used.html"),
                "Template file must be admin-mfa-emergency-used.html");
        assertTrue(definition.subjectKey().equals("email.admin.mfa.emergency.used.subject"),
                "Subject key must be email.admin.mfa.emergency.used.subject");
        assertTrue(definition.requiredVariables().containsAll(List.of("adminId", "recoveryReference", "occurredAt")),
                "Required variables must include adminId, recoveryReference and occurredAt");
        assertTrue(definition.retryPolicy() == RetryPolicyClass.STANDARD,
                "Retry policy must be STANDARD for security alert emails");
    }

    // -------------------------------------------------------------------------
    // Subject internationalisation
    // -------------------------------------------------------------------------

    @Test
    void theSubjectKeyResolvesToANonBlankSpanishString() {
        ReloadableResourceBundleMessageSource messages = messages();

        TemplateDefinition definition = properties.templates().get(EVENT_TYPE);
        assertTrue(definition != null, EVENT_TYPE + " is not registered");

        String subject = messages.getMessage(definition.subjectKey(), null, ES_AR);

        assertFalse(subject.isBlank(), "Subject must not be blank");
    }

    @Test
    void theSubjectIsDifferentFromTheBreakglassAlertSubject() {
        ReloadableResourceBundleMessageSource messages = messages();

        String mfaEmergencySubject = messages.getMessage(
                "email.admin.mfa.emergency.used.subject", null, ES_AR);
        String breakglassSubject = messages.getMessage(
                "email.breakglass.subject", null, ES_AR);

        assertNotEquals(mfaEmergencySubject, breakglassSubject,
                "EMAIL_ADMIN_MFA_EMERGENCY_USED and EMAIL_BREAKGLASS_ALERT must have distinct subjects");
    }

    // -------------------------------------------------------------------------
    // Template rendering
    // -------------------------------------------------------------------------

    @Test
    void theTemplateRendersAllThreeVariables() {
        String adminId = UUID.randomUUID().toString();
        String recoveryReference = UUID.randomUUID().toString();
        String occurredAt = Instant.now().toString();

        String html = render(Map.of(
                "adminId", adminId,
                "recoveryReference", recoveryReference,
                "occurredAt", occurredAt));

        assertTrue(html.contains(adminId), "Rendered HTML must contain adminId");
        assertTrue(html.contains(recoveryReference), "Rendered HTML must contain recoveryReference");
        assertTrue(html.contains(occurredAt), "Rendered HTML must contain occurredAt");
    }

    @Test
    void theTemplateEscapesHostileInputInAdminId() {
        String hostile = "<script>alert(1)</script>";

        String html = render(Map.of(
                "adminId", hostile,
                "recoveryReference", UUID.randomUUID().toString(),
                "occurredAt", Instant.now().toString()));

        assertTrue(html.contains("&lt;script&gt;"),
                "HTML entity escaping must be applied to adminId");
        assertFalse(html.contains("<script>"),
                "Raw <script> tag must not appear in rendered output");
    }

    @Test
    void theTemplateEscapesHostileInputInRecoveryReference() {
        String hostile = "<img src=x onerror=alert(1)>";

        String html = render(Map.of(
                "adminId", UUID.randomUUID().toString(),
                "recoveryReference", hostile,
                "occurredAt", Instant.now().toString()));

        assertFalse(html.contains("<img"), "Raw <img> tag must not appear in rendered output");
    }

    // -------------------------------------------------------------------------
    // Dispatch — missing variable validation
    // -------------------------------------------------------------------------

    @Test
    void aMissingRequiredVariableIsRejectedAsInvalidRequest() {
        TemplateDefinition definition = properties.templates().get(EVENT_TYPE);
        assertTrue(definition != null, EVENT_TYPE + " is not registered");

        for (String missing : definition.requiredVariables()) {
            Map<String, Object> variables = new HashMap<>();
            definition.requiredVariables().forEach(name -> variables.put(name, "value"));
            variables.remove(missing);

            DispatchOutcome outcome = dispatch(variables);

            assertTrue(outcome.type() == DispatchOutcome.Type.TERMINAL,
                    "Missing variable " + missing + " must produce a TERMINAL outcome");
            assertTrue(outcome.reason() == FailureReason.INVALID_REQUEST,
                    "Missing variable " + missing + " must produce INVALID_REQUEST reason");
            assertTrue(outcome.error().contains(missing),
                    "Error message must mention the missing variable: " + missing);
        }
    }

    @Test
    void aValidDispatchWithAllVariablesIsAcceptedByTheService() {
        MailLogRepository repository = mock(MailLogRepository.class);
        TemplateCatalog catalog = new TemplateCatalog(properties, messages());
        assertDoesNotThrow(catalog::afterPropertiesSet);

        MailRateLimiter rateLimiter = mock(MailRateLimiter.class);
        when(rateLimiter.check(any(String.class), any(String.class))).thenReturn(RateLimitResult.accepted());

        UUID eventId = UUID.randomUUID();
        when(repository.findByEventId(eventId)).thenReturn(Optional.empty());
        when(repository.save(any(MailLog.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(repository.saveAndFlush(any(MailLog.class))).thenAnswer(invocation -> invocation.getArgument(0));

        MailDispatchService service = new MailDispatchService(
                repository, catalog, mock(TemplateRenderer.class),
                transportFactory(), rateLimiter, mock(MailOutcomeRecorder.class));

        Map<String, Object> variables = Map.of(
                "adminId", UUID.randomUUID().toString(),
                "recoveryReference", UUID.randomUUID().toString(),
                "occurredAt", Instant.now().toString());

        DispatchOutcome outcome = service.dispatch(
                new EventEnvelope<>(eventId, EVENT_TYPE, 1, Instant.now(),
                        "tema-01-users-service",
                        new MailRequestedPayload("usuario52@example.com", variables)),
                DeliveryOrigin.MAIN_TOPIC);

        // UNKNOWN_TEMPLATE would mean registration failed; any other outcome means the template resolved
        assertFalse(outcome.reason() == FailureReason.UNKNOWN_TEMPLATE,
                "Dispatch must not fail with UNKNOWN_TEMPLATE — template registration is missing");
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static MailTransportFactory transportFactory() {
        MailTransportFactory factory = mock(MailTransportFactory.class);
        when(factory.resolve()).thenReturn(mock(MailTransport.class));
        return factory;
    }

    private String render(final Map<String, Object> variables) {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setTemplateMode(TemplateMode.HTML);
        resolver.setCharacterEncoding("UTF-8");
        SpringTemplateEngine engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);
        return engine.process(properties.templates().get(EVENT_TYPE).file(),
                new Context(ES_AR, variables));
    }

    private DispatchOutcome dispatch(final Map<String, Object> variables) {
        MailLogRepository repository = mock(MailLogRepository.class);
        TemplateCatalog catalog = mock(TemplateCatalog.class);
        MailRateLimiter rateLimiter = mock(MailRateLimiter.class);
        UUID eventId = UUID.randomUUID();
        TemplateDefinition definition = properties.templates().get(EVENT_TYPE);
        when(catalog.resolve(EVENT_TYPE)).thenReturn(Optional.of(definition));
        when(repository.findByEventId(eventId)).thenReturn(Optional.empty());
        when(repository.save(any(MailLog.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(rateLimiter.check(any(String.class), any(String.class))).thenReturn(RateLimitResult.accepted());

        MailDispatchService service = new MailDispatchService(
                repository, catalog, mock(TemplateRenderer.class),
                transportFactory(), rateLimiter, mock(MailOutcomeRecorder.class));

        return service.dispatch(
                new EventEnvelope<>(eventId, EVENT_TYPE, 1, Instant.now(),
                        "tema-01-users-service",
                        new MailRequestedPayload("usuario52@example.com", variables)),
                DeliveryOrigin.MAIN_TOPIC);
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
