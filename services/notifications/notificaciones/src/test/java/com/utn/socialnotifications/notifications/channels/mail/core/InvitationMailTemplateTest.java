package com.utn.socialnotifications.notifications.channels.mail.core;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.notifications.channels.mail.catalog.MailingProperties;
import com.utn.socialnotifications.notifications.channels.mail.catalog.RetryPolicyClass;
import com.utn.socialnotifications.notifications.channels.mail.catalog.TemplateCatalog;
import com.utn.socialnotifications.notifications.channels.mail.catalog.TemplateDefinition;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.ReloadableResourceBundleMessageSource;
import org.springframework.core.io.ClassPathResource;

class InvitationMailTemplateTest {

    @Test
    void catalogAcceptsTheFourInvitationTemplates() throws Exception {
        ReloadableResourceBundleMessageSource messages = messages();
        TemplateCatalog catalog = new TemplateCatalog(new MailingProperties(
                "smtp", "no-reply@tup.local", 30, null, null, Map.of(
                "EMAIL_COURSE_INVITATION_EXISTING", definition("course-invitation-existing.html",
                        "email.course.invitation.existing.subject", List.of("materia", "enlace", "vence_en_horas"),
                        RetryPolicyClass.STANDARD),
                "EMAIL_COURSE_INVITATION_NEW", definition("course-invitation-new.html",
                        "email.course.invitation.new.subject", List.of("materia", "enlace", "vence_en_horas"),
                        RetryPolicyClass.STANDARD),
                "EMAIL_COHORT_INVITATION_ALERT", definition("cohort-invitation-alert.html",
                        "email.cohort.invitation.alert.subject", List.of("materia", "cantidad", "enlace_panel"),
                        RetryPolicyClass.STANDARD),
                "EMAIL_LOGIN_NOTICE", definition("login-notice.html", "email.login.notice.subject",
                        List.of("firstNames", "fecha"), RetryPolicyClass.SHORT)
        )), messages);

        catalog.afterPropertiesSet();

        assertTrue(catalog.resolve("EMAIL_COURSE_INVITATION_EXISTING").isPresent());
        assertTrue(catalog.resolve("EMAIL_COURSE_INVITATION_NEW").isPresent());
        assertTrue(catalog.resolve("EMAIL_COHORT_INVITATION_ALERT").isPresent());
        assertTrue(catalog.resolve("EMAIL_LOGIN_NOTICE").isPresent());
        assertTrue(html("templates/course-invitation-existing.html").contains("th:href=\"${enlace}\""));
        assertTrue(html("templates/course-invitation-existing.html").contains("código de invitación"));
        assertTrue(html("templates/course-invitation-new.html").contains("Registrate para continuar"));
        assertTrue(html("templates/course-invitation-new.html").contains("th:href=\"${enlace}\""));
        assertTrue(html("templates/cohort-invitation-alert.html").contains("th:text=\"${cantidad}\""));
        assertTrue(html("templates/cohort-invitation-alert.html").contains("th:href=\"${enlace_panel}\""));
        String notice = html("templates/login-notice.html");
        assertTrue(notice.contains("Iniciaste sesión"));
        assertFalse(notice.toLowerCase().contains("invit"));
    }

    private String html(final String path) throws Exception {
        return new String(new ClassPathResource(path).getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    }

    private ReloadableResourceBundleMessageSource messages() {
        ReloadableResourceBundleMessageSource messages = new ReloadableResourceBundleMessageSource();
        messages.setBasename("classpath:messages");
        messages.setDefaultEncoding("UTF-8");
        return messages;
    }

    @Test
    void catalogAcceptsWhitelistRegistrationInvitationTemplate() throws Exception {
        ReloadableResourceBundleMessageSource messages = messages();
        TemplateCatalog catalog = new TemplateCatalog(new MailingProperties(
                "smtp", "no-reply@tup.local", 30, null, null, Map.of(
                "EMAIL_WHITELIST_REGISTRATION_INVITATION", definition(
                        "whitelist-registration-invitation.html",
                        "email.wl.registration.invitation.subject",
                        List.of("enlace"),
                        RetryPolicyClass.STANDARD)
        )), messages);

        catalog.afterPropertiesSet();

        assertTrue(catalog.resolve("EMAIL_WHITELIST_REGISTRATION_INVITATION").isPresent());
        String html = html("templates/whitelist-registration-invitation.html");
        assertTrue(html.contains("registrarte en la plataforma"), "template must contain registration text");
        assertTrue(html.contains("th:href=\"${enlace}\""), "template must render enlace as link");
    }

    private TemplateDefinition definition(final String file, final String subjectKey, final List<String> variables,
                                          final RetryPolicyClass policy) {
        return new TemplateDefinition(file, subjectKey, variables, policy);
    }
}
