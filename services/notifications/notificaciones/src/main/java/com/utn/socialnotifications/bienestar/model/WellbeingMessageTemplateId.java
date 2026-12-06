package com.utn.socialnotifications.bienestar.model;

import java.io.Serializable;
import java.util.Objects;

/**
 * Composite key of a profile message template: one row per key and variant.
 */
@SuppressWarnings("PMD.CommentSize")
public final class WellbeingMessageTemplateId implements Serializable {

    /** Serialization version. */
    private static final long serialVersionUID = 1L;

    /** Template key, shaped as {@code <ESTADO>.<COMPONENTE>} or {@code <ESTADO>.GENERAL}. */
    private String templateKey;

    /** Variant number, starting at one. */
    private Integer variant;

    /**
     * Required by JPA.
     */
    public WellbeingMessageTemplateId() {
        // Required by JPA.
    }

    /**
     * Creates the key.
     *
     * @param messageTemplateKey template key.
     * @param messageVariant variant number.
     */
    public WellbeingMessageTemplateId(final String messageTemplateKey, final Integer messageVariant) {
        this.templateKey = messageTemplateKey;
        this.variant = messageVariant;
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

    @Override
    public boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof WellbeingMessageTemplateId that)) {
            return false;
        }
        return Objects.equals(templateKey, that.templateKey) && Objects.equals(variant, that.variant);
    }

    @Override
    public int hashCode() {
        return Objects.hash(templateKey, variant);
    }
}
