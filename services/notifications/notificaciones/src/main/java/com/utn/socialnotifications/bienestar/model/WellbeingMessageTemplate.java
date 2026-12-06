package com.utn.socialnotifications.bienestar.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.util.Objects;

/**
 * Variant of a profile message, keyed by state and component.
 *
 * <p>The body is Spanish copy with the {@code {curso}}, {@code {n}}, {@code {x}} and {@code {y}}
 * placeholders. The {@code requires} JSON array lists the availability conditions a variant needs
 * (for example {@code ["promocion_aplica"]}); a variant whose conditions do not hold is never
 * shown.</p>
 */
@Entity
@Table(name = "wellbeing_message_templates")
@IdClass(WellbeingMessageTemplateId.class)
@SuppressWarnings("PMD.CommentSize")
public class WellbeingMessageTemplate {

    /** Length of the template key column. */
    private static final int TEMPLATE_KEY_LENGTH = 60;

    /** Length of the action key column. */
    private static final int ACTION_TYPE_LENGTH = 40;

    /** Length of the action label column. */
    private static final int ACTION_LABEL_LENGTH = 80;

    /** Length of the title column. */
    private static final int TITLE_LENGTH = 120;

    /** Template key, shaped as {@code <ESTADO>.<COMPONENTE>} or {@code <ESTADO>.GENERAL}. */
    @Id
    @Column(name = "template_key", nullable = false, updatable = false, length = TEMPLATE_KEY_LENGTH)
    private String templateKey;

    /** Variant number, starting at one. */
    @Id
    @Column(name = "variant", nullable = false, updatable = false)
    private Integer variant;

    /** Short title shown above the message copy; null when the copy has none. */
    @Column(name = "title", length = TITLE_LENGTH)
    private String title;

    /** Message copy with placeholders. */
    @Column(name = "body", nullable = false, columnDefinition = "TEXT")
    private String body;

    /** JSON array of availability conditions. */
    @Column(name = "requires", nullable = false, columnDefinition = "TEXT")
    private String requires;

    /** False hides the variant without deleting it. */
    @Column(name = "active", nullable = false)
    private boolean active;

    /** Action key of a suggestion; null on a praise. */
    @Column(name = "action_type", length = ACTION_TYPE_LENGTH)
    private String actionType;

    /** Button label of a suggestion; null on a praise. */
    @Column(name = "action_label", length = ACTION_LABEL_LENGTH)
    private String actionLabel;

    /**
     * Required by JPA.
     */
    protected WellbeingMessageTemplate() {
        // Required by JPA.
    }

    /**
     * Creates a template variant.
     *
     * @param key template key.
     * @param number variant number.
     * @param text message copy with placeholders.
     * @param conditions JSON array of availability conditions.
     * @param enabled false hides the variant.
     */
    public WellbeingMessageTemplate(final String key, final Integer number, final String text,
                                    final String conditions, final boolean enabled) {
        this(key, number, text, conditions, enabled, null, null);
    }

    /**
     * Creates a template variant that may offer an action.
     *
     * @param key template key.
     * @param number variant number.
     * @param text message copy with placeholders.
     * @param conditions JSON array of availability conditions.
     * @param enabled false hides the variant.
     * @param action action key; null when the variant has no button.
     * @param label button label; null when the variant has no button.
     */
    public WellbeingMessageTemplate(final String key, final Integer number, final String text,
                                    final String conditions, final boolean enabled,
                                    final String action, final String label) {
        this.templateKey = Objects.requireNonNull(key, "key must not be null");
        this.variant = Objects.requireNonNull(number, "number must not be null");
        this.body = Objects.requireNonNull(text, "text must not be null");
        this.requires = Objects.requireNonNull(conditions, "conditions must not be null");
        this.active = enabled;
        this.actionType = action;
        this.actionLabel = label;
    }

    /**
     * Gets the template key.
     *
     * @return template key.
     */
    public String getTemplateKey() {
        return templateKey;
    }

    /**
     * Gets the variant number.
     *
     * @return variant.
     */
    public Integer getVariant() {
        return variant;
    }

    /**
     * Gets the short title.
     *
     * @return title, or null when the copy has none.
     */
    public String getTitle() {
        return title;
    }

    /**
     * Gets the message copy.
     *
     * @return body with placeholders.
     */
    public String getBody() {
        return body;
    }

    /**
     * Gets the availability conditions.
     *
     * @return JSON array.
     */
    public String getRequires() {
        return requires;
    }

    /**
     * Returns whether the variant is active.
     *
     * @return true when the variant can be shown.
     */
    public boolean isActive() {
        return active;
    }

    /**
     * Gets the action key.
     *
     * @return action key, or null when the variant has no button.
     */
    public String getActionType() {
        return actionType;
    }

    /**
     * Gets the button label.
     *
     * @return label, or null when the variant has no button.
     */
    public String getActionLabel() {
        return actionLabel;
    }
}
