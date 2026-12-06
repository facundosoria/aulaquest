package ar.edu.utn.frc.tup.p4.community.shared.exceptions;

import java.time.Instant;
import org.springframework.http.HttpStatus;

/**
 * Writes the problem document of failures that happen before Spring MVC (the
 * security filter chain), where {@link GlobalExceptionHandler} never runs. It
 * carries the same members as the handler's responses, so the front reads one
 * contract whatever layer answered.
 */
@SuppressWarnings("PMD.CommentSize")
public final class ProblemJson {

    private ProblemJson() {
    }

    /**
     * Builds the JSON body of a problem document.
     *
     * @param slug     slug of the error type (see {@link ErrorTypes})
     * @param code     stable code the front translates by
     * @param status   HTTP status of the response
     * @param title    short human title
     * @param detail   client-safe description
     * @param instance request path, without query string
     * @return the JSON text, with an empty {@code params} and an empty {@code errors}
     */
    public static String body(final String slug, final ErrorCode code, final HttpStatus status,
            final String title, final String detail, final String instance) {
        return "{" + String.join(",",
                member("type", ErrorTypes.uri(slug)),
                member("title", title),
                "\"status\":" + status.value(),
                member("detail", detail),
                member("instance", instance),
                member("code", code.name()),
                "\"params\":{}",
                "\"errors\":[]",
                member("timestamp", Instant.now().toString())) + "}";
    }

    private static String member(final String name, final String value) {
        return "\"" + name + "\":\"" + escape(value) + "\"";
    }

    private static String escape(final String value) {
        final StringBuilder out = new StringBuilder(value.length());
        for (final char c : value.toCharArray()) {
            switch (c) {
                case '\\' -> out.append("\\\\");
                case '"' -> out.append("\\\"");
                default -> {
                    if (Character.isISOControl(c)) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.toString();
    }
}
