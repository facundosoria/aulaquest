package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.Set;

/**
 * Settings of the consent texts (assessment/consent/{version}.{locale}.md).
 * @param currentVersion the version the app must show
 * @param locale the language of the texts
 * @param acceptedVersions older versions that are still accepted
 * @param maxFutureSkew how far ahead of the server an acceptance time may be
 */
@ConfigurationProperties(prefix = "app.assessment.consent")
public record ConsentProperties(
        @DefaultValue("7") String currentVersion,
        @DefaultValue("es") String locale,
        @DefaultValue({"2", "3", "4", "5", "6"}) Set<String> acceptedVersions,
        @DefaultValue("PT2M") Duration maxFutureSkew) {

    /** Characters allowed in a version or locale, which end up in a file name. */
    private static final String SAFE_NAME = "[A-Za-z0-9._-]+";

    /** Validates the settings at startup. */
    public ConsentProperties {
        requireName(currentVersion, "app.assessment.consent.current-version");
        requireName(locale, "app.assessment.consent.locale");
        acceptedVersions.forEach(version -> requireName(version, "app.assessment.consent.accepted-versions"));
        acceptedVersions = Set.copyOf(acceptedVersions);
        if (maxFutureSkew == null || maxFutureSkew.isNegative()) {
            throw new IllegalArgumentException("app.assessment.consent.max-future-skew cannot be negative");
        }
    }

    private static void requireName(String value, String property) {
        if (value == null || !value.matches(SAFE_NAME)) {
            throw new IllegalArgumentException(property + " must be a plain name, such as 1 or es");
        }
    }
}
