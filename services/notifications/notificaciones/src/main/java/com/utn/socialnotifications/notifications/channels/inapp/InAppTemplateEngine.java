package com.utn.socialnotifications.notifications.channels.inapp;

import java.util.Map;
import java.util.function.Function;
import org.springframework.stereotype.Component;

/**
 * Resolves in-app notification templates by event type.
 * <p>
 * Each registered event type maps to a resolver function that interpolates
 * the provided variables and produces the final {@link InAppTemplate}.
 * Unregistered event types fail explicitly via {@link UnknownEventTypeException}.
 * </p>
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class InAppTemplateEngine {

    /** Variable key for the formatted change date. */
    static final String VAR_DATE = "date";

    /** Variable key for the formatted change time. */
    static final String VAR_TIME = "time";

    /** Target URL for the guided tour. */
    private static final String URL_TOUR = "/tour";

    /** Target URL for the profile section. */
    private static final String URL_PROFILE = "/perfil";

    /** Registry mapping event types to their resolver functions. */
    private static final Map<String, Function<Map<String, String>, InAppTemplate>> REGISTRY =
            Map.of(
                    "PENDING_TOUR", vars -> new InAppTemplate(
                            "Tenés el recorrido guiado pendiente. "
                                    + "¡Completalo para conocer la plataforma!",
                            URL_TOUR
                    ),
                    "INCOMPLETE_PROFILE", vars -> new InAppTemplate(
                            "Tenés datos pendientes en tu perfil. "
                                    + "Completá tu información para continuar.",
                            URL_PROFILE
                    ),
                    "PASSWORD_CHANGED", vars -> {
                        final String date = vars.getOrDefault(VAR_DATE, "");
                        final String time = vars.getOrDefault(VAR_TIME, "");
                        return new InAppTemplate(
                                "Seguridad: tu contraseña fue modificada el "
                                        + date + " a las " + time + ".",
                                null
                        );
                    }
            );

    /**
     * Resolves an in-app template for the given event type.
     *
     * @param eventType the event type string (e.g. "PASSWORD_CHANGED").
     * @param variables map of variable names to values for interpolation.
     * @return resolved {@link InAppTemplate} with message and optional target URL.
     * @throws UnknownEventTypeException if no template is registered for the event type.
     */
    public InAppTemplate resolve(final String eventType, final Map<String, String> variables) {
        if (eventType == null) {
            throw new UnknownEventTypeException("null");
        }
        final String normalizedType = eventType.replace('-', '_');
        final Function<Map<String, String>, InAppTemplate> resolver = REGISTRY.get(normalizedType);
        if (resolver == null) {
            throw new UnknownEventTypeException(eventType);
        }
        return resolver.apply(variables != null ? variables : Map.of());
    }
}
