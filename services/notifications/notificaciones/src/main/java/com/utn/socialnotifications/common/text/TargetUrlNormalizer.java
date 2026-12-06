package com.utn.socialnotifications.common.text;

import com.utn.socialnotifications.notifications.model.UserNotification;
import java.net.URI;
import java.net.URISyntaxException;

/**
 * Accepts only deep links the bell can put in an {@code href}: a relative path or an http(s) URL.
 *
 * <p>Anything else — {@code javascript:}, {@code data:}, {@code vbscript:}, a protocol-relative
 * {@code //host}, a leading space, a control character or markup — becomes {@code null}. A value
 * that passes is returned unchanged, so {@code ?} and {@code &} are not HTML-escaped.
 */
public final class TargetUrlNormalizer {

    /** Scheme accepted for an absolute link. Compared exactly, so {@code HTTP} is rejected. */
    private static final String HTTP = "http";

    /** Scheme accepted for an absolute link. Compared exactly, so {@code HTTPS} is rejected. */
    private static final String HTTPS = "https";

    private TargetUrlNormalizer() {
        // Utility class.
    }

    /**
     * Normalizes a stored or incoming target URL.
     *
     * @param raw candidate link; may be {@code null}.
     * @return the same string when it is a safe link that fits the column;
     *         null when it is missing, blank, unsafe or too long.
     */
    public static String normalize(final String raw) {
        if (raw == null || raw.isBlank() || hasControlCharacter(raw)) {
            return null;
        }
        String accepted = raw.charAt(0) == '/' ? relativePath(raw) : absoluteHttpUrl(raw);
        if (accepted != null && accepted.length() > UserNotification.TARGET_URL_LENGTH) {
            return null;
        }
        return accepted;
    }

    /**
     * Accepts a path that starts with a single slash and contains no markup.
     *
     * @param raw candidate path, already known to start with {@code /}.
     * @return {@code raw} when it is a same-origin path; {@code null} otherwise.
     */
    private static String relativePath(final String raw) {
        if (raw.startsWith("//") || raw.startsWith("/\\") || raw.indexOf('<') >= 0 || raw.indexOf('>') >= 0) {
            return null;
        }
        return raw;
    }

    /**
     * Accepts an absolute URL whose scheme is exactly {@code http} or {@code https} and that has a host.
     *
     * @param raw candidate URL.
     * @return {@code raw} when it parses as a well-formed http(s) URL; {@code null} otherwise.
     */
    private static String absoluteHttpUrl(final String raw) {
        URI uri;
        try {
            uri = new URI(raw);
        } catch (URISyntaxException ex) {
            return null;
        }
        String scheme = uri.getScheme();
        if (!HTTP.equals(scheme) && !HTTPS.equals(scheme)) {
            return null;
        }
        if (uri.getHost() == null || uri.getHost().isBlank()) {
            return null;
        }
        return raw;
    }

    /**
     * Detects ASCII control characters, including those hidden before a scheme.
     *
     * @param raw candidate link.
     * @return {@code true} when {@code raw} contains a control character.
     */
    private static boolean hasControlCharacter(final String raw) {
        for (int i = 0; i < raw.length(); i++) {
            if (Character.isISOControl(raw.charAt(i))) {
                return true;
            }
        }
        return false;
    }
}
