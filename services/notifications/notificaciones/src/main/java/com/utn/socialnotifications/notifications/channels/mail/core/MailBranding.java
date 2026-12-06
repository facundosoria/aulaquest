package com.utn.socialnotifications.notifications.channels.mail.core;

import com.utn.socialnotifications.notifications.channels.mail.dto.MailRequestedPayload.OrganizationBranding;
import java.net.URI;
import java.util.Locale;
import java.util.regex.Pattern;

/** Optional organization branding carried with a transactional mail request. */
record MailBranding(String displayName, String logoUrl, String primaryColor, String fromAddress,
                    String fromDisplayName) {

    /** Neutral header color of a mail without organization branding; it carries no organization identity. */
    private static final String NEUTRAL_COLOR = "#1a1a1a";
    private static final Pattern COLOR = Pattern.compile("#[0-9A-Fa-f]{6}");
    private static final Pattern DOMAIN = Pattern.compile(
            "(?i)^(?=.{1,253}$)(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)*[a-z0-9]"
                    + "(?:[a-z0-9-]{0,61}[a-z0-9])?$");

    /**
     * Resolves optional organization values. A mail without usable organization branding is neutral:
     * no name, no logo and the platform sender; it never borrows the identity of any organization.
     *
     * @param organization optional organization branding on the mail request.
     * @return organization branding, or the neutral branding when the organization has none.
     */
    static MailBranding from(final OrganizationBranding organization) {
        if (organization == null) {
            return neutral();
        }
        String displayName = safeText(organization.displayName(), 120);
        if (displayName == null) {
            return neutral();
        }
        String logoUrl = safeLogoUrl(organization.logoUrl());
        String primaryColor = safeColor(organization.primaryColor());
        String domain = safeDomain(organization.emailDomain());
        String fromAddress = domain == null ? null : "no-reply@" + domain;
        return new MailBranding(displayName, logoUrl, primaryColor, fromAddress, displayName);
    }

    /**
     * Returns whether the branding came from the organization rather than the platform default.
     *
     * @return true when an organization supplied its display name.
     */
    boolean fromOrganization() {
        return fromDisplayName != null;
    }

    private static MailBranding neutral() {
        return new MailBranding(null, null, NEUTRAL_COLOR, null, null);
    }

    private static String safeText(final Object value, final int maxLength) {
        if (!(value instanceof String text)) {
            return null;
        }
        String normalized = text.trim();
        if (normalized.isEmpty() || normalized.length() > maxLength || normalized.chars().anyMatch(Character::isISOControl)) {
            return null;
        }
        return normalized;
    }

    private static String safeLogoUrl(final Object value) {
        String candidate = safeText(value, 2048);
        if (candidate == null) {
            return null;
        }
        try {
            URI uri = URI.create(candidate);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && uri.getUserInfo() == null
                    ? candidate : null;
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private static String safeColor(final Object value) {
        String candidate = safeText(value, 7);
        return candidate != null && COLOR.matcher(candidate).matches() ? candidate.toLowerCase(Locale.ROOT) : NEUTRAL_COLOR;
    }

    private static String safeDomain(final Object value) {
        String candidate = safeText(value, 253);
        if (candidate == null) {
            return null;
        }
        String normalized = candidate.toLowerCase(Locale.ROOT);
        return DOMAIN.matcher(normalized).matches() ? normalized : null;
    }
}
