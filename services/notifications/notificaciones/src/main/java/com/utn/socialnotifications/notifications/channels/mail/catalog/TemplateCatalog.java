package com.utn.socialnotifications.notifications.channels.mail.catalog;

import java.util.Locale;
import java.util.Optional;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.context.MessageSource;
import org.springframework.context.NoSuchMessageException;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

@Component
public class TemplateCatalog implements InitializingBean {

    private static final Locale ES_AR = Locale.forLanguageTag("es-AR");

    private final MailingProperties properties;

    private final MessageSource messages;

    public TemplateCatalog(final MailingProperties mailingProperties, final MessageSource messageSource) {
        this.properties = mailingProperties;
        this.messages = messageSource;
    }

    public Optional<TemplateDefinition> resolve(final String eventType) {
        return Optional.ofNullable(properties.templates().get(eventType));
    }

    @Override
    public void afterPropertiesSet() {
        if (properties.from() == null || properties.from().isBlank()) {
            throw new IllegalStateException("app.mailing.from must not be blank");
        }
        properties.templates().forEach(this::validate);
    }

    private void validate(final String eventType, final TemplateDefinition definition) {
        if (!new ClassPathResource("templates/" + definition.file()).exists()) {
            throw new IllegalStateException("Template file does not exist: " + definition.file());
        }
        if (!new ClassPathResource("mail/" + definition.mascot() + ".png").exists()) {
            throw new IllegalStateException("Mascot image does not exist: " + definition.mascot());
        }
        if (definition.requiredVariables() == null || definition.requiredVariables().isEmpty()) {
            throw new IllegalStateException("required-variables must not be empty for " + eventType);
        }
        try {
            messages.getMessage(definition.subjectKey(), null, ES_AR);
        } catch (NoSuchMessageException exception) {
            throw new IllegalStateException("Missing subject key: " + definition.subjectKey(), exception);
        }
    }
}
