package com.utn.socialnotifications.notifications.channels.mail.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.notifications.channels.mail.catalog.RetryPolicyClass;
import com.utn.socialnotifications.notifications.channels.mail.catalog.TemplateDefinition;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.context.MessageSource;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

class TemplateRendererTest {

    private final TemplateEngine engine = mock(TemplateEngine.class);
    private final MessageSource messages = mock(MessageSource.class);
    private final TemplateRenderer renderer = new TemplateRenderer(engine, messages);

    private final TemplateDefinition definition =
            new TemplateDefinition("code-2fa.html", "email.2fa.subject", List.of("firstNames"),
                    RetryPolicyClass.SHORT);

    @Test
    void rendersBodyLayoutAndSubject() {
        when(engine.process(eq("code-2fa.html"), any(Context.class))).thenReturn("<p>BODY</p>");
        when(engine.process(eq("layout-base"), any(Context.class))).thenReturn("<html><body>BODY</body></html>");
        when(messages.getMessage("email.2fa.subject", null, Locale.forLanguageTag("es-AR"))).thenReturn("Subject");

        MailComposition composition = renderer.render("a@b.com", definition, Map.of("firstNames", "Ana"));

        assertEquals("a@b.com", composition.to());
        assertEquals("Subject", composition.subject());
        assertEquals("<html><body>BODY</body></html>", composition.html());
        verify(engine).process(eq("code-2fa.html"), any(Context.class));
        verify(engine).process(eq("layout-base"), any(Context.class));
    }

    @Test
    void wrapsRuntimeFailuresIntoTemplateRenderException() {
        when(engine.process(eq("code-2fa.html"), any(Context.class))).thenThrow(new RuntimeException("template broken"));

        assertThrows(TemplateRenderException.class, () -> renderer.render("a@b.com", definition, Map.of()));
    }

    @Test
    void resolvesSubjectInEnglishAndPortugueseWhenLocaleVariableIsProvided() {
        when(engine.process(eq("code-2fa.html"), any(Context.class))).thenReturn("<p>BODY</p>");
        when(engine.process(eq("layout-base"), any(Context.class))).thenReturn("<html><body>BODY</body></html>");
        when(messages.getMessage("email.2fa.subject", null, Locale.forLanguageTag("en"))).thenReturn("English Subject");
        when(messages.getMessage("email.2fa.subject", null, Locale.forLanguageTag("pt"))).thenReturn("Portuguese Subject");

        MailComposition enComposition = renderer.render("a@b.com", definition, Map.of("firstNames", "Ana", "locale", "en"));
        MailComposition ptComposition = renderer.render("a@b.com", definition, Map.of("firstNames", "Ana", "locale", "pt"));

        assertEquals("English Subject", enComposition.subject());
        assertEquals("Portuguese Subject", ptComposition.subject());
    }
}