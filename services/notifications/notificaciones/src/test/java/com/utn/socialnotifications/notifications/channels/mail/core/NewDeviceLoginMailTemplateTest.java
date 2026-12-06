package com.utn.socialnotifications.notifications.channels.mail.core;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
import java.io.IOException;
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
 * Pins the EMAIL_NEW_DEVICE_LOGIN mail type (Taiga US 9231, "aviso de inicio de sesion desde un
 * dispositivo o lugar nuevo").
 *
 * <p>Users publishes this event on {@code notifications.events} when a known account logs in from
 * a browser or operating system, or a place, that its login history does not hold. The payload is
 * {@code firstNames}, {@code fecha}, {@code dispositivo} and {@code ubicacion}; the last one is an
 * empty string when users does not know the place, so the template treats it as optional. Until
 * this type existed the event ended in the DLT as UNKNOWN_TEMPLATE and no mail was sent.</p>
 *
 * <p>The configuration is read from the real {@code application.yml}, so any typo there fails
 * here, as in the other mail template tests of this package.</p>
 */
class NewDeviceLoginMailTemplateTest {

    private static final String EVENT_TYPE = "EMAIL_NEW_DEVICE_LOGIN";
    private static final Locale ES_AR = Locale.forLanguageTag("es-AR");

    private final MailingProperties properties = realProperties();

    // -------------------------------------------------------------------------
    // Catalog registration
    // -------------------------------------------------------------------------

    @Test
    void theCatalogAcceptsTheRealConfigurationWithTheEmailType() {
        TemplateCatalog catalog = new TemplateCatalog(properties, messages());

        assertDoesNotThrow(catalog::afterPropertiesSet);
        assertTrue(catalog.resolve(EVENT_TYPE).isPresent(),
                EVENT_TYPE + " must be registered in app.mailing.templates");
    }

    @Test
    void theTypeDeclaresTheFileSubjectVariablesAndRetryPolicy() {
        TemplateDefinition definition = properties.templates().get(EVENT_TYPE);

        assertNotNull(definition, EVENT_TYPE + " is not registered in app.mailing.templates");
        assertEquals("new-device-login.html", definition.file());
        assertEquals("email.new.device.login.subject", definition.subjectKey());
        assertEquals(List.of("firstNames", "fecha", "dispositivo"), definition.requiredVariables(),
                "The place is optional: users sends it empty when it does not know it");
        assertEquals(RetryPolicyClass.SHORT, definition.retryPolicy());
    }

    // -------------------------------------------------------------------------
    // Subject
    // -------------------------------------------------------------------------

    @Test
    void theSubjectResolvesToANonBlankStringDifferentFromTheLoginNotice() {
        ReloadableResourceBundleMessageSource messages = messages();

        String subject = messages.getMessage("email.new.device.login.subject", null, ES_AR);
        String loginNotice = messages.getMessage("email.login.notice.subject", null, ES_AR);

        assertFalse(subject.isBlank(), "Subject must not be blank");
        assertNotEquals(loginNotice, subject,
                "EMAIL_NEW_DEVICE_LOGIN and EMAIL_LOGIN_NOTICE must have distinct subjects");
    }

    // -------------------------------------------------------------------------
    // Rendering
    // -------------------------------------------------------------------------

    @Test
    void theTemplateRendersTheNameTheDateTheDeviceAndThePlace() {
        String html = render(Map.of(
                "firstNames", "Lorenzo",
                "fecha", "2026-10-21T15:30:00Z",
                "dispositivo", "Firefox en Linux",
                "ubicacion", "AR, Cordoba"));

        assertTrue(html.contains("Lorenzo"), "Rendered HTML must contain firstNames");
        assertTrue(html.contains("2026-10-21T15:30:00Z"), "Rendered HTML must contain fecha");
        assertTrue(html.contains("Firefox en Linux"), "Rendered HTML must contain dispositivo");
        assertTrue(html.contains("AR, Cordoba"), "Rendered HTML must contain ubicacion");
        assertTrue(html.contains("Ubicaci"), "The place line must be present when the place is known");
    }

    @Test
    void thePlaceLineIsOmittedWhenThePlaceIsEmpty() {
        String html = render(Map.of(
                "firstNames", "Lorenzo",
                "fecha", "2026-10-21T15:30:00Z",
                "dispositivo", "Dispositivo desconocido",
                "ubicacion", ""));

        assertTrue(html.contains("Dispositivo desconocido"), "The device line must still be there");
        assertFalse(html.contains("Ubicaci"), "No place line may be rendered for an empty place");
    }

    @Test
    void thePlaceLineIsOmittedWhenThePlaceIsAbsent() {
        String html = render(Map.of(
                "firstNames", "Lorenzo",
                "fecha", "2026-10-21T15:30:00Z",
                "dispositivo", "Chrome en Windows"));

        assertFalse(html.contains("Ubicaci"), "No place line may be rendered without a place");
    }

    @Test
    void theTemplateEscapesHostileInputInEveryVariable() {
        String hostile = "<script>alert(1)</script>";

        String html = render(Map.of(
                "firstNames", hostile,
                "fecha", hostile,
                "dispositivo", hostile,
                "ubicacion", hostile));

        assertTrue(html.contains("&lt;script&gt;"), "HTML entity escaping must be applied");
        assertFalse(html.contains("<script>"), "Raw <script> tag must not appear in rendered output");
    }

    // -------------------------------------------------------------------------
    // Dispatch validation
    // -------------------------------------------------------------------------

    @Test
    void aMissingRequiredVariableIsRejectedAsInvalidRequest() {
        TemplateDefinition definition = properties.templates().get(EVENT_TYPE);
        assertNotNull(definition, EVENT_TYPE + " is not registered");

        for (String missing : definition.requiredVariables()) {
            Map<String, Object> variables = new HashMap<>();
            definition.requiredVariables().forEach(name -> variables.put(name, "value"));
            variables.remove(missing);

            DispatchOutcome outcome = dispatch(variables);

            assertEquals(DispatchOutcome.Type.TERMINAL, outcome.type(),
                    "Missing variable " + missing + " must produce a TERMINAL outcome");
            assertEquals(FailureReason.INVALID_REQUEST, outcome.reason(),
                    "Missing variable " + missing + " must produce INVALID_REQUEST");
            assertTrue(outcome.error().contains(missing),
                    "Error message must mention the missing variable: " + missing);
        }
    }

    @Test
    void theEventUsersPublishesIsNotRejectedWhetherThePlaceIsKnownOrEmpty() {
        Map<String, Object> withPlace = Map.of(
                "firstNames", "Lorenzo", "fecha", "2026-10-21T15:30:00Z",
                "dispositivo", "Chrome en Windows", "ubicacion", "AR, Cordoba");
        Map<String, Object> emptyPlace = Map.of(
                "firstNames", "Lorenzo", "fecha", "2026-10-21T15:30:00Z",
                "dispositivo", "Chrome en Windows", "ubicacion", "");
        Map<String, Object> noPlaceKey = Map.of(
                "firstNames", "Lorenzo", "fecha", "2026-10-21T15:30:00Z",
                "dispositivo", "Chrome en Windows");

        for (Map<String, Object> variables : List.of(withPlace, emptyPlace, noPlaceKey)) {
            DispatchOutcome outcome = dispatch(variables);

            assertNotEquals(FailureReason.INVALID_REQUEST, outcome.reason(),
                    "The real payload shapes of users must pass the variable check: " + variables);
        }
    }

    @Test
    void theServiceKnowsTheTemplateSoTheEventDoesNotEndInTheDlt() {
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

        DispatchOutcome outcome = service.dispatch(
                new EventEnvelope<>(eventId, EVENT_TYPE, 1, Instant.now(),
                        "tema-01-users-service",
                        new MailRequestedPayload("usuario177@example.com", Map.of(
                                "firstNames", "Lorenzo",
                                "fecha", Instant.now().toString(),
                                "dispositivo", "Chrome en Windows",
                                "ubicacion", ""))),
                DeliveryOrigin.MAIN_TOPIC);

        assertNotEquals(FailureReason.UNKNOWN_TEMPLATE, outcome.reason(),
                "UNKNOWN_TEMPLATE means the type is not registered and the mail is never sent");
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
                        new MailRequestedPayload("usuario177@example.com", variables)),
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
        } catch (IOException exception) {
            throw new IllegalStateException("Could not read application.yml", exception);
        }
    }
}
