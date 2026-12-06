package com.utn.socialnotifications.notifications.channels.mail.core;

import com.utn.socialnotifications.notifications.channels.mail.catalog.TemplateDefinition;
import com.utn.socialnotifications.notifications.channels.mail.dto.MailRequestedPayload.OrganizationBranding;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

@Component
public class TemplateRenderer {

    private static final Locale ES_AR = Locale.forLanguageTag("es-AR");

    private static final Locale EN = Locale.forLanguageTag("en");

    private static final Locale PT = Locale.forLanguageTag("pt");

    private final TemplateEngine templateEngine;

    private final MessageSource messages;

    @Autowired
    public TemplateRenderer(final TemplateEngine engine, final MessageSource messageSource) {
        this.templateEngine = engine;
        this.messages = messageSource;
    }

    public MailComposition render(final String to, final TemplateDefinition definition,
                                  final Map<String, Object> variables) {
        return render(to, definition, variables, null);
    }

    public MailComposition render(final String to, final TemplateDefinition definition,
                                  final Map<String, Object> variables, final OrganizationBranding organization) {
        try {
            Locale locale = resolveLocale(variables);
            Context bodyContext = new Context(locale, variables);
            String body = templateEngine.process(definition.file(), bodyContext);
            MailBranding branding = MailBranding.from(organization);
            Map<String, Object> layoutVariables = new HashMap<>();
            layoutVariables.put("body", body);
            // The platform serves several universities: the header only names an organization that sent its own.
            layoutVariables.put("brandName", branding.fromOrganization() ? branding.displayName() : null);
            layoutVariables.put("mascot", definition.mascot());
            layoutVariables.put("brandPrimaryColor", branding.primaryColor());
            Context layoutContext = new Context(locale, layoutVariables);
            String html = templateEngine.process("layout-base", layoutContext);
            String subject = messages.getMessage(definition.subjectKey(), null, locale);
            return new MailComposition(to, subject, html, branding.fromAddress(), branding.fromDisplayName());
        } catch (RuntimeException exception) {
            throw new TemplateRenderException("Could not render mail template", exception);
        }
    }

    private static Locale resolveLocale(final Map<String, Object> variables) {
        if (variables == null) {
            return ES_AR;
        }
        Object raw = variables.get("locale");
        if (raw == null) {
            return ES_AR;
        }
        String normalized = raw.toString().trim().toLowerCase(Locale.ROOT);
        if (normalized.startsWith("en")) {
            return EN;
        }
        if (normalized.startsWith("pt")) {
            return PT;
        }
        return ES_AR;
    }
}
