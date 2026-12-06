package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendStackAvailabilityPort;
import ar.edu.utn.frc.tup.p4.composition.application.ChallengeStackAgreement;
import ar.edu.utn.frc.tup.p4.composition.domain.WebStackContract.Stack;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeTypeAvailabilityResponse;
import ar.edu.utn.frc.tup.p4.dtos.PracticalTechnologyCatalogResponse;
import ar.edu.utn.frc.tup.p4.dtos.PracticalTechnologyResponse;
import ar.edu.utn.frc.tup.p4.dtos.PracticalRefactoringEvaluationResponse;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.RefactoringStaticAnalysis;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TechnologyDefinition;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TechnologyDefinitions;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.PersistenceKind;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.CompositionException;
import ar.edu.utn.frc.tup.p4.sql.application.SqlFeature;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Projects the source-controlled {@link TechnologyDefinitions}, decorated with current resolver availability and,
 * for an available language, the toolchain, rubric and frontend metadata that authoring clients need.
 * The metadata is read through {@link LanguageCatalogService}, which keeps one description of each language.
 * This is the only authoring read of the technologies: the former {@code /languages} endpoint is retired.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class PracticalTechnologyCatalogService {

    /** Stable code of a persistence that cannot be built for the combination. */
    public static final String PERSISTENCE_UNAVAILABLE = "persistence_unavailable";

    /** Stable code of a web stack that disagrees with the language, persistence or technologies next to it. */
    public static final String STACK_MISMATCH = "stack_mismatch";

    /** Describes each available language and owns the availability rule. */
    private final LanguageCatalogService languages;

    /** Availability of each definition in this deployment. */
    private final TechnologyAvailability availability;

    /** The answer creation gives for each combination of challenge type, language and frontend. */
    private final ChallengeCompositionAvailability composition;

    /** Rules that decide which challenge types a language can create. */
    private final ChallengeLanguagePolicy policy;

    /** Refactoring analyzers, which decide the refactoring rubric metadata; absent in unit-built instances. */
    private RefactoringStaticAnalysis refactoringAnalysis;

    /** Creates a catalog without frontend composition.
     * @param registry enabled toolchains
     * @param sqlFeature SQL feature switch
     */
    public PracticalTechnologyCatalogService(ToolchainRegistry registry, SqlFeature sqlFeature) {
        this(registry, sqlFeature, language -> List.of(FrontendKind.NONE));
    }

    /** Creates a catalog without frontend composition, reading the language template settings.
     * @param registry enabled toolchains
     * @param sqlFeature SQL feature switch
     * @param templateSettings configured language base templates
     */
    public PracticalTechnologyCatalogService(ToolchainRegistry registry, SqlFeature sqlFeature,
            ToolchainProperties templateSettings) {
        this(registry, sqlFeature, language -> List.of(FrontendKind.NONE), new StaticAnalyzerRegistry(),
                templateSettings, null);
    }

    /** Creates a catalog from deployment dependencies.
     * @param registry enabled toolchains
     * @param frontendAvailability frontend resolver provider
     * @param analyzers static analyzers, which decide rubric dimensions and criteria
     * @param templateSettings configured composite base templates
     * @param challengeCatalog persisted challenge-type bindings
     * @param compositionAvailability the answer creation gives for each combination
     * @param languagePolicy the same creation policy, so the catalog answers as creation does
     */
    @Autowired
    public PracticalTechnologyCatalogService(ToolchainRegistry registry,
            ObjectProvider<FrontendStackAvailabilityPort> frontendAvailability, StaticAnalyzerRegistry analyzers,
            ToolchainProperties templateSettings, ObjectProvider<PracticalChallengeCatalog> challengeCatalog,
            ChallengeCompositionAvailability compositionAvailability, ChallengeLanguagePolicy languagePolicy) {
        this(registry, frontendAvailability.getIfAvailable(() -> language -> List.of(FrontendKind.NONE)),
                analyzers, templateSettings, challengeCatalog.getIfAvailable(), compositionAvailability,
                languagePolicy);
    }

    /** Creates a catalog with an explicit frontend resolver for tests.
     * @param registry enabled toolchains
     * @param sqlFeature SQL feature switch
     * @param frontendAvailability frontend resolver
     */
    PracticalTechnologyCatalogService(ToolchainRegistry registry, SqlFeature sqlFeature,
            FrontendStackAvailabilityPort frontendAvailability) {
        this(registry, sqlFeature, frontendAvailability, new StaticAnalyzerRegistry(), ToolchainProperties.none(),
                null);
    }

    /** Creates a catalog with every dependency explicit.
     * @param registry enabled toolchains
     * @param sqlFeature SQL feature switch
     * @param frontendAvailability frontend resolver
     * @param analyzers static analyzers
     * @param templateSettings configured composite base templates
     * @param challengeCatalog persisted challenge-type bindings, null when absent
     */
    PracticalTechnologyCatalogService(ToolchainRegistry registry, SqlFeature sqlFeature,
            FrontendStackAvailabilityPort frontendAvailability, StaticAnalyzerRegistry analyzers,
            ToolchainProperties templateSettings, PracticalChallengeCatalog challengeCatalog) {
        this(registry, frontendAvailability, analyzers, templateSettings, challengeCatalog,
                new ChallengeCompositionAvailability(frontendAvailability, templateSettings, challengeCatalog, null),
                new ChallengeLanguagePolicy(registry, sqlFeature));
    }

    /** Creates a catalog with every dependency explicit, including the composition check.
     * @param registry enabled toolchains
     * @param sqlFeature SQL feature switch
     * @param frontendAvailability frontend resolver
     * @param analyzers static analyzers
     * @param templateSettings configured composite base templates
     * @param challengeCatalog persisted challenge-type bindings, null when absent
     * @param compositionAvailability the answer creation gives for each combination
     */
    PracticalTechnologyCatalogService(ToolchainRegistry registry, SqlFeature sqlFeature,
            FrontendStackAvailabilityPort frontendAvailability, StaticAnalyzerRegistry analyzers,
            ToolchainProperties templateSettings, PracticalChallengeCatalog challengeCatalog,
            ChallengeCompositionAvailability compositionAvailability) {
        this(registry, frontendAvailability, analyzers, templateSettings, challengeCatalog, compositionAvailability,
                new ChallengeLanguagePolicy(registry, sqlFeature));
    }

    /** Creates a catalog with every dependency explicit, sharing the creation policy.
     * @param registry enabled toolchains
     * @param frontendAvailability frontend resolver
     * @param analyzers static analyzers
     * @param templateSettings configured composite base templates
     * @param challengeCatalog persisted challenge-type bindings, null when absent
     * @param compositionAvailability the answer creation gives for each combination
     * @param languagePolicy the same creation policy, so the catalog answers as creation does
     */
    PracticalTechnologyCatalogService(ToolchainRegistry registry,
            FrontendStackAvailabilityPort frontendAvailability, StaticAnalyzerRegistry analyzers,
            ToolchainProperties templateSettings, PracticalChallengeCatalog challengeCatalog,
            ChallengeCompositionAvailability compositionAvailability, ChallengeLanguagePolicy languagePolicy) {
        this.composition = compositionAvailability;
        this.policy = languagePolicy;
        this.languages = new LanguageCatalogService(registry, analyzers, languagePolicy.sqlFeature(),
                frontendAvailability, templateSettings, challengeCatalog);
        this.availability = languages.availabilityRule();
    }

    /**
     * Wires the refactoring analyzers, so the challenge types of a language list REFACTORING exactly when creation allows it.
     * @param analysis the refactoring static-analysis capability
     */
    @Autowired(required = false)
    public void setRefactoringStaticAnalysis(RefactoringStaticAnalysis analysis) {
        this.refactoringAnalysis = analysis;
        policy.setRefactoringStaticAnalysis(analysis);
    }

    /**
     * Returns stable identities. Deployment switches can only change availability,
     * never which developer-maintained entries exist.
     * @return current catalog snapshot
     */
    public PracticalTechnologyCatalogResponse catalog() {
        return new PracticalTechnologyCatalogResponse(TechnologyDefinitions.CATALOG_VERSION,
                TechnologyDefinitions.all().stream().map(this::describe).toList());
    }

    /**
     * Tells why a technology cannot be selected in this deployment.
     * @param definition the catalog entry
     * @return the published reason, empty when it is available
     */
    public Optional<String> unavailableReason(TechnologyDefinition definition) {
        return availability.isAvailable(definition) ? Optional.empty()
                : Optional.of(availability.unavailableReason(definition));
    }

    /**
     * Gives the answer creation gives for one concrete combination that names its web stack by id, so a Spring Boot
     * stack with a JavaScript or TypeScript frontend is judged as the graded frontend it is created with.
     * @param type the challenge type
     * @param language the language
     * @param frontend the frontend paired with a Java challenge
     * @param stackId the web stack the selection names, null or blank when it names none
     * @return the reason creation would refuse it, empty when it would accept it
     */
    public Optional<String> combinationProblem(ChallengeType type, ProgrammingLanguage language,
            FrontendKind frontend, String stackId) {
        if (!type.isSupported() || !policy.allows(type, language)) {
            return Optional.of("A " + type + " challenge cannot be created in " + language);
        }
        boolean stackNamed = stackId != null && !stackId.isBlank();
        return policy.consoleScopeProblem(type, language, frontend, stackNamed)
                .or(() -> policy.gradedFrontendProblem(type, language, frontend, stackId))
                .or(() -> composition.unavailableReason(type, language, frontend));
    }

    /**
     * Names the supported challenge types that cannot be created on a web stack, judged by the rules creation
     * applies: the console-only scope of C# and the refactoring refusal of an in-memory H2 stack.
     * @param stackId the stack id
     * @param language the language of the stack's technology, null when unknown
     * @param persistence the persistence the stack carries, may be null
     * @return the names of the types the stack does not admit, in enum order; empty when it admits every type
     */
    public List<String> unsupportedTypesForStack(String stackId, ProgrammingLanguage language,
            String persistence) {
        return Arrays.stream(ChallengeType.values()).filter(ChallengeType::isSupported)
                .filter(type -> policy.consoleScopeProblem(type, language, FrontendKind.NONE, true).isPresent()
                        || ChallengeCompositionRules.stackTypeProblem(type, stackId, persistence).isPresent())
                .map(Enum::name).toList();
    }

    /**
     * Gives the answer creation gives for the persistence and the web stack of one combination. It is the one rule
     * the catalog, the selection resolver and creation share: a challenge type that shows one file takes no
     * persistence; without a stack the persistence must have its own verified template, which H2 has only without a
     * frontend; with a stack the stack carries its own persistence, so the legacy H2 template is not consulted and
     * the stack must agree with the language, the persistence and the technologies instead.
     * @param type the challenge type
     * @param language the language, null when it names none
     * @param frontend the frontend next to it, null means none
     * @param persistence the application persistence, null means none
     * @param stack the web stack the challenge names, null when it names none
     * @param technologies the selected catalog technologies, null when it selects none
     * @return the stable code and the reason creation would refuse it, empty when it would accept it
     */
    @SuppressWarnings("PMD.UseObjectForClearerAPI")
    public Optional<PersistenceRefusal> persistenceProblem(ChallengeType type, ProgrammingLanguage language,
            FrontendKind frontend, PersistenceKind persistence, Stack stack, List<String> technologies) {
        if (persistence != null) {
            Optional<String> notApplicable = ChallengeCompositionRules.persistenceProblem(type);
            if (notApplicable.isPresent()) {
                return notApplicable.map(reason -> new PersistenceRefusal(PERSISTENCE_UNAVAILABLE, reason));
            }
        }
        if (stack == null) {
            return composition.persistenceProblem(persistence, frontend)
                    .map(reason -> new PersistenceRefusal(PERSISTENCE_UNAVAILABLE, reason));
        }
        try {
            ChallengeStackAgreement.require(stack, language, frontend, persistence, technologies);
            return Optional.empty();
        } catch (CompositionException disagreement) {
            return Optional.of(new PersistenceRefusal(STACK_MISMATCH, disagreement.getMessage()));
        }
    }

    private PracticalTechnologyResponse describe(TechnologyDefinition definition) {
        boolean available = availability.isAvailable(definition);
        // Only an available standalone language has toolchain metadata; an unavailable one has no toolchain to read.
        LanguageCatalogResponse language = available && definition.isStandaloneLanguage()
                ? languages.describeLanguage(definition.language()) : null;
        PracticalRefactoringEvaluationResponse refactoring = language == null ? null
                : refactoringEvaluation(definition.language());
        List<PracticalChallengeTypeAvailabilityResponse> types = language == null ? List.of()
                : challengeTypes(definition.language());
        String reason = available ? null : availability.unavailableReason(definition);
        return TechnologyResponseFactory.build(definition, reason, language, refactoring, types);
    }

    private PracticalRefactoringEvaluationResponse refactoringEvaluation(ProgrammingLanguage language) {
        if (language == null || refactoringAnalysis == null || !refactoringAnalysis.supports(language)) {
            return null;
        }
        return new PracticalRefactoringEvaluationResponse(
                refactoringAnalysis.applicableDimensionsOf(language),
                styleCheckIds(refactoringAnalysis.styleChecksOf(language)),
                styleCheckIds(refactoringAnalysis.defaultStyleChecksOf(language)));
    }

    private static List<String> styleCheckIds(Set<StyleCheck> checks) {
        return Arrays.stream(StyleCheck.values()).filter(checks::contains).map(StyleCheck::name).toList();
    }

    // One entry per creatable (type, frontend) pair, in the order of the enums, judged as creation judges it.
    private List<PracticalChallengeTypeAvailabilityResponse> challengeTypes(ProgrammingLanguage language) {
        List<PracticalChallengeTypeAvailabilityResponse> combinations = new ArrayList<>();
        for (ChallengeType type : ChallengeType.values()) {
            if (!type.isSupported() || !policy.allows(type, language)) {
                continue;
            }
            for (FrontendKind kind : FrontendKind.values()) {
                // A frontend next to the backend is offered only for the languages whose runtime composes one.
                if (!PracticalChallengeCatalog.offersFrontend(kind)
                        || kind != FrontendKind.NONE && !PracticalChallengeCatalog.supportsFrontend(language)) {
                    continue;
                }
                Optional<String> problem = PracticalChallengeCatalog.frontendProblem(type, kind)
                        .or(() -> policy.consoleScopeProblem(type, language, kind, false))
                        .or(() -> policy.gradedFrontendProblem(type, language, kind, (String) null))
                        .or(() -> composition.unavailableReason(type, language, kind));
                combinations.add(new PracticalChallengeTypeAvailabilityResponse(type.name(),
                        kind.name().toLowerCase(Locale.ROOT), problem.isEmpty(), problem.orElse(null)));
                if (language == ProgrammingLanguage.JAVA) {
                    // The persistence reasons lead: a type that takes no persistence (code inline), then a
                    // combination H2 cannot be built on, are not made available by the template of its frontend.
                    Optional<String> withH2 = persistenceProblem(type, language, kind, PersistenceKind.H2, null, null)
                            .map(PersistenceRefusal::message)
                            .or(() -> problem);
                    combinations.add(new PracticalChallengeTypeAvailabilityResponse(type.name(),
                            kind.name().toLowerCase(Locale.ROOT), PersistenceKind.H2.name().toLowerCase(Locale.ROOT),
                            withH2.isEmpty(), withH2.orElse(null)));
                }
            }
        }
        return List.copyOf(combinations);
    }

    /**
     * Why creation would refuse the persistence or the stack of a combination.
     * @param code the stable code, {@link #PERSISTENCE_UNAVAILABLE} or {@link #STACK_MISMATCH}
     * @param message the published reason
     */
    public record PersistenceRefusal(String code, String message) {
    }
}
