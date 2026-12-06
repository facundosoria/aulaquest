package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Where the macOS microVM app is published, for the one-line installer a student pipes into a shell.
 *
 * <p>The installer downloads one archive over https and refuses to install it unless its SHA-256 equals
 * {@code sha256}, so the host of the archive does not need to be trusted: it only has to serve the bytes
 * that were announced here. Every value is validated at startup because the installer script is built from
 * them: a value with a quote or any other character outside these patterns can never reach a student's shell.
 *
 * @param baseUrl https URL of the folder that holds the archive (no query, no fragment); empty when the
 *        app is not published yet
 * @param file name of the archive inside that folder
 * @param sha256 lower-case SHA-256 of the archive, 64 hexadecimal characters; empty when not published
 * @param version release label shown to the student while installing
 * @param intelFile name of the archive for Intel Macs, in the same folder
 * @param intelSha256 lower-case SHA-256 of the Intel archive; empty when the app is not published for Intel
 */
@ConfigurationProperties(prefix = "app.assessment.desktop.vm-release")
@SuppressWarnings("PMD.CommentSize")
public record VmReleaseProperties(@DefaultValue("") String baseUrl,
        @DefaultValue("tpi-assessment-macos-arm64.tar.gz") String file,
        @DefaultValue("") String sha256,
        @DefaultValue("") String version,
        @DefaultValue("tpi-assessment-macos-x64.tar.gz") String intelFile,
        @DefaultValue("") String intelSha256) {

    /** An https origin with an optional plain path prefix. */
    private static final Pattern BASE_URL = Pattern.compile(
            "^https://[A-Za-z0-9](?:[A-Za-z0-9.-]{0,251}[A-Za-z0-9])?(?::[0-9]{1,5})?(?:/[A-Za-z0-9._~-]+)*/?$");

    /** An archive name: no slash, no space, no shell character. */
    private static final Pattern FILE = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]{0,99}$");

    /** A SHA-256 in lower-case hexadecimal. */
    private static final Pattern SHA256 = Pattern.compile("^[0-9a-f]{64}$");

    /** A release label. */
    private static final Pattern VERSION = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._+-]{0,31}$");

    /** Longest accepted base URL. */
    private static final int MAX_BASE_URL_LENGTH = 255;

    /** Validates the settings at startup. */
    @ConstructorBinding
    @SuppressWarnings("PMD.UnusedAssignment")
    public VmReleaseProperties {
        baseUrl = normalizedBaseUrl(baseUrl);
        file = file == null || file.isBlank() ? "tpi-assessment-macos-arm64.tar.gz" : file.trim();
        sha256 = sha256 == null ? "" : sha256.trim();
        version = version == null ? "" : version.trim();
        intelFile = intelFile == null || intelFile.isBlank() ? "tpi-assessment-macos-x64.tar.gz" : intelFile.trim();
        intelSha256 = intelSha256 == null ? "" : intelSha256.trim();
        if (!FILE.matcher(file).matches() || !FILE.matcher(intelFile).matches()) {
            throw new IllegalArgumentException(
                    "app.assessment.desktop.vm-release.file must be a plain file name");
        }
        if (!sha256.isEmpty() && !SHA256.matcher(sha256).matches()
                || !intelSha256.isEmpty() && !SHA256.matcher(intelSha256).matches()) {
            throw new IllegalArgumentException(
                    "app.assessment.desktop.vm-release.sha256 must be 64 lower-case hexadecimal characters");
        }
        if (!version.isEmpty() && !VERSION.matcher(version).matches()) {
            throw new IllegalArgumentException(
                    "app.assessment.desktop.vm-release.version must be a short release label");
        }
    }

    /**
     * A release published only for Apple chips.
     * @param folderUrl https URL of the folder that holds the archive
     * @param archive name of the archive
     * @param checksum SHA-256 of the archive
     * @param label release label
     */
    public VmReleaseProperties(String folderUrl, String archive, String checksum, String label) {
        this(folderUrl, archive, checksum, label, null, null);
    }

    /**
     * Gives the address of the archive for Intel Macs.
     * @return the full https URL, or empty when the app is not published for Intel
     */
    public Optional<String> intelDownloadUrl() {
        return !baseUrl.isEmpty() && !intelSha256.isEmpty() ? Optional.of(baseUrl + "/" + intelFile) : Optional.empty();
    }

    /**
     * Tells whether an installer can be offered: the archive has an address and a checksum to hold it to.
     * @return true when both are configured
     */
    public boolean isPublished() {
        return !baseUrl.isEmpty() && !sha256.isEmpty();
    }

    /**
     * Gives the address of the archive.
     * @return the full https URL, or empty when the app is not published
     */
    public Optional<String> downloadUrl() {
        return isPublished() ? Optional.of(baseUrl + "/" + file) : Optional.empty();
    }

    private static String normalizedBaseUrl(String configured) {
        String base = configured == null ? "" : configured.trim();
        if (!base.isEmpty() && (base.length() > MAX_BASE_URL_LENGTH || !BASE_URL.matcher(base).matches())) {
            throw new IllegalArgumentException("app.assessment.desktop.vm-release.base-url must be an absolute "
                    + "https:// URL without query or fragment");
        }
        return base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    }
}
