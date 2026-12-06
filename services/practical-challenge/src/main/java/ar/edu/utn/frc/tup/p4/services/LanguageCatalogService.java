package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendStackAvailabilityPort;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck;
import ar.edu.utn.frc.tup.p4.engine.toolchain.Toolchain;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainDescriptor;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TypeScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import ar.edu.utn.frc.tup.p4.sql.application.SqlFeature;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlKeyParser;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * Describes the toolchain, rubric and frontend metadata of one language. It is the internal metadata source of
 * {@link PracticalTechnologyCatalogService}; it is not a bean and has no HTTP surface of its own. The code decides
 * which languages exist; frontend availability also depends on the configured stack and a resolvable composite
 * template.
 */
@SuppressWarnings("PMD.CommentSize")
class LanguageCatalogService {

    /**
     * Toolchains of the languages this deployment serves.
     */
    private final ToolchainRegistry toolchains;

    /**
     * Static analyzers, which decide the dimensions and criteria of a language.
     */
    private final StaticAnalyzerRegistry analyzers;

    /** The frontend rule shared with the technology catalog. */
    private final DeployableFrontendKinds frontendKinds;

    /** The availability rule shared with the technology catalog. */
    private final TechnologyAvailability availability;

    /**
     * Creates the describer.
     * @param toolchainRegistry the toolchains of the enabled languages
     * @param analyzerRegistry the static analyzers
     * @param feature the switch of the SQL challenges
     * @param frontendStackAvailability the deployable frontend stacks
     * @param templateProperties the configured composite base templates
     * @param challengeCatalog the persisted challenge-type bindings, null when absent
     */
    LanguageCatalogService(ToolchainRegistry toolchainRegistry, StaticAnalyzerRegistry analyzerRegistry,
            SqlFeature feature, FrontendStackAvailabilityPort frontendStackAvailability,
            ToolchainProperties templateProperties, PracticalChallengeCatalog challengeCatalog) {
        this.toolchains = toolchainRegistry;
        this.analyzers = analyzerRegistry;
        this.frontendKinds = new DeployableFrontendKinds(frontendStackAvailability, templateProperties,
                challengeCatalog);
        this.availability = new TechnologyAvailability(toolchainRegistry, feature, frontendKinds,
                new BaseTemplatePrerequisite(templateProperties, challengeCatalog,
                        new ChallengeLanguagePolicy(toolchainRegistry, feature)));
    }

    /**
     * Describes one language of the definitions.
     * @param language an available standalone language
     * @return its toolchain, rubric and frontend metadata
     */
    LanguageCatalogResponse describeLanguage(ProgrammingLanguage language) {
        return language == ProgrammingLanguage.SQL ? describeSql() : describe(language);
    }

    /**
     * The availability rule of this deployment.
     * @return the rule the technology catalog uses
     */
    TechnologyAvailability availabilityRule() {
        return availability;
    }

    // SQL has no toolchain: it is graded by comparing results, so only correctness applies and no style check does.
    private LanguageCatalogResponse describeSql() {
        ProgrammingLanguage language = ProgrammingLanguage.SQL;
        return new LanguageCatalogResponse(language.name(), language.displayName(), List.of("sql"),
                SqlKeyParser.STARTER_PATH, analyzers.applicableDimensionsOf(language), List.of("none"), List.of(),
                List.of());
    }

    private LanguageCatalogResponse describe(ProgrammingLanguage language) {
        ToolchainDescriptor descriptor = toolchains.find(language).map(Toolchain::descriptor)
                .orElseGet(() -> {
                    if (language == ProgrammingLanguage.CSHARP) {
                        return new CSharpToolchainModule().descriptor();
                    }
                    if (language == ProgrammingLanguage.TYPESCRIPT) {
                        return new TypeScriptToolchainModule().descriptor();
                    }
                    throw new IllegalStateException("No toolchain serves the language: " + language);
                });
        return new LanguageCatalogResponse(language.name(), language.displayName(),
                descriptor.extensions().stream().sorted().toList(),
                descriptor.defaultSolutionFile(), analyzers.applicableDimensionsOf(language),
                frontendKinds.wireValues(language),
                catalogOrder(analyzers.styleChecksOf(language)), catalogOrder(analyzers.defaultStyleChecksOf(language)));
    }

    private static List<String> catalogOrder(Set<StyleCheck> checks) {
        return Arrays.stream(StyleCheck.values()).filter(checks::contains).map(StyleCheck::name).toList();
    }
}
