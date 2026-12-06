package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeTypeAvailabilityResponse;
import ar.edu.utn.frc.tup.p4.dtos.PracticalRefactoringEvaluationResponse;
import ar.edu.utn.frc.tup.p4.dtos.PracticalTechnologyEvaluationResponse;
import ar.edu.utn.frc.tup.p4.dtos.PracticalTechnologyResponse;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TechnologyDefinition;

import java.util.List;
import java.util.Locale;

/** Builds the published shape of one technology of the catalog. */
final class TechnologyResponseFactory {

    private TechnologyResponseFactory() {
    }

    /**
     * @param definition the catalog entry
     * @param unavailableReason why it cannot be selected, null when it is available
     * @param language toolchain metadata of an available standalone language, or null
     * @param refactoring refactoring evaluation of the language, or null
     * @param challengeTypes challenge types the language can create
     * @return the published response of the technology
     */
    static PracticalTechnologyResponse build(TechnologyDefinition definition, String unavailableReason,
            LanguageCatalogResponse language, PracticalRefactoringEvaluationResponse refactoring,
            List<PracticalChallengeTypeAvailabilityResponse> challengeTypes) {
        return new PracticalTechnologyResponse(definition.id(), definition.version(), definition.technology(),
                definition.framework(), definition.runtime(), definition.supportedRoles(),
                definition.executionRoles(), definition.capabilities(), unavailableReason == null,
                unavailableReason,
                definition.language() == null ? null : definition.language().name(), displayName(definition),
                language == null ? List.of() : language.extensions(),
                language == null ? null : language.defaultFile(),
                language == null ? List.of() : language.availableFrontendKinds(),
                language == null ? null : new PracticalTechnologyEvaluationResponse(
                        language.applicableDimensions(), language.availableStyleChecks(),
                        language.defaultStyleChecks(), refactoring),
                challengeTypes);
    }

    private static String displayName(TechnologyDefinition definition) {
        if (definition.language() != null) {
            return definition.language().displayName();
        }
        String name = definition.framework() == null ? definition.id() : definition.framework();
        // A persistence capability has no framework: H2 is spelled as its id.
        if (definition.framework() == null) {
            return name.toUpperCase(Locale.ROOT);
        }
        return name.substring(0, 1).toUpperCase(Locale.ROOT) + name.substring(1);
    }
}
