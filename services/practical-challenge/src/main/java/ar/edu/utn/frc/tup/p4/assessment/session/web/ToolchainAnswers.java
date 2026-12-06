package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.ConfiguredRuntimeImage;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.PinnedImageRefs;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AssessmentEnvironmentResponse.Toolchain;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AssessmentEnvironmentResponse.Toolchains;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Tells, for the public practical environment, whether each toolchain has a usable pinned image. It reads the
 * same settings the challenge exchange reads ({@link ConfiguredRuntimeImage}) and applies the same pin rule
 * ({@link PinnedImageRefs}), so a toolchain is reported ready exactly when the exchange would accept it.
 *
 * <p>The answer is a status, never an error: an absent, blank, unpinned or unreadable setting becomes
 * {@code not-configured} with the name of that setting. The value itself is never copied into the answer.
 * Each toolchain is read on its own, so one broken setting cannot hide the others.
 *
 * <p>The Node toolchain serves the JavaScript, TypeScript and Angular stacks, and each reads its own image
 * setting. The answer carries one image, so Node is ready only when the TypeScript image is the same one as
 * the JavaScript image; otherwise the student would pre-download an image the practical does not use.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class ToolchainAnswers {

    /** The image of each toolchain in this deployment. */
    private final ConfiguredRuntimeImage images;

    /**
     * Creates the answer builder.
     * @param runtimeImages the configured image of each toolchain
     */
    public ToolchainAnswers(ConfiguredRuntimeImage runtimeImages) {
        this.images = runtimeImages;
    }

    /**
     * The readiness of the three toolchains: Java, Node (the JavaScript stack) and C#.
     * @return the toolchains, each ready or not configured; never null
     */
    public Toolchains answer() {
        return new Toolchains(
                toolchain(ProgrammingLanguage.JAVA),
                node(),
                toolchain(ProgrammingLanguage.CSHARP));
    }

    private Toolchain node() {
        Toolchain javascript = toolchain(ProgrammingLanguage.JAVASCRIPT);
        if (!Toolchain.READY.equals(javascript.status()) || typescriptFollowsJavascript()) {
            return javascript;
        }
        return Toolchain.notConfigured(ConfiguredRuntimeImage.imageSetting(ProgrammingLanguage.TYPESCRIPT));
    }

    // True when the TypeScript image is absent (it then shares the JavaScript one) or the same image.
    private boolean typescriptFollowsJavascript() {
        try {
            Optional<String> typescript = images.runtimeImage(ProgrammingLanguage.TYPESCRIPT);
            return typescript.isEmpty() || typescript.equals(images.runtimeImage(ProgrammingLanguage.JAVASCRIPT));
        } catch (BindException | IllegalArgumentException unreadable) {
            return false;
        }
    }

    private Toolchain toolchain(ProgrammingLanguage language) {
        String setting = ConfiguredRuntimeImage.imageSetting(language);
        try {
            Optional<String> image = images.runtimeImage(language);
            if (image.isEmpty() || !PinnedImageRefs.isRepositoryDigest(image.get())) {
                return Toolchain.notConfigured(setting);
            }
            return Toolchain.ready(image.get());
        } catch (BindException | IllegalArgumentException unreadable) {
            return Toolchain.notConfigured(setting);
        }
    }
}
