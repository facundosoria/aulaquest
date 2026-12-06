package com.utn.socialnotifications.notifications.preference.model;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Standard categories and canonical aliases for notification preferences (HU-19).
 */
public final class NotificationPreferenceCategory {

    /** The Messages category. */
    public static final String MENSAJES = "MENSAJES";

    /** The Challenges category. */
    public static final String DESAFIOS = "DESAFIOS";

    /** The Grades/Courses category. */
    public static final String NOTAS = "NOTAS";

    /** The Marketplace/Auctions category. */
    public static final String SUBASTAS = "SUBASTAS";

    /** The System and governance category. */
    public static final String SISTEMA = "SISTEMA";

    /** The Community category: questions, answers, comments and moderation (#379). */
    public static final String COMUNIDAD = "COMUNIDAD";

    /** Immutable set of the 6 standard categories. */
    public static final Set<String> ALL = Set.of(MENSAJES, DESAFIOS, NOTAS, SUBASTAS, SISTEMA, COMUNIDAD);

    /** Canonical mapping from Spanish and English aliases to standard codes. */
    private static final Map<String, String> ALIASES;

    static {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("MENSAJES", MENSAJES);
        map.put("CHAT", MENSAJES);
        map.put("MESSAGES", MENSAJES);

        map.put("DESAFIOS", DESAFIOS);
        map.put("CHALLENGES", DESAFIOS);

        map.put("NOTAS", NOTAS);
        map.put("COURSES", NOTAS);
        map.put("GRADES", NOTAS);
        map.put("NOTES", NOTAS);

        map.put("SUBASTAS", SUBASTAS);
        map.put("MARKET", SUBASTAS);
        map.put("AUCTIONS", SUBASTAS);

        map.put("SISTEMA", SISTEMA);
        map.put("SYSTEM", SISTEMA);
        map.put("ACCOUNT", SISTEMA);
        map.put("OTHER", SISTEMA);
        map.put("BIENESTAR", SISTEMA);

        map.put("COMUNIDAD", COMUNIDAD);
        map.put("COMMUNITY", COMUNIDAD);

        map.put("ALERTS", "ALERTS");
        map.put("ALERTAS", "ALERTS");

        ALIASES = Collections.unmodifiableMap(map);
    }

    /** Event types that always reach the in-app bell, even if Sistema is off. */
    private static final Set<String> SECURITY_TYPES = Set.of(
            "PASSWORD_CHANGED", "NEW_DEVICE_LOGIN", "NEW_DEVICE", "DEVICE_LOGIN");

    private NotificationPreferenceCategory() {
        // Utility class.
    }

    /**
     * Resolves any known category name or alias to the canonical HU-19 category.
     *
     * @param raw category code or alias.
     * @return canonical category code, or {@code null} if not recognized.
     */
    public static String toStandardCategory(final String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return ALIASES.get(raw.trim().toUpperCase(Locale.ROOT));
    }

    /**
     * Checks whether the given string is a valid standard category or alias.
     *
     * @param raw category string.
     * @return true if valid.
     */
    public static boolean isValid(final String raw) {
        return toStandardCategory(raw) != null;
    }

    /**
     * Maps a catalog code (CHAT, COURSES, ...) to the PAL name the frontend uses.
     *
     * @param catalogCode catalog or alias.
     * @return PAL category, or {@link #SISTEMA} when unknown.
     */
    public static String toPalCategory(final String catalogCode) {
        String mapped = toStandardCategory(catalogCode);
        return mapped != null ? mapped : SISTEMA;
    }

    /**
     * Catalog codes that belong to a PAL category or alias, for the bell filter.
     *
     * @param raw PAL name, catalog code or alias.
     * @return catalog codes stored on notification types.
     */
    public static Set<String> catalogCodesOf(final String raw) {
        String standard = toStandardCategory(raw);
        if (standard == null) {
            return Set.of();
        }
        return switch (standard) {
            case MENSAJES -> Set.of("CHAT");
            case DESAFIOS -> Set.of("CHALLENGES");
            case NOTAS -> Set.of("COURSES");
            case SUBASTAS -> Set.of("MARKET");
            case SISTEMA -> Set.of("SYSTEM", "ACCOUNT", "OTHER", "BIENESTAR");
            case COMUNIDAD -> Set.of("COMMUNITY");
            case "ALERTS", "ALERTAS" -> Set.of("ALERTS");
            default -> Set.of();
        };
    }

    /**
     * Security events that cannot be silenced on the in-app bell.
     *
     * @param eventType stored event type.
     * @return true when it must always be delivered in-app.
     */
    public static boolean isSecurityEvent(final String eventType) {
        if (eventType == null || eventType.isBlank()) {
            return false;
        }
        return SECURITY_TYPES.contains(eventType.trim().toUpperCase(Locale.ROOT));
    }
}
