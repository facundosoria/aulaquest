package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.VmReleaseProperties;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;

/**
 * Renders the installer of the macOS microVM app that a student pipes into a shell
 * ({@code curl -fsSL '...' | sh}). Pure and deterministic.
 *
 * <p>The only values taken from configuration are the download address and the checksum, and both were
 * validated when {@link VmReleaseProperties} was built; they are quoted again here. The texts come from the
 * installer bundles ({@code launch/install-messages_*.properties}) in the language asked for, and the banner
 * from the shared core of the Docker installer, so both installers look the same. Everything else is a
 * constant of this class or of the {@code launch/install-vm.sh.tpl} resource, so a request can inject nothing
 * into a script that goes straight into a shell. The installer relies on {@code curl} not marking its
 * downloads as quarantined, so macOS does not stop the app, and it checks the archive against the announced
 * SHA-256 before it unpacks anything.
 */
@SuppressWarnings("PMD.CommentSize")
public final class VmInstallScriptRenderer {

    /** Classpath resource with the script. */
    private static final String RESOURCE = "launch/install-vm.sh.tpl";

    /** Classpath resource of the shared core of the Docker installer, which holds the banner. */
    private static final String CORE_RESOURCE = "launch/install-core.sh.tpl";

    /** Line that opens the banner inside the core. */
    private static final String BANNER_START = "cat <<'BANNER'\n";

    /** Line that closes the banner inside the core. */
    private static final String BANNER_END = "\nBANNER\n";

    /** Code of the error that says the app is not published. */
    private static final String NOT_PUBLISHED_CODE = "APP-E13";

    /** The template, loaded once. */
    private static final String TEMPLATE = load(RESOURCE);

    /** The AulaQuest banner, taken once from the core of the Docker installer. */
    private static final String BANNER = extractBanner(load(CORE_RESOURCE));

    private VmInstallScriptRenderer() {
    }

    /**
     * Renders the installer that picks the archive for the Mac it runs on, in English.
     * @param release where the app is published
     * @return the installer, or a script that explains the app is not published
     */
    public static String render(VmReleaseProperties release) {
        return render(release, "", InstallLanguage.EN);
    }

    /**
     * Renders the installer that picks the archive for the Mac it runs on.
     * @param release where the app is published
     * @param language the language of the texts
     * @return the installer, or a script that explains the app is not published
     */
    public static String render(VmReleaseProperties release, InstallLanguage language) {
        return render(release, "", language);
    }

    /**
     * Renders the installer of one kind of Mac in English, which stops on the other kind and says which
     * command to use.
     * @param release where the app is published
     * @param chip the kind of Mac the installer is for
     * @return the installer, or a script that explains the app is not published
     */
    public static String render(VmReleaseProperties release, MacChip chip) {
        return render(release, chip.id(), InstallLanguage.EN);
    }

    /**
     * Renders the installer of one kind of Mac, which stops on the other kind and says which command to use.
     * @param release where the app is published
     * @param chip the kind of Mac the installer is for
     * @param language the language of the texts
     * @return the installer, or a script that explains the app is not published
     */
    public static String render(VmReleaseProperties release, MacChip chip, InstallLanguage language) {
        return render(release, chip.id(), language);
    }

    private static String render(VmReleaseProperties release, String chip, InstallLanguage language) {
        if ((!release.isPublished() && release.intelDownloadUrl().isEmpty())
                || ("apple".equals(chip) && !release.isPublished())) {
            return InstallScriptRenderer.errorScript(InstallScriptRenderer.Shell.BASH, language,
                    NOT_PUBLISHED_CODE, "e13.title", "e13.fix.mac");
        }
        String version = release.version().isEmpty() ? "" : " " + release.version();
        String script = TEMPLATE
                .replace("@@BANNER@@", BANNER)
                .replace("@@CHIP@@", quote(chip))
                .replace("@@URL@@", quote(release.downloadUrl().orElse("")))
                .replace("@@SHA256@@", quote(release.sha256()))
                .replace("@@INTEL_URL@@", quote(release.intelDownloadUrl().orElse("")))
                .replace("@@INTEL_SHA256@@", quote(release.intelSha256()));
        for (Map.Entry<String, String> message : InstallMessages.load(language).all().entrySet()) {
            String marker = "@@M_" + message.getKey().toUpperCase(Locale.ROOT).replace('.', '_') + "@@";
            script = script.replace(marker, quote(message.getValue().replace("{version}", version)));
        }
        return script;
    }

    /**
     * A script that prints a message and stops, for a request the installer cannot serve.
     * @param message the text to print
     * @return the script
     */
    public static String messageScript(String message) {
        return "#!/bin/sh\nprintf '%s\\n' " + quote(message) + " >&2\nexit 1\n";
    }

    /**
     * Puts a text inside single quotes for a POSIX shell.
     * @param text the text
     * @return the quoted text
     */
    private static String quote(String text) {
        return "'" + text.replace("'", "'\\''") + "'";
    }

    private static String extractBanner(String core) {
        int start = core.indexOf(BANNER_START);
        int end = core.indexOf(BANNER_END, start);
        if (start < 0 || end < 0) {
            throw new IllegalStateException("the installer core has no banner");
        }
        return core.substring(start + BANNER_START.length(), end);
    }

    @SuppressWarnings("PMD.UseProperClassLoader")
    private static String load(String resource) {
        try (InputStream in = VmInstallScriptRenderer.class.getClassLoader().getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("missing classpath resource " + resource);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException failure) {
            throw new IllegalStateException("cannot read " + resource, failure);
        }
    }
}
