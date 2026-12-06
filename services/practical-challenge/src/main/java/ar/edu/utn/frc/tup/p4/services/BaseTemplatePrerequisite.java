package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.util.Arrays;

/**
 * Whether challenge creation can resolve a base template for an enabled language, with the same sources the
 * creation uses: the template bound to a challenge type, then the language setting or the pin shipped in the
 * source. Java inherits the global template and SQL has none, so neither is judged here.
 *
 * <p>The answer is per language, while creation resolves per challenge type. A language with some types bound
 * and the rest unbound is therefore reported as resolvable: refusing it would hide the types that do work.
 */
@SuppressWarnings("PMD.CommentSize")
final class BaseTemplatePrerequisite {

    /** Language settings and shipped pins, the source creation reads after the bound template. */
    private final ToolchainProperties templateSettings;

    /** Persisted challenge-type bindings; null when the deployment has no catalog to read. */
    private final PracticalChallengeCatalog challengeTypes;

    /** The creation rule, to know which types a language can actually create. */
    private final ChallengeLanguagePolicy policy;

    BaseTemplatePrerequisite(ToolchainProperties templates, PracticalChallengeCatalog challengeCatalog,
            ChallengeLanguagePolicy creationPolicy) {
        this.templateSettings = templates;
        this.challengeTypes = challengeCatalog;
        this.policy = creationPolicy;
    }

    /**
     * Says why the prerequisite is not met, so an incomplete override is not mistaken for a missing template.
     * @param language an enabled language that is not publishable
     * @return the reason to publish
     */
    String unmetReason(ProgrammingLanguage language) {
        String name = language.displayName() + " base template";
        return templateSettings.baseTemplate(language).incomplete()
                ? name + " pin is incomplete: repository and commit must be set together"
                : name + " is not configured for challenge creation";
    }

    boolean isMet(ProgrammingLanguage language) {
        boolean notJudgedHere = language == null || language == ProgrammingLanguage.JAVA
                || language == ProgrammingLanguage.SQL;
        return notJudgedHere || templateSettings.baseTemplateRepository(language).isPresent()
                || hasBoundTemplate(language);
    }

    /**
     * Whether the deployment names a complete pin of the Java plus H2 base template, the one H2 persistence is built
     * from. An incomplete pin (repository without commit, or the reverse) does not count.
     * @return true when the repository and its 40-character commit are both set
     */
    boolean isH2Met() {
        return templateSettings.h2BaseTemplateRepository(ProgrammingLanguage.JAVA).isPresent();
    }

    private boolean hasBoundTemplate(ProgrammingLanguage language) {
        return challengeTypes != null && Arrays.stream(ChallengeType.values())
                .filter(ChallengeType::isSupported)
                .filter(type -> policy.allows(type, language))
                .anyMatch(type -> challengeTypes.hasBoundTemplate(type, language));
    }
}
