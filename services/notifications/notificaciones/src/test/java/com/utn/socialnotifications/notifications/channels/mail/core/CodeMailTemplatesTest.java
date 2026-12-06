package com.utn.socialnotifications.notifications.channels.mail.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.notifications.channels.mail.catalog.RetryPolicyClass;
import com.utn.socialnotifications.notifications.channels.mail.catalog.TemplateDefinition;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

class CodeMailTemplatesTest {

    private static final TemplateDefinition CODE_2FA = new TemplateDefinition(
            "code-2fa.html", "email.2fa.subject", List.of("firstNames", "code"), RetryPolicyClass.SHORT);
    private static final TemplateDefinition SECONDARY_CODE = new TemplateDefinition(
            "secondary-email-change-code.html", "email.secondary.change.code.subject",
            List.of("firstNames", "code", "correo"), RetryPolicyClass.SHORT, "robot-thinking");
    private static final TemplateDefinition GOOGLE_CODE = new TemplateDefinition(
            "google-link-code.html", "email.google.link.code.subject",
            List.of("firstNames", "code", "correo"), RetryPolicyClass.SHORT, "robot-mail");
    private static final Map<String, Object> VARIABLES =
            Map.of("firstNames", "Ana", "code", "482913", "correo", "usuario112@example.com");

    static Stream<Arguments> codeTemplates() {
        return Stream.of(
                Arguments.of(CODE_2FA, "Tu código de acceso", "terminar de iniciar sesión"),
                Arguments.of(SECONDARY_CODE, "Código para agregar tu correo de respaldo", "correo de respaldo"),
                Arguments.of(GOOGLE_CODE, "Código para vincular tu cuenta de Google", "cuenta de Google"));
    }

    @ParameterizedTest
    @MethodSource("codeTemplates")
    void rendersRetroCodeMailInsideASingleDocument(final TemplateDefinition definition, final String subject,
                                                   final String purpose) {
        MailComposition rendered = renderer().render("ana@example.test", definition, VARIABLES);
        String html = rendered.html();

        assertEquals(subject, rendered.subject());
        assertEquals(1, occurrences(html, "<html"));
        assertEquals(1, occurrences(html, "<body"));
        assertTrue(html.contains("src=\"cid:" + definition.mascot() + "\""));
        assertFalse(html.contains("Plataforma Gamificada TUP"));
        assertTrue(html.contains("¡Hola, <strong>Ana</strong>!"));
        assertTrue(html.contains(purpose));
        assertTrue(html.contains(">482913</td>"));
        assertTrue(html.contains("¿No fuiste vos?"));
    }

    @Test
    void securityNoteExplainsWhatIgnoringTheMailMeans() {
        String google = renderer().render("ana@example.test", GOOGLE_CODE, VARIABLES).html();

        assertTrue(google.contains("no se va a vincular ninguna cuenta"));
    }

    private static int occurrences(final String text, final String token) {
        return text.split(token, -1).length - 1;
    }

    private static TemplateRenderer renderer() {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setTemplateMode(TemplateMode.HTML);
        resolver.setCharacterEncoding("UTF-8");
        resolver.setCacheable(false);
        SpringTemplateEngine engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);

        ResourceBundleMessageSource messages = new ResourceBundleMessageSource();
        messages.setBasenames("messages");
        messages.setDefaultEncoding("UTF-8");
        return new TemplateRenderer(engine, messages);
    }
}
