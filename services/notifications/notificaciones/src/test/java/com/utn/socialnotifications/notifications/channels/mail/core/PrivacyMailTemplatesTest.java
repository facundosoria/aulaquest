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
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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

/**
 * Pins the {@code EMAIL_PRIVACY_REQUEST_UPDATE} and {@code EMAIL_PRIVACY_TASK_NOTICE} mail
 * templates for the ARCO data-rights workflows (Law 25.326, Issue #421).
 */
class PrivacyMailTemplatesTest {

    private static final String REQUEST_UPDATE = "EMAIL_PRIVACY_REQUEST_UPDATE";
    private static final String TASK_NOTICE = "EMAIL_PRIVACY_TASK_NOTICE";

    private static final List<String> REQUEST_KINDS = List.of(
            "RECEIVED",
            "IDENTITY_VERIFIED",
            "INFO_REQUESTED",
            "APPROVED",
            "REJECTED",
            "CANCELLED",
            "EXPIRED",
            "DEADLINE_WARNING",
            "COMPLETED");

    private static final List<String> TASK_TYPES = List.of(
            "DATA_REQUEST_REVIEW",
            "PEER_REVIEW",
            "DATA_REQUEST_EXECUTION",
            "RESOLVER_UNAVAILABLE",
            "TEMPLATE_SECOND_APPROVAL");

    private static final List<String> LOCALES = List.of("es", "en", "pt");

    private final MailingProperties properties = realProperties();

    @Test
    void theCatalogAcceptsBothPrivacyMailTypes() {
        TemplateCatalog catalog = new TemplateCatalog(properties, messages());

        assertDoesNotThrow(catalog::afterPropertiesSet);
        assertTrue(catalog.resolve(REQUEST_UPDATE).isPresent());
        assertTrue(catalog.resolve(TASK_NOTICE).isPresent());
    }

    @Test
    void requestUpdateDeclaresTheExpectedFileSubjectVariablesAndRetryPolicy() {
        TemplateDefinition definition = properties.templates().get(REQUEST_UPDATE);

        assertNotNull(definition);
        assertEquals("privacy-request-update.html", definition.file());
        assertEquals("email.privacy.request.update.subject", definition.subjectKey());
        assertEquals(
                List.of("firstNames", "kind", "number", "type", "status", "dueAt", "locale"),
                definition.requiredVariables());
        assertEquals(RetryPolicyClass.STANDARD, definition.retryPolicy());
    }

    @Test
    void taskNoticeDeclaresTheExpectedFileSubjectVariablesAndRetryPolicy() {
        TemplateDefinition definition = properties.templates().get(TASK_NOTICE);

        assertNotNull(definition);
        assertEquals("privacy-task-notice.html", definition.file());
        assertEquals("email.privacy.task.notice.subject", definition.subjectKey());
        assertEquals(
                List.of("taskType", "number", "dueAt", "locale"),
                definition.requiredVariables());
        assertEquals(RetryPolicyClass.STANDARD, definition.retryPolicy());
    }

    @Test
    void subjectsResolveInSpanishEnglishAndPortuguese() {
        ReloadableResourceBundleMessageSource messages = messages();

        for (String key : List.of("email.privacy.request.update.subject", "email.privacy.task.notice.subject")) {
            String es = messages.getMessage(key, null, Locale.forLanguageTag("es-AR"));
            String en = messages.getMessage(key, null, Locale.forLanguageTag("en"));
            String pt = messages.getMessage(key, null, Locale.forLanguageTag("pt"));

            assertFalse(es.isBlank());
            assertFalse(en.isBlank());
            assertFalse(pt.isBlank());
            assertNotEquals(es, en);
            assertNotEquals(es, pt);
            assertNotEquals(en, pt);
        }
    }

    @Test
    void requestUpdateRendersDistinctCopyForEveryKindInEachLocale() {
        for (String locale : LOCALES) {
            Set<String> renderedBodies = new HashSet<>();
            for (String kind : REQUEST_KINDS) {
                MailComposition composition = render(REQUEST_UPDATE, Map.of(
                        "firstNames", "Ada",
                        "kind", kind,
                        "number", "DR-2026-000042",
                        "type", "ACCESS",
                        "status", kind,
                        "dueAt", "2026-11-25T00:00:00Z",
                        "locale", locale));

                String html = composition.html();
                assertTrue(html.contains("Ada"));
                assertTrue(html.contains("DR-2026-000042"));
                assertTrue(html.contains("ACCESS"));
                assertTrue(html.contains("2026-11-25T00:00:00Z"));
                renderedBodies.add(html);
            }
            assertEquals(REQUEST_KINDS.size(), renderedBodies.size(),
                    "Every kind must render its own text for locale " + locale);
        }
    }

    @Test
    void rejectedAndExpiredIncludeAaipAndHabeasDataRemedyNoticeAcrossAllLocales() {
        for (String locale : LOCALES) {
            for (String kind : List.of("REJECTED", "EXPIRED")) {
                String html = render(REQUEST_UPDATE, Map.of(
                        "firstNames", "Ada",
                        "kind", kind,
                        "number", "DR-2026-000099",
                        "type", "ERASURE",
                        "status", kind,
                        "dueAt", "2026-11-25T00:00:00Z",
                        "locale", locale)).html();

                assertTrue(html.contains("AAIP"),
                        kind + " in locale " + locale + " must mention AAIP");
                assertTrue(html.toLowerCase(Locale.ROOT).contains("beas data"),
                        kind + " in locale " + locale + " must mention habeas data");
            }

            String receivedHtml = render(REQUEST_UPDATE, Map.of(
                    "firstNames", "Ada",
                    "kind", "RECEIVED",
                    "number", "DR-2026-000099",
                    "type", "ERASURE",
                    "status", "RECEIVED",
                    "dueAt", "2026-11-25T00:00:00Z",
                    "locale", locale)).html();
            assertFalse(receivedHtml.contains("AAIP"),
                    "RECEIVED must not include the rejection/expiry AAIP remedy notice");
        }
    }

    @Test
    void taskNoticeRendersDistinctCopyForEveryTaskTypeInEachLocaleWithoutPersonalData() {
        for (String locale : LOCALES) {
            Set<String> renderedBodies = new HashSet<>();
            for (String taskType : TASK_TYPES) {
                String html = render(TASK_NOTICE, Map.of(
                        "taskType", taskType,
                        "number", "DR-2026-000123",
                        "dueAt", "2026-11-25T00:00:00Z",
                        "locale", locale)).html();

                assertTrue(html.contains(taskType));
                assertTrue(html.contains("DR-2026-000123"));
                assertTrue(html.contains("2026-11-25T00:00:00Z"));
                renderedBodies.add(html);
            }
            assertEquals(TASK_TYPES.size(), renderedBodies.size(),
                    "Every taskType must render its own text for locale " + locale);
        }
    }

    @Test
    void taskNoticeOmitsDueAtLineWhenEmptyAsInSecondTemplateApproval() {
        String html = render(TASK_NOTICE, Map.of(
                "taskType", "TEMPLATE_SECOND_APPROVAL",
                "number", "3",
                "dueAt", "",
                "locale", "es")).html();

        assertTrue(html.contains("TEMPLATE_SECOND_APPROVAL"));
        assertFalse(html.contains("Vencimiento legal"));
    }

    @Test
    void templatesEscapeHostileInputInEveryVariable() {
        String hostile = "<script>alert(1)</script>";

        String updateHtml = render(REQUEST_UPDATE, Map.of(
                "firstNames", hostile,
                "kind", "RECEIVED",
                "number", hostile,
                "type", hostile,
                "status", hostile,
                "dueAt", hostile,
                "locale", "es")).html();
        assertTrue(updateHtml.contains("&lt;script&gt;"));
        assertFalse(updateHtml.contains("<script>"));

        String taskHtml = render(TASK_NOTICE, Map.of(
                "taskType", hostile,
                "number", hostile,
                "dueAt", hostile,
                "locale", "es")).html();
        assertTrue(taskHtml.contains("&lt;script&gt;"));
        assertFalse(taskHtml.contains("<script>"));
    }

    @Test
    void missingRequiredVariablesAreRejectedAsInvalidRequest() {
        for (String eventType : List.of(REQUEST_UPDATE, TASK_NOTICE)) {
            TemplateDefinition definition = properties.templates().get(eventType);
            for (String missing : definition.requiredVariables()) {
                Map<String, Object> variables = new HashMap<>();
                definition.requiredVariables().forEach(name -> variables.put(name, "value"));
                variables.remove(missing);

                DispatchOutcome outcome = dispatch(eventType, variables);

                assertEquals(DispatchOutcome.Type.TERMINAL, outcome.type());
                assertEquals(FailureReason.INVALID_REQUEST, outcome.reason());
                assertTrue(outcome.error().contains(missing));
            }
        }
    }

    private MailComposition render(final String eventType, final Map<String, Object> variables) {
        TemplateRenderer renderer = renderer();
        TemplateDefinition definition = properties.templates().get(eventType);
        return renderer.render("usuario177@example.com", definition, variables);
    }

    private static TemplateRenderer renderer() {
        org.thymeleaf.templateresolver.ClassLoaderTemplateResolver resolver =
                new org.thymeleaf.templateresolver.ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setTemplateMode(org.thymeleaf.templatemode.TemplateMode.HTML);
        resolver.setCharacterEncoding("UTF-8");
        org.thymeleaf.spring6.SpringTemplateEngine engine = new org.thymeleaf.spring6.SpringTemplateEngine();
        engine.setTemplateResolver(resolver);
        return new TemplateRenderer(engine, messages());
    }

    private DispatchOutcome dispatch(final String eventType, final Map<String, Object> variables) {
        MailLogRepository repository = mock(MailLogRepository.class);
        TemplateCatalog catalog = new TemplateCatalog(properties, messages());
        catalog.afterPropertiesSet();
        MailRateLimiter rateLimiter = mock(MailRateLimiter.class);
        UUID eventId = UUID.randomUUID();
        when(repository.findByEventId(eventId)).thenReturn(Optional.empty());
        when(repository.save(any(MailLog.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(repository.saveAndFlush(any(MailLog.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(rateLimiter.check(any(String.class), any(String.class))).thenReturn(RateLimitResult.accepted());

        MailTransportFactory factory = mock(MailTransportFactory.class);
        when(factory.resolve()).thenReturn(mock(MailTransport.class));

        MailDispatchService service = new MailDispatchService(
                repository, catalog, mock(TemplateRenderer.class),
                factory, rateLimiter, mock(MailOutcomeRecorder.class));

        return service.dispatch(
                new EventEnvelope<>(eventId, eventType, 1, Instant.now(),
                        "tema-01-users-service",
                        new MailRequestedPayload("usuario177@example.com", variables)),
                DeliveryOrigin.MAIN_TOPIC);
    }

    private static ReloadableResourceBundleMessageSource messages() {
        ReloadableResourceBundleMessageSource messages = new ReloadableResourceBundleMessageSource();
        messages.setBasename("classpath:messages");
        messages.setDefaultEncoding("UTF-8");
        // Spanish lives in the default bundle: without this, "es" resolves to the JVM's own locale (English here).
        messages.setFallbackToSystemLocale(false);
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
