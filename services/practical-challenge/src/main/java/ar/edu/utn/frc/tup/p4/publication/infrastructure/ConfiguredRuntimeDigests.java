package ar.edu.utn.frc.tup.p4.publication.infrastructure;

import ar.edu.utn.frc.tup.p4.publication.application.RuntimeDigests;

import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Runtime digests an operator verified and configured. Two sources are read and neither is ever invented:
 * {@code app.publication.runtime-digests.<runtime_ref>}, and the digest of the pinned toolchain image the
 * assessment stack already announces for that runtime. A missing, malformed or conflicting value counts as
 * unverified.
 */
@Component
// Supresión puntual: contrato de dominio, sin cambiar la conducta.
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public final class ConfiguredRuntimeDigests implements RuntimeDigests {

    /** A pinned digest. */
    private static final Pattern DIGEST = Pattern.compile("^sha256:[0-9a-f]{64}$");

    /** An image pinned by digest, whose digest is the only part this adapter trusts. */
    private static final Pattern PINNED_IMAGE = Pattern.compile("^[^@\\s]+@(sha256:[0-9a-f]{64})$");

    /** Stack settings of the Java runtime, which has no language section. */
    private static final String STACK = "app.assessment.stack";

    /** Prefix of the per-language stack settings. */
    private static final String LANGUAGES = STACK + ".languages.";

    /** Stack section and toolchain alias that announce each approved runtime. */
    private static final Map<String, Section> SECTIONS = Map.of(
            "java", new Section(STACK, "maven"),
            "node", new Section(LANGUAGES + "javascript", "node"),
            "dotnet", new Section(LANGUAGES + "csharp", "dotnet"));

    /** The Node stack section TypeScript and Angular components run from, which may pin its own image. */
    private static final Section TYPESCRIPT_SECTION = new Section(LANGUAGES + "typescript", "node");

    /** Technologies that run Node from the TypeScript stack section rather than the JavaScript one. */
    private static final Set<String> TYPESCRIPT_TECHNOLOGIES = Set.of("typescript", "angular");

    /** The configured digests. */
    private final PublicationProperties properties;

    /** The settings the stack images are read from. */
    private final Environment environment;

    /**
     * Creates the adapter.
     * @param publicationProperties the publication settings
     * @param settings the application settings
     */
    public ConfiguredRuntimeDigests(PublicationProperties publicationProperties, Environment settings) {
        this.properties = publicationProperties;
        this.environment = settings;
    }

    @Override
    public Optional<String> verifiedDigest(String runtimeRef) {
        return verifiedDigest(runtimeRef, null);
    }

    /**
     * Resolves the digest from the stack section the technology really runs in, so an Angular or TypeScript
     * component freezes the TypeScript image digest even when JavaScript pins a different one. The explicit
     * digest of a runtime must agree with that section.
     */
    @Override
    public Optional<String> verifiedDigest(String runtimeRef, String technologyId) {
        String explicit = properties.getRuntimeDigests().get(runtimeRef);
        Optional<String> pinned = Optional.ofNullable(sectionOf(runtimeRef, technologyId))
                .flatMap(this::stackDigest);
        if (explicit == null || explicit.isBlank()) {
            return pinned;
        }
        boolean valid = DIGEST.matcher(explicit).matches();
        boolean agrees = pinned.isEmpty() || pinned.get().equals(explicit);
        return valid && agrees ? Optional.of(explicit) : Optional.empty();
    }

    private static Section sectionOf(String runtimeRef, String technologyId) {
        boolean typescript = technologyId != null && TYPESCRIPT_TECHNOLOGIES.contains(technologyId);
        return typescript && "node".equals(runtimeRef) ? TYPESCRIPT_SECTION : SECTIONS.get(runtimeRef);
    }

    private Optional<String> stackDigest(Section section) {
        Binder binder = Binder.get(environment);
        String alias = binder.bind(section.prefix() + ".toolchain-alias", String.class).orElse("");
        if (!section.alias().equals(alias)) {
            return Optional.empty();
        }
        String image = binder.bind(section.prefix() + ".image", String.class).orElse("");
        Matcher match = PINNED_IMAGE.matcher(image);
        return match.matches() ? Optional.of(match.group(1)) : Optional.empty();
    }

    /**
     * Where the stack announces a runtime.
     * @param prefix the settings prefix of the section
     * @param alias the toolchain alias the section must carry
     */
    private record Section(String prefix, String alias) {
    }
}
