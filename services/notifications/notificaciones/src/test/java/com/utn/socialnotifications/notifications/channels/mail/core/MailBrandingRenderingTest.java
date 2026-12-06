package com.utn.socialnotifications.notifications.channels.mail.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.notifications.channels.mail.catalog.RetryPolicyClass;
import com.utn.socialnotifications.notifications.channels.mail.catalog.TemplateDefinition;
import com.utn.socialnotifications.notifications.channels.mail.dto.MailRequestedPayload.OrganizationBranding;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

class MailBrandingRenderingTest {

    /** The three squares the header shows when no organization sent its branding. */
    private static final String NEUTRAL_MARK = "&#9632; &#9632; &#9632;";

    private static final TemplateDefinition RESET_PASSWORD = new TemplateDefinition(
            "reset-password.html", "email.reset.subject", List.of("firstNames", "enlace"),
            RetryPolicyClass.STANDARD);

    @Test
    void rendersNeutralBrandingWhenOrganizationDataIsUnavailable() {
        MailComposition rendered = renderer().render("person@example.test", RESET_PASSWORD,
                Map.of("firstNames", "Ana", "enlace", "https://example.test/reset"));

        assertFalse(rendered.html().contains("Plataforma Gamificada TUP"));
        assertTrue(rendered.html().contains("background-color:#1a1a1a"));
        // Without an organization the header shows the three squares and no logo.
        assertTrue(rendered.html().contains(NEUTRAL_MARK), rendered.html());
        assertOnlyEmbeddedImages(rendered.html());
        assertEquals("Recuperación de contraseña", rendered.subject());
        assertNull(rendered.fromAddress());
        assertNull(rendered.fromDisplayName());
    }

    @Test
    void rendersOrganizationBrandAndConfiguredDomainSender() {
        OrganizationBranding organization = new OrganizationBranding("Universidad de Buenos Aires",
                "https://uba.example.test/brand/logo.svg", "#004b8d", "uba.example.test");
        MailComposition rendered = renderer().render("uba@example.test", RESET_PASSWORD,
                Map.of("firstNames", "Ana", "enlace", "https://example.test/reset"), organization);

        // The header names the organization as text: Brevo rewrites a remote logo into a copy that
        // does not load, so the logo URL is never put in the mail.
        assertTrue(rendered.html().contains(">Universidad de Buenos Aires</span>"), rendered.html());
        assertFalse(rendered.html().contains("https://uba.example.test/brand/logo.svg"));
        assertFalse(rendered.html().contains(NEUTRAL_MARK));
        assertOnlyEmbeddedImages(rendered.html());
        assertTrue(rendered.html().contains("background-color:#004b8d"));
        assertFalse(rendered.html().contains("Plataforma Gamificada TUP"));
        assertEquals("no-reply@uba.example.test", rendered.fromAddress());
        assertEquals("Universidad de Buenos Aires", rendered.fromDisplayName());
    }

    @Test
    void remainsNeutralWhenOrganizationDataIsUnavailable() {
        MailComposition rendered = renderer().render("person@example.test", RESET_PASSWORD,
                Map.of("firstNames", "Ana", "enlace", "https://example.test/reset"));

        assertFalse(rendered.html().contains("Plataforma Gamificada TUP"));
        assertNull(rendered.fromAddress());
        assertNull(rendered.fromDisplayName());
    }

    @Test
    void usesAvailableOrganizationBranding() {
        OrganizationBranding organization = new OrganizationBranding("Otra organización", null, null, "other.test");
        MailComposition rendered = renderer().render("other@example.test", RESET_PASSWORD,
                Map.of("firstNames", "Ana", "enlace", "https://example.test/reset"), organization);

        assertFalse(rendered.html().contains("Plataforma Gamificada TUP"));
        assertTrue(rendered.html().contains("Otra organización"));
        assertEquals("no-reply@other.test", rendered.fromAddress());
    }

    /** Only images that travel inside the mail (cid:), such as the mascot, may appear. */
    private static void assertOnlyEmbeddedImages(final String html) {
        Matcher images = Pattern.compile("<img\\b[^>]*\\bsrc=\"([^\"]*)\"").matcher(html);
        while (images.find()) {
            assertTrue(images.group(1).startsWith("cid:"), "remote image in mail: " + images.group(1));
        }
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
