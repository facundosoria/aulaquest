package com.utn.socialnotifications.chat.conversation;

/**
 * Stores {@link ArchiveEffect} by name and reads rows written before the course purge was removed.
 *
 * <p>Those rows hold the retired value {@code PURGE_SOCIAL}, which the schema check still allows.
 * Mapping the entity field as a plain string avoids Hibernate's generated H2 enum check constraint
 * while preserving compatibility with those rows.
 */
@SuppressWarnings("PMD.CommentSize")
public final class ArchiveEffectConverter {

    /** Name of the effect retired together with the course purge. */
    static final String RETIRED_PURGE_SOCIAL = "PURGE_SOCIAL";

    private ArchiveEffectConverter() {
        // Utility class.
    }

    /**
     * Converts the domain value to its persisted name.
     *
     * @param attribute domain value.
     * @return persisted name, or null.
     */
    public static String convertToDatabaseColumn(final ArchiveEffect attribute) {
        return attribute == null ? null : attribute.name();
    }

    /**
     * Converts a persisted name, including the retired compatibility value.
     *
     * @param dbData persisted name.
     * @return domain value, or null.
     */
    public static ArchiveEffect convertToEntityAttribute(final String dbData) {
        if (dbData == null) {
            return null;
        }
        if (RETIRED_PURGE_SOCIAL.equals(dbData)) {
            return ArchiveEffect.RETAIN_UNDER_REGIME;
        }
        return ArchiveEffect.valueOf(dbData);
    }
}
