package com.utn.socialnotifications.notifications.templates.dto;

/**
 * Field length limits shared by the admin API request payloads (BR-03). Kept as named
 * constants so the {@code @Size} constraints stay in sync with the domain rules.
 */
@SuppressWarnings("PMD.CommentSize")
public final class TemplateFieldLimits {

    /** Maximum length of the template identifier and event type. */
    public static final int IDENTIFIER_MAX = 100;

    /** Maximum length of the title template (BR-03). */
    public static final int TITLE_MAX = 120;

    /** Maximum length of the body template (BR-03). */
    public static final int BODY_MAX = 500;

    private TemplateFieldLimits() {
    }
}
