package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.configs.T01ClientProperties;
import lombok.extern.slf4j.Slf4j;

import java.net.URI;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/** Validates Tema 01 logo URLs against Gateway origin and users path. */
@Slf4j
final class T01LogoUriValidator {

    /** HTTPS URI scheme. */
    private static final String HTTPS_SCHEME = "https";

    /** HTTP URI scheme. */
    private static final String HTTP_SCHEME = "http";

    /** Default port for HTTP. */
    private static final int HTTP_DEFAULT_PORT = 80;

    /** Default port for HTTPS. */
    private static final int HTTPS_DEFAULT_PORT = 443;

    /** Scheme-relative prefix rejected as external redirect risk. */
    private static final String DOUBLE_SLASH = "//";

    /** Leading slash for normalized paths. */
    private static final String SLASH = "/";

    /** Public prefix permitted for unauthenticated T01 logo downloads. */
    private static final String PUBLIC_PREFIX = "/public/";

    /** Authenticated organization route prefix under {@code /api/users}. */
    private static final String ORGANIZATIONS_PREFIX = "/organizations/";

    /** Exact trailing logo endpoint suffix on an organization route. */
    private static final String LOGO_SEGMENT = "/logo";

    /** Extended logo endpoint path prefix on an organization route. */
    private static final String LOGO_PREFIX = "/logo/";

    /** Characters disallowed in logo URLs. */
    private static final Pattern FORBIDDEN_CHARS =
            Pattern.compile("[\\\\{}\\s\\p{Cntrl}]");

    private T01LogoUriValidator() {
        // Static helpers only.
    }

    // Extracts a safe relative URI under usersBasePath, or null.
    static String toValidatedRelativeUri(
            final String rawUrl,
            final String usersBasePath,
            final T01ClientProperties gateway,
            final UUID organizationId) {
        if (rawUrl == null || rawUrl.isBlank()
                || FORBIDDEN_CHARS.matcher(rawUrl).find()) {
            return null;
        }
        final URI parsed = parseUri(rawUrl);
        if (parsed == null || hasRejectedAuthorityOrScheme(parsed, rawUrl, gateway)) {
            log.warn("Rejected unsafe logo URL for org {}", organizationId);
            return null;
        }
        return extractRelativePath(parsed, normalizeBasePath(usersBasePath));
    }

    private static URI parseUri(final String rawUrl) {
        try {
            final URI uri = URI.create(rawUrl);
            return uri.getRawUserInfo() == null && uri.getRawFragment() == null
                    ? uri : null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static boolean hasRejectedAuthorityOrScheme(
            final URI parsed, final String rawUrl, final T01ClientProperties gateway) {
        if (!parsed.isAbsolute()) {
            return rawUrl.startsWith(DOUBLE_SLASH) || parsed.getRawAuthority() != null;
        }
        return !matchesGatewayOrigin(parsed, gateway);
    }

    private static boolean matchesGatewayOrigin(
            final URI parsed, final T01ClientProperties gateway) {
        if (gateway == null || gateway.getBaseUrl() == null
                || gateway.getBaseUrl().isBlank()) {
            return false;
        }
        final URI gatewayUri = URI.create(gateway.getBaseUrl().trim());
        final String scheme = parsed.getScheme();
        final String gatewayScheme = gatewayUri.getScheme();
        if (scheme == null || !scheme.equalsIgnoreCase(gatewayScheme)) {
            return false;
        }
        final String lower = scheme.toLowerCase(Locale.ROOT);
        final boolean allowedScheme = HTTP_SCHEME.equals(lower)
                || HTTPS_SCHEME.equals(lower);
        final boolean sameHost = parsed.getHost() != null
                && parsed.getHost().equalsIgnoreCase(gatewayUri.getHost());
        return allowedScheme && sameHost
                && effectivePort(parsed) == effectivePort(gatewayUri);
    }

    private static String extractRelativePath(
            final URI parsed, final String basePath) {
        final String rawPath = parsed.getRawPath();
        final String decodedPath = parsed.getPath();
        final String requiredPrefix = basePath + SLASH;
        if (rawPath == null || decodedPath == null
                || !rawPath.startsWith(requiredPrefix)
                || !decodedPath.startsWith(requiredPrefix)
                || containsTraversal(rawPath) || containsTraversal(decodedPath)) {
            return null;
        }
        final String rawRelative = rawPath.substring(basePath.length());
        final String decodedRelative = decodedPath.substring(basePath.length());
        if (!isAllowedLogoRelativePath(rawRelative)
                || !isAllowedLogoRelativePath(decodedRelative)) {
            return null;
        }
        return parsed.getRawQuery() != null
                ? rawRelative + "?" + parsed.getRawQuery() : rawRelative;
    }

    private static boolean isAllowedLogoRelativePath(final String relativePath) {
        if (relativePath.contains(DOUBLE_SLASH) || relativePath.indexOf(';') >= 0) {
            return false;
        }
        if (relativePath.startsWith(PUBLIC_PREFIX)) {
            return relativePath.length() > PUBLIC_PREFIX.length();
        }
        if (!relativePath.startsWith(ORGANIZATIONS_PREFIX)) {
            return false;
        }
        final String afterOrganization = relativePath.substring(
                ORGANIZATIONS_PREFIX.length());
        final int slashIndex = afterOrganization.indexOf('/');
        if (slashIndex <= 0) {
            return false;
        }
        final String afterId = afterOrganization.substring(slashIndex);
        return LOGO_SEGMENT.equals(afterId)
                || afterId.startsWith(LOGO_PREFIX);
    }

    private static boolean containsTraversal(final String path) {
        final String lower = path.toLowerCase(Locale.ROOT);
        return lower.contains("..") || lower.contains("%2e");
    }

    private static int effectivePort(final URI uri) {
        if (uri.getPort() > 0) {
            return uri.getPort();
        }
        final String scheme = uri.getScheme() == null
                ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        return HTTPS_SCHEME.equals(scheme) ? HTTPS_DEFAULT_PORT : HTTP_DEFAULT_PORT;
    }

    private static String normalizeBasePath(final String basePath) {
        if (basePath == null || basePath.isBlank()) {
            return "";
        }
        final String trimmed = basePath.trim();
        final String withLeading = trimmed.startsWith(SLASH) ? trimmed : SLASH + trimmed;
        return withLeading.endsWith(SLASH)
                ? withLeading.substring(0, withLeading.length() - 1) : withLeading;
    }
}
