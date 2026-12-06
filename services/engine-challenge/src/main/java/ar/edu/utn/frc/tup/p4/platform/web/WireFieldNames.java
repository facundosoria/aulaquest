package ar.edu.utn.frc.tup.p4.platform.web;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.lang.reflect.RecordComponent;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Names a failing field the way the client sent it on the wire, so error
 * bodies report wire names (MIGRACION.md 2.6).
 */
final class WireFieldNames {
    /** First property of a binding path such as {@code items[0].name}. */
    private static final Pattern HEAD = Pattern.compile("^[^.\\[]+");
    /** Boundary between a lowercase letter or digit and the next capital. */
    private static final Pattern WORD_BOUNDARY = Pattern.compile("([a-z0-9])([A-Z])");

    private WireFieldNames() {
    }

    /**
     * Wire path of a body property, read from its {@code @JsonProperty}.
     * @param body request body type
     * @param path binding path reported by the validator
     * @return the path with the name Jackson reads for its first property
     */
    static String of(Class<?> body, String path) {
        Matcher head = HEAD.matcher(path);
        if (!head.find()) {
            return snakeCase(path);
        }
        String property = head.group();
        return declared(body, property) + snakeCase(path.substring(property.length()));
    }

    /**
     * Snake_case form of a Java name, for failures outside a request body.
     * @param javaName camelCase name, or null
     * @return snake_case name, or null
     */
    static String snakeCase(String javaName) {
        return javaName == null ? null
                : WORD_BOUNDARY.matcher(javaName).replaceAll("$1_$2").toLowerCase(Locale.ROOT);
    }

    /**
     * Rewrites a message that starts with the Java name of its field.
     * @param message validation message, or null
     * @param field Java name of the failing field, or null
     * @param wireField the same field as it travels on the wire
     * @return the message starting with the wire name
     */
    static String message(String message, String field, String wireField) {
        if (message == null || field == null || !message.startsWith(field + " ")) {
            return message;
        }
        return wireField + message.substring(field.length());
    }

    private static String declared(Class<?> body, String property) {
        if (body.isRecord()) {
            for (RecordComponent component : body.getRecordComponents()) {
                if (component.getName().equals(property)) {
                    return declaredName(
                            property,
                            component.getAccessor().getAnnotation(JsonProperty.class));
                }
            }
            return snakeCase(property);
        }
        try {
            return declaredName(
                    property,
                    body.getDeclaredField(property).getAnnotation(JsonProperty.class));
        } catch (NoSuchFieldException notAField) {
            return snakeCase(property);
        }
    }

    private static String declaredName(String property, JsonProperty annotation) {
        return annotation == null || annotation.value().isEmpty() ? property : annotation.value();
    }
}
