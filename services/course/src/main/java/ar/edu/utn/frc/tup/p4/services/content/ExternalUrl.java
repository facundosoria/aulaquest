package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Validates the URL of a link or an external video. It is shown to students and
 * opened by them, so only plain web addresses are accepted: no other scheme
 * (a {@code javascript:} or {@code data:} URL would run in their browser), no
 * address without a host and no credentials embedded in it.
 */
final class ExternalUrl {

    /** Anything that is not a printable character of a URL. */
    private static final Pattern WHITESPACE_OR_CONTROL = Pattern.compile("[\\s\\p{Cntrl}]");

    private ExternalUrl() {
        // Static helper.
    }

    /**
     * @param raw URL as the client sent it
     * @return the URL without surrounding spaces
     * @throws ResponseStatusException 400 when it is not a valid http or https address
     */
    static String validate(String raw) {
        if (raw == null || raw.isBlank()) {
            throw invalid("The URL must not be blank.");
        }
        String url = raw.trim();
        if (url.length() > CourseContent.MAX_URL_LENGTH) {
            throw invalid("The URL must have at most " + CourseContent.MAX_URL_LENGTH + " characters.");
        }
        if (WHITESPACE_OR_CONTROL.matcher(url).find()) {
            throw invalid("The URL must not contain spaces or control characters.");
        }
        URI uri = parse(url);
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            throw invalid("The URL must start with http:// or https://.");
        }
        if (uri.getHost() == null || uri.getHost().isBlank()) {
            throw invalid("The URL must have a host.");
        }
        if (uri.getUserInfo() != null) {
            throw invalid("The URL must not carry a user or a password.");
        }
        return url;
    }

    private static URI parse(String url) {
        try {
            return new URI(url);
        } catch (URISyntaxException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The URL is not valid.", e);
        }
    }

    private static ResponseStatusException invalid(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
