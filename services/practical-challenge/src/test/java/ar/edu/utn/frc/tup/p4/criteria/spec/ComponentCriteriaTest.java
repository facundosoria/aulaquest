package ar.edu.utn.frc.tup.p4.criteria.spec;

import ar.edu.utn.frc.tup.p4.composition.application.CompositionReadService;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionReadResponse;
import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaCatalog;
import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaConfiguration;
import ar.edu.utn.frc.tup.p4.criteria.eval.CriteriaEvaluator;
import ar.edu.utn.frc.tup.p4.criteria.eval.CriteriaReport;
import ar.edu.utn.frc.tup.p4.criteria.eval.CriterionResult;
import ar.edu.utn.frc.tup.p4.criteria.golden.CoverageFixtures;
import ar.edu.utn.frc.tup.p4.criteria.model.ApplicabilityRevision;
import ar.edu.utn.frc.tup.p4.criteria.model.ComponentScope;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionStatus;
import ar.edu.utn.frc.tup.p4.criteria.model.Importance;
import ar.edu.utn.frc.tup.p4.criteria.model.PendingPolicy;
import ar.edu.utn.frc.tup.p4.dtos.ChallengeComponentsResponse;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TypeScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.services.ChallengeCriteriaComponents;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Criterios por componente: un criterio que nombra un componente mide sólo los archivos bajo su raíz y con su
 * lenguaje; uno que no lo nombra mide como siempre; y todo se valida al guardar la rúbrica, nunca al corregir.
 */
class ComponentCriteriaTest {

    private final CriteriaCatalog catalog = new CriteriaConfiguration().criteriaCatalog();

    private final CriteriaEvaluator evaluator = new CriteriaEvaluator(catalog);

    private final RubricValidator validator = new RubricValidator(catalog, new StaticAnalyzerRegistry(),
            new ToolchainRegistry(List.of(new JavaToolchainModule(), new JavaScriptToolchainModule(),
                    new TypeScriptToolchainModule())));

    private final ComponentResolver composition = new ComponentResolver() {
        @Override
        public Optional<ComponentScope> resolve(String componentId) {
            return switch (componentId) {
                case "api" -> Optional.of(new ComponentScope("api", "api", ProgrammingLanguage.JAVA));
                case "web" -> Optional.of(new ComponentScope("web", "web", ProgrammingLanguage.TYPESCRIPT));
                default -> Optional.empty();
            };
        }

        @Override
        public List<String> ids() {
            return List.of("api", "web");
        }
    };

    @Test
    void eachCriterionMeasuresOnlyTheFilesOfItsComponentWithItsLanguage() {
        CriteriaReport report = evaluator.evaluate(CoverageFixtures.javaAngular(), ProgrammingLanguage.JAVA,
                new RubricDocument.Criteria(50, PendingPolicy.HOLD, List.of(
                        scoped("clear_naming", "api", "api", ProgrammingLanguage.JAVA),
                        scoped("clear_naming", "web", "web", ProgrammingLanguage.TYPESCRIPT)),
                        ApplicabilityRevision.CURRENT));

        assertThat(report.results()).extracting(CriterionResult::criterionId)
                .containsExactly("clear_naming__api", "clear_naming__web");
        assertThat(report.results()).extracting(CriterionResult::name).containsExactly(
                "Nombres claros y convenciones (api)", "Nombres claros y convenciones (web)");
        assertThat(report.results()).extracting(CriterionResult::status).containsOnly(CriterionStatus.COMPLETED);
        assertThat(report.results().get(0).evidence()).isNotEmpty()
                .allSatisfy(evidence -> assertThat(evidence.file()).startsWith("api/"));
        assertThat(report.results().get(1).evidence()).isNotEmpty()
                .allSatisfy(evidence -> assertThat(evidence.file()).startsWith("web/"));
    }

    @Test
    void aCriterionWithoutComponentMeasuresEverythingWithTheLanguageOfTheRubricAsBefore() {
        RubricDocument.Item plain = new RubricDocument.Item("clear_naming", true, Importance.MEDIUM, null,
                defaults("clear_naming"));
        CriteriaReport report = evaluator.evaluate(CoverageFixtures.javaAngular(), ProgrammingLanguage.JAVA,
                new RubricDocument.Criteria(50, PendingPolicy.HOLD, List.of(plain)));

        assertThat(report.results()).extracting(CriterionResult::criterionId).containsExactly("clear_naming");
        assertThat(report.results().getFirst().evidence()).allSatisfy(
                evidence -> assertThat(evidence.file()).endsWith(".java"));
    }

    @Test
    void aComponentWithoutItsLocationLeavesTheCriterionPendingInsteadOfMeasuringEverything() {
        RubricDocument.Item unresolved = new RubricDocument.Item("clear_naming", true, Importance.MEDIUM, null,
                Map.of(), "web", null, null);

        CriterionResult result = evaluator.evaluate(CoverageFixtures.javaAngular(), ProgrammingLanguage.JAVA,
                new RubricDocument.Criteria(50, PendingPolicy.HOLD, List.of(unresolved))).results().getFirst();

        assertThat(result.status()).isEqualTo(CriterionStatus.PENDING);
        assertThat(result.reason()).contains("'web'");
    }

    @Test
    void theRootDecidesWhichFilesBelongToAComponent() {
        assertThat(ComponentScope.contains("web", "web/src/app.ts")).isTrue();
        assertThat(ComponentScope.contains("web", "web")).isTrue();
        assertThat(ComponentScope.contains("web", "website/app.ts")).isFalse();
        assertThat(ComponentScope.contains("./web/", "web/app.ts")).isTrue();
        assertThat(ComponentScope.contains(".", "any/file.ts")).isTrue();
        assertThat(ComponentScope.contains("", "any/file.ts")).isTrue();
        assertThat(ComponentScope.contains("web", null)).isFalse();
    }

    @Test
    void aRubricWithComponentsIsValidatedAndTheServerFillsInTheLocation() {
        ValidationOutcome outcome = validator.validate(tree(
                item("clear_naming", "api"), item("clear_naming", "web"), item("no_debug_code", "web")), false,
                composition);

        assertThat(outcome.valid()).as(outcome.errors().toString()).isTrue();
        List<RubricDocument.Item> items = outcome.rubric().document().criteria().items();
        assertThat(items).extracting(RubricDocument.Item::component).containsExactly("api", "web", "web");
        assertThat(items.get(1).componentRoot()).isEqualTo("web");
        assertThat(items.get(1).componentLanguage()).isEqualTo(ProgrammingLanguage.TYPESCRIPT);
        assertThat(outcome.rubric().effective().items()).extracting(NormalizedRubric.ItemWeight::criterionId)
                .containsExactly("clear_naming__api", "clear_naming__web", "no_debug_code__web");
    }

    @Test
    void whatTheClientSendsAboutTheLocationIsReplacedByWhatTheCompositionSays() {
        Map<String, Object> forged = item("clear_naming", "web");
        forged.put("component_root", "api");
        forged.put("component_language", "JAVA");

        ValidationOutcome outcome = validator.validate(tree(forged), false, composition);

        assertThat(outcome.valid()).isTrue();
        RubricDocument.Item item = outcome.rubric().document().criteria().items().getFirst();
        assertThat(item.componentRoot()).isEqualTo("web");
        assertThat(item.componentLanguage()).isEqualTo(ProgrammingLanguage.TYPESCRIPT);
    }

    @Test
    void aComponentThatDoesNotExistIsRefusedWhenTheRubricIsSaved() {
        ValidationOutcome outcome = validator.validate(tree(item("clear_naming", "mobile")), false, composition);

        assertThat(outcome.valid()).isFalse();
        assertThat(outcome.errors()).singleElement().satisfies(issue -> {
            assertThat(issue.code()).isEqualTo(IssueCode.UNKNOWN_COMPONENT);
            assertThat(issue.path()).isEqualTo("criteria.items[0].component");
        });
    }

    @Test
    void aChallengeWithoutCompositionHasNoComponentToPointAt() {
        ValidationOutcome outcome = validator.validate(tree(item("clear_naming", "web")), false,
                ComponentResolver.NONE);

        assertThat(outcome.errors()).singleElement().satisfies(
                issue -> assertThat(issue.code()).isEqualTo(IssueCode.COMPONENT_UNAVAILABLE));
    }

    @Test
    void aCriterionThatCannotBeMeasuredInTheLanguageOfTheComponentIsRefused() {
        ValidationOutcome outcome = validator.validate(tree(item("sql_no_select_star", "web")), false, composition);

        assertThat(outcome.errors()).singleElement().satisfies(issue -> {
            assertThat(issue.code()).isEqualTo(IssueCode.COMPONENT_CRITERION_NOT_APPLICABLE);
            assertThat(issue.message()).contains("TYPESCRIPT").contains("'web'");
        });
    }

    @Test
    void theSameCriterionCannotRepeatInTheSameComponentButCanInDifferentOnes() {
        ValidationOutcome repeated = validator.validate(tree(item("clear_naming", "web"), item("clear_naming", "web")),
                false, composition);
        ValidationOutcome different = validator.validate(tree(item("clear_naming", "web"), item("clear_naming", "api")),
                false, composition);

        assertThat(repeated.errors()).singleElement().satisfies(
                issue -> assertThat(issue.code()).isEqualTo(IssueCode.DUPLICATE));
        assertThat(different.valid()).isTrue();
    }

    @Test
    void anOldRubricWithoutComponentsValidatesTheSameWithOrWithoutAComposition() {
        Map<String, Object> plain = new LinkedHashMap<>();
        plain.put("criterion_id", "clear_naming");

        assertThat(validator.validate(tree(plain), false, null).valid()).isTrue();
        assertThat(validator.validate(tree(plain), false, ComponentResolver.NONE).valid()).isTrue();
        assertThat(validator.validate(tree(plain), false, composition).rubric().document().criteria().items()
                .getFirst().component()).isNull();
    }

    @Test
    void aStoredRubricKeepsItsComponentsAndTheyAreWrittenBackExactly() {
        ValidationOutcome saved = validator.validate(tree(item("clear_naming", "web")), false, composition);
        RubricCodec codec = new RubricCodec();
        String json = codec.toJson(codec.criteriaTree(saved.rubric().document().criteria()));
        Issues issues = new Issues();
        RubricDocument.Criteria stored = new RubricReader().readCriteria(
                codec.parse(json, RubricCodec.Format.JSON, issues), issues);

        assertThat(issues.hasErrors()).isFalse();
        assertThat(stored.items().getFirst().component()).isEqualTo("web");
        assertThat(stored.items().getFirst().componentRoot()).isEqualTo("web");
        assertThat(stored.items().getFirst().componentLanguage()).isEqualTo(ProgrammingLanguage.TYPESCRIPT);
        assertThat(codec.toJson(codec.criteriaTree(stored))).isEqualTo(json);
        // Al volver a validar lo guardado no hace falta el desafío: la ubicación ya está resuelta.
        RubricDocument document = new RubricDocument(1, ProgrammingLanguage.JAVA,
                saved.rubric().document().base(), stored);
        assertThat(validator.validate(codec.toTree(document), false, null).valid()).isTrue();
    }

    @Test
    void theComponentsOfAChallengeCarryTheLanguageAndTheCriteriaThatApplyToIt() {
        CompositionReadService reader = mock(CompositionReadService.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<CompositionReadService> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(reader);
        when(reader.read("challenge-1", "prof")).thenReturn(new CompositionReadResponse("challenge-1", null, "PRESENT",
                null, null, null, true, null, null, List.of(view("orders", "java", "BACKEND", "components/orders"),
                view("web", "angular", "FRONTEND", "components/web"), view("db", "h2", "BACKEND", "components/db")),
                List.of(), List.of()));
        ChallengeCriteriaComponents components = new ChallengeCriteriaComponents(provider, catalog);

        ChallengeComponentsResponse response = components.describe("challenge-1", "prof");

        assertThat(response.components()).extracting(ChallengeComponentsResponse.Component::id)
                .containsExactly("orders", "web");
        assertThat(response.components().get(1).language()).isEqualTo("TYPESCRIPT");
        assertThat(response.components().get(1).criteria()).extracting(ChallengeComponentsResponse.Criterion::id)
                .contains("short_functions", "clear_naming", "inheritance_polymorphism").doesNotContain(
                        "sql_no_select_star");
        assertThat(components.resolverFor("challenge-1", "prof").resolve("web")).contains(
                new ComponentScope("web", "components/web", ProgrammingLanguage.TYPESCRIPT, "FRONTEND"));
        assertThat(components.resolverFor("challenge-1", "prof").resolve("db")).isEmpty();
    }

    @Test
    void withoutACompositionReaderThereAreNoComponents() {
        @SuppressWarnings("unchecked")
        ObjectProvider<CompositionReadService> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(null);

        assertThat(new ChallengeCriteriaComponents(provider, catalog).describe("c", "p").components()).isEmpty();
    }

    private static CompositionReadResponse.ComponentView view(String id, String technology, String function,
            String root) {
        return new CompositionReadResponse.ComponentView(id, technology, technology, function, "HTTP_SERVICE", root,
                List.of(), List.of(), List.of(), null, null, null);
    }

    private RubricDocument.Item scoped(String criterion, String component, String root,
            ProgrammingLanguage language) {
        return new RubricDocument.Item(criterion, true, Importance.MEDIUM, null, defaults(criterion), component,
                root, language);
    }

    private Map<String, Object> defaults(String criterion) {
        Map<String, Object> params = new LinkedHashMap<>();
        catalog.find(criterion).orElseThrow().descriptor().params()
                .forEach(spec -> params.put(spec.id(), spec.defaultValue()));
        return params;
    }

    private static Map<String, Object> item(String criterion, String component) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("criterion_id", criterion);
        item.put("component", component);
        return item;
    }

    @SafeVarargs
    private static Map<String, Object> tree(Map<String, Object>... items) {
        Map<String, Object> weights = new LinkedHashMap<>();
        weights.put("correctness", 60);
        weights.put("performance", 0);
        weights.put("complexity", 0);
        weights.put("style", 0);
        Map<String, Object> base = new LinkedHashMap<>();
        base.put("weights", weights);
        base.put("style_checks", List.of());
        Map<String, Object> criteria = new LinkedHashMap<>();
        criteria.put("block_weight", 40);
        criteria.put("items", new ArrayList<Object>(List.of(items)));
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("schema_version", 1);
        root.put("language", "JAVA");
        root.put("base", base);
        root.put("criteria", criteria);
        return root;
    }

}
