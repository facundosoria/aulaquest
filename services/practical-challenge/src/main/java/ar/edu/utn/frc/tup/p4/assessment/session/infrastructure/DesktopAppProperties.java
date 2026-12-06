package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The image of the desktop assessment app the student starts with {@code docker run}
 * (container mode). The web builds that command with the pairing code, so the image
 * travels with the code: publishing a new image only changes this setting, never the
 * shared web front.
 *
 * <p>The reference must be pinned: {@code <repository>@sha256:<64 hex>} from a registry,
 * or {@code sha256:<64 hex>} for a local image id (demos). A tag is refused, because the
 * student must run exactly the image the course announced. The grammar is the one the
 * desktop's command builder accepts ({@code packages/core/src/run-command.ts}).
 *
 * <p>The optional {@code launchScriptBaseUrl} is the public origin the web shows in the one-line launch
 * commands ({@code irm '...' | iex}, {@code curl ... | sh}). It is configuration, never derived from the
 * request, so a forged {@code Host} header cannot make the backend print a hostile link.
 *
 * @param imageRef the pinned image reference; empty when no image is published yet
 * @param launchScriptBaseUrl absolute {@code https://} origin (optionally with a path prefix, no query,
 *        no fragment) that serves the launch scripts; empty when the one-line commands are not offered
 */
@ConfigurationProperties(prefix = "app.assessment.desktop")
@SuppressWarnings("PMD.CommentSize")
public record DesktopAppProperties(@DefaultValue("") String imageRef,
        @DefaultValue("") String launchScriptBaseUrl) {

    /** A digest or a local image id. */
    private static final String DIGEST = "sha256:[0-9a-f]{64}";

    /** A path component of Docker's reference grammar. */
    private static final String COMPONENT = "[a-z0-9]+(?:(?:\\.|_|__|-+)[a-z0-9]+)*";

    /** {@code <repository>@<digest>} or a bare local image id. */
    private static final Pattern PINNED = Pattern.compile("^(?:(?:" + COMPONENT + "(?::[0-9]{1,5})?/)?"
            + COMPONENT + "(?:/" + COMPONENT + ")*@)?" + DIGEST + "$");

    /** Public base of the launch scripts: https, a host, an optional port and a plain path prefix. */
    private static final Pattern BASE_URL = Pattern.compile(
            "^https://[A-Za-z0-9](?:[A-Za-z0-9.-]{0,251}[A-Za-z0-9])?(?::[0-9]{1,5})?(?:/[A-Za-z0-9._~-]+)*/?$");
    /** Longest accepted base URL. */
    private static final int MAX_BASE_URL_LENGTH = 255;
    /** Longest accepted reference. */
    private static final int MAX_LENGTH = 255 + 1 + 71;

    /** Validates the settings at startup. */
    @ConstructorBinding
    @SuppressWarnings("PMD.UnusedAssignment")
    public DesktopAppProperties {
        imageRef = imageRef == null ? "" : imageRef.trim();
        if (!imageRef.isEmpty() && !isPinnedImageRef(imageRef)) {
            throw new IllegalArgumentException("app.assessment.desktop.image-ref must be pinned by digest "
                    + "(<repository>@sha256:<64 hex>) or be a local image id (sha256:<64 hex>)");
        }
        launchScriptBaseUrl = normalizedBaseUrl(launchScriptBaseUrl);
    }

    /**
     * Creates the settings without launch scripts.
     * @param pinnedImageRef the pinned image reference; empty when no image is published yet
     */
    public DesktopAppProperties(String pinnedImageRef) {
        this(pinnedImageRef, "");
    }

    /**
     * Tells whether a value is an image reference the desktop command builder accepts: pinned by
     * digest, or a bare local image id. Everything else (tags, uppercase, shell characters) is refused.
     * @param candidate the value to check, possibly null
     * @return true when it can be put in a {@code docker} command
     */
    public static boolean isPinnedImageRef(String candidate) {
        return candidate != null && candidate.length() <= MAX_LENGTH && PINNED.matcher(candidate).matches();
    }

    private static String normalizedBaseUrl(String configured) {
        String base = configured == null ? "" : configured.trim();
        if (!base.isEmpty() && (base.length() > MAX_BASE_URL_LENGTH || !BASE_URL.matcher(base).matches())) {
            throw new IllegalArgumentException("app.assessment.desktop.launch-script-base-url must be an absolute "
                    + "https:// URL without query or fragment");
        }
        return base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    }

    /**
     * Gives the image reference when one is configured.
     * @return the pinned reference, or empty when no image is published yet
     */
    public Optional<String> configuredImageRef() {
        return imageRef.isEmpty() ? Optional.empty() : Optional.of(imageRef);
    }

    /**
     * Gives the public base URL of the launch scripts when one is configured.
     * @return the base URL without a trailing slash, or empty when the one-line commands are not offered
     */
    public Optional<String> configuredLaunchScriptBaseUrl() {
        return launchScriptBaseUrl.isEmpty() ? Optional.empty() : Optional.of(launchScriptBaseUrl);
    }
}
