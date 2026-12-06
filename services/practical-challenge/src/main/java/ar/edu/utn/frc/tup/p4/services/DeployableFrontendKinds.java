package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendStackAvailabilityPort;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.util.List;
import java.util.Locale;

/**
 * The one rule that decides which frontend kinds a language can offer: the stack must compose and a composite
 * base template must be resolvable, from deployment settings or bound on every creatable challenge type of a
 * backend language whose runtime serves a frontend. The technology catalog and the language metadata both read
 * it, so they cannot disagree.
 */
@SuppressWarnings("PMD.CommentSize")
final class DeployableFrontendKinds {

    /** Resolves the frontend stacks this deployment can compose into real attempts. */
    private final FrontendStackAvailabilityPort stacks;

    /** Resolves the composite base templates configured for a language. */
    private final ToolchainProperties templateSettings;

    /** Resolves composite templates bound to persisted challenge types; null when absent. */
    private final PracticalChallengeCatalog challengeTypes;

    DeployableFrontendKinds(FrontendStackAvailabilityPort frontendStacks, ToolchainProperties templates,
            PracticalChallengeCatalog challengeCatalog) {
        this.stacks = frontendStacks;
        this.templateSettings = templates;
        this.challengeTypes = challengeCatalog;
    }

    /**
     * Lists the kinds a language can offer, in stable catalog order.
     * @param language the primary challenge language
     * @return the deployable kinds; {@link FrontendKind#NONE} is kept as the stack reports it
     */
    List<FrontendKind> of(ProgrammingLanguage language) {
        return stacks.availableFrontendKinds(language).stream()
                .filter(PracticalChallengeCatalog::offersFrontend)
                .filter(kind -> kind == FrontendKind.NONE
                        || templateSettings.frontendBaseTemplateRepository(language, kind).isPresent()
                        || hasBoundTemplate(language, kind))
                .toList();
    }

    /**
     * Tells whether the templates bound to the challenge-type rows of a language cover the kind. Java keeps the
     * published entry point of its catalog rows; every other frontend-capable language reads its own rows through
     * the generic lookup, so a C# kind is judged on the same terms and never on the Java ones.
     * @param language backend language of the challenge
     * @param kind frontend kind to look up
     * @return true when the rows of the language bind the kind on every creatable type
     */
    private boolean hasBoundTemplate(ProgrammingLanguage language, FrontendKind kind) {
        if (challengeTypes == null || !PracticalChallengeCatalog.supportsFrontend(language)) {
            return false;
        }
        return language == ProgrammingLanguage.JAVA
                ? challengeTypes.hasBoundJavaFrontendTemplates(kind)
                : challengeTypes.hasBoundFrontendTemplates(language, kind);
    }

    /**
     * Same kinds as {@link #of}, spelled as the wire values.
     * @param language the primary challenge language
     * @return lowercase kind names
     */
    List<String> wireValues(ProgrammingLanguage language) {
        return of(language).stream().map(kind -> kind.name().toLowerCase(Locale.ROOT)).toList();
    }
}
