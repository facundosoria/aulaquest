package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.dtos.PracticalTechnologyCatalogResponse;
import ar.edu.utn.frc.tup.p4.dtos.PracticalTechnologyResponse;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TypeScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.sql.application.SqlFeature;


import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PracticalTechnologyCatalogServiceTest {

    @Test
    void exposesExecutionRolesCapabilitiesAndAvailabilityWithoutPublishingUnsupportedSqlPersistence() {
        ToolchainRegistry registry = new ToolchainRegistry(List.of(new JavaToolchainModule(),
                new JavaScriptToolchainModule(), new TypeScriptToolchainModule(), new CSharpToolchainModule()),
                enabledFrontendAndCSharp());
        PracticalTechnologyCatalogResponse catalog = new PracticalTechnologyCatalogService(registry,
                SqlFeature.disabled(), enabledFrontendAndCSharp()).catalog();

        assertThat(catalog.catalogVersion()).isEqualTo(1);
        assertThat(catalog.technologies()).extracting(PracticalTechnologyResponse::id)
                .containsExactly("java", "javascript", "sql-query", "typescript", "csharp", "angular", "h2");
        PracticalTechnologyResponse h2 = catalog.technologies().get(6);
        assertThat(h2.framework()).isNull();
        assertThat(h2.language()).isNull();
        assertThat(h2.displayName()).isEqualTo("H2");
        assertThat(h2.capabilities()).containsExactly("PERSISTENCE", "H2");
        assertThat(h2.available()).isFalse();
        assertThat(h2.availabilityReason()).contains("template");
        assertThat(h2.challengeTypes()).isEmpty();
        PracticalTechnologyResponse java = catalog.technologies().get(0);
        assertThat(java.version()).isEqualTo("1.0");
        assertThat(java.framework()).isNull();
        assertThat(java.runtime()).isEqualTo("java");
        assertThat(java.supportedRoles()).containsExactly("PROFESSOR", "STUDENT");
        assertThat(java.executionRoles()).containsExactly("BACKEND");
        assertThat(java.capabilities()).doesNotContain("SQL_QUERY");
        PracticalTechnologyResponse sql = catalog.technologies().get(2);
        assertThat(sql.capabilities()).containsExactly("SQL_QUERY");
        assertThat(sql.available()).isTrue();
        assertThat(sql.availabilityReason()).isNull();
        PracticalTechnologyResponse javascript = catalog.technologies().get(1);
        assertThat(javascript.executionRoles()).containsExactly("BOTH");
        assertThat(javascript.available()).isTrue();
        PracticalTechnologyResponse angular = catalog.technologies().get(5);
        assertThat(angular.framework()).isEqualTo("angular");
        assertThat(angular.technology()).isEqualTo("typescript");
        assertThat(angular.runtime()).isEqualTo("node");
        assertThat(angular.executionRoles()).containsExactly("FRONTEND");
        assertThat(angular.available()).isFalse();
        PracticalTechnologyResponse typescript = catalog.technologies().get(3);
        assertThat(typescript.executionRoles()).containsExactly("BOTH");
        assertThat(typescript.capabilities()).containsExactly("CODE", "FRONTEND");
        assertThat(typescript.technology()).isEqualTo("typescript");
        assertThat(typescript.runtime()).isEqualTo("node");
        assertThat(typescript.available()).isTrue();
        PracticalTechnologyResponse csharp = catalog.technologies().get(4);
        assertThat(csharp.executionRoles()).containsExactly("BACKEND");
        assertThat(csharp.runtime()).isEqualTo("dotnet");
        assertThat(csharp.available()).isTrue();
        assertThat(catalog.technologies()).noneMatch(entry -> entry.id().equals("sql-persistence"));
    }

    @Test
    void publishesBugFixingForTypeScriptWithoutAFrontendAndKeepsItOffForJavaScript() {
        ToolchainRegistry registry = new ToolchainRegistry(List.of(new JavaToolchainModule(),
                new JavaScriptToolchainModule(), new TypeScriptToolchainModule()), enabledFrontendAndCSharp());
        PracticalTechnologyCatalogResponse catalog = new PracticalTechnologyCatalogService(registry,
                SqlFeature.disabled(), enabledFrontendAndCSharp()).catalog();

        PracticalTechnologyResponse typescript = catalog.technologies().stream()
                .filter(entry -> entry.id().equals("typescript")).findFirst().orElseThrow();
        PracticalTechnologyResponse javascript = catalog.technologies().stream()
                .filter(entry -> entry.id().equals("javascript")).findFirst().orElseThrow();

        assertThat(typescript.challengeTypes()).filteredOn(entry -> entry.challengeType().equals("BUG_FIXING"))
                .isNotEmpty().allMatch(entry -> entry.frontendKind().equals("none") || !entry.available());
        assertThat(typescript.challengeTypes()).anyMatch(entry -> entry.challengeType().equals("BUG_FIXING")
                && entry.frontendKind().equals("none") && entry.available());
        assertThat(typescript.challengeTypes()).noneMatch(entry -> entry.persistenceKind() != null
                && !entry.persistenceKind().equals("none"));
        assertThat(javascript.challengeTypes()).extracting(entry -> entry.challengeType())
                .doesNotContain("BUG_FIXING");
    }

    @Test
    void publishesRefactoringForTypeScriptOnlyWhenItsAnalyzerIsWired() {
        ToolchainRegistry registry = new ToolchainRegistry(List.of(new JavaToolchainModule(),
                new JavaScriptToolchainModule(), new TypeScriptToolchainModule()), enabledFrontendAndCSharp());
        PracticalTechnologyCatalogService service = new PracticalTechnologyCatalogService(registry,
                SqlFeature.disabled(), enabledFrontendAndCSharp());

        assertThat(typescriptTypes(service)).doesNotContain("REFACTORING");

        service.setRefactoringStaticAnalysis(new ar.edu.utn.frc.tup.p4.engine.staticanalysis.RefactoringStaticAnalysis(
                List.of(ar.edu.utn.frc.tup.p4.engine.staticanalysis.JavaScriptStaticAnalyzer.typeScript())));

        assertThat(typescriptTypes(service)).contains("REFACTORING", "BUG_FIXING");
        PracticalTechnologyResponse typescript = service.catalog().technologies().stream()
                .filter(entry -> entry.id().equals("typescript")).findFirst().orElseThrow();
        assertThat(typescript.evaluation().refactoring()).isNotNull();
        assertThat(typescript.challengeTypes()).filteredOn(entry -> entry.challengeType().equals("REFACTORING"))
                .allMatch(entry -> entry.frontendKind().equals("none") || !entry.available());
    }

    private static List<String> typescriptTypes(PracticalTechnologyCatalogService service) {
        return service.catalog().technologies().stream().filter(entry -> entry.id().equals("typescript"))
                .flatMap(entry -> entry.challengeTypes().stream()).map(entry -> entry.challengeType())
                .distinct().toList();
    }

    @Test
    void keepsCSharpAndSqlVisibleWhenDeploymentSwitchesAreDisabled() {
        ToolchainRegistry registry = new ToolchainRegistry(List.of(new JavaToolchainModule()),
                ToolchainProperties.allEnabled());

        PracticalTechnologyCatalogResponse catalog = new PracticalTechnologyCatalogService(registry,
                SqlFeature.disabled(), language -> List.of()).catalog();

        assertThat(catalog.technologies()).filteredOn(entry -> entry.id().equals("typescript"))
                .isNotEmpty().allMatch(entry -> !entry.available() && entry.availabilityReason() != null);
        assertThat(catalog.technologies()).filteredOn(entry -> entry.id().equals("csharp")
                || entry.id().equals("sql-query")).allMatch(PracticalTechnologyResponse::available);
    }

    @Test
    void listsRefactoringForJavaScriptOnlyWhenItsAnalyzerIsWired() {
        ToolchainRegistry registry = new ToolchainRegistry(List.of(new JavaToolchainModule(),
                new JavaScriptToolchainModule()), enabledFrontendAndCSharp());
        PracticalTechnologyCatalogService service = new PracticalTechnologyCatalogService(registry,
                SqlFeature.disabled(), enabledFrontendAndCSharp());

        assertThat(service.catalog().technologies().get(1).challengeTypes())
                .extracting(entry -> entry.challengeType()).doesNotContain("REFACTORING");
        assertThat(service.catalog().technologies().get(1).evaluation().refactoring()).isNull();

        service.setRefactoringStaticAnalysis(new ar.edu.utn.frc.tup.p4.engine.staticanalysis.RefactoringStaticAnalysis(
                List.of(new ar.edu.utn.frc.tup.p4.engine.staticanalysis.JavaScriptStaticAnalyzer())));

        assertThat(service.catalog().technologies().get(1).challengeTypes())
                .extracting(entry -> entry.challengeType())
                .contains("ALGORITHMS_WITH_AUTOMATIC_TESTS", "REFACTORING", "BUG_HUNTING", "CODE_COMPLETION");
        assertThat(service.catalog().technologies().get(1).evaluation().refactoring()).isNotNull();
        assertThat(service.catalog().technologies().get(1).evaluation().refactoring().applicableDimensions())
                .containsExactly("correctness", "complexity", "style");
    }

    @Test
    void aRefactoringLanguageNeverPublishesAFrontendCombination() {
        ToolchainRegistry registry = new ToolchainRegistry(List.of(new JavaToolchainModule()),
                ToolchainProperties.none());
        var stack = (ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendStackAvailabilityPort) language ->
                List.of(ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind.NONE,
                        ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind.ANGULAR,
                        ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind.JAVASCRIPT,
                        ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind.TYPESCRIPT,
                        ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind.STATIC);
        var git = new ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties();
        git.getGithub().setBaseTemplateRepository("org/base-template");
        git.getGithub().setBaseTemplateCommitSha("a".repeat(40));
        PracticalTechnologyCatalogService service = new PracticalTechnologyCatalogService(registry,
                SqlFeature.disabled(), stack, new ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry(),
                ToolchainProperties.none(), null, new ChallengeCompositionAvailability(stack,
                ToolchainProperties.none(), null, git));
        service.setRefactoringStaticAnalysis(new ar.edu.utn.frc.tup.p4.engine.staticanalysis.RefactoringStaticAnalysis(
                List.of(new ar.edu.utn.frc.tup.p4.engine.staticanalysis.JavaStaticAnalyzer())));

        PracticalTechnologyResponse java = service.catalog().technologies().get(0);

        assertThat(java.evaluation().refactoring()).isNotNull();
        assertThat(java.evaluation().refactoring().applicableDimensions())
                .containsExactly("correctness", "complexity", "style");
        assertThat(java.challengeTypes())
                .filteredOn(entry -> entry.challengeType().equals("REFACTORING"))
                .filteredOn(entry -> !entry.frontendKind().equals("none"))
                .filteredOn(entry -> entry.persistenceKind().equals("none"))
                .allMatch(entry -> !entry.available()
                        && entry.availabilityReason().contains("does not accept a frontend_kind"));
    }

    @Test
    void theCatalogNoLongerOffersTheStaticFrontendAndKeepsTheOtherKinds() {
        ToolchainRegistry registry = new ToolchainRegistry(List.of(new JavaToolchainModule()),
                ToolchainProperties.none());
        var stack = (ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendStackAvailabilityPort) language ->
                List.of(ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind.values());
        MockEnvironment environment = new MockEnvironment();
        for (String kind : List.of("angular", "typescript", "javascript", "static")) {
            environment.withProperty("app.toolchain.java.frontend." + kind + ".base-template-repository",
                    "org/java-" + kind);
        }
        ToolchainProperties templates = ToolchainProperties.from(environment);
        PracticalTechnologyCatalogService service = new PracticalTechnologyCatalogService(registry,
                SqlFeature.disabled(), stack, new StaticAnalyzerRegistry(), templates, null,
                new ChallengeCompositionAvailability(stack, templates, null, null));

        PracticalTechnologyResponse java = service.catalog().technologies().get(0);

        assertThat(java.availableFrontendKinds()).containsExactly("none", "angular", "typescript", "javascript");
        assertThat(java.challengeTypes()).extracting(entry -> entry.frontendKind()).doesNotContain("static")
                .contains("none", "angular", "typescript", "javascript");
    }

    @Test
    void csharpCombinationsFollowCreationWhenTheSandboxIsNotKafka() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("app.toolchain.csharp.enabled", "true")
                .withProperty("app.toolchain.csharp.sandbox-profile-id", "dotnet10-mstest");
        ToolchainProperties settings = ToolchainProperties.from(environment);
        ToolchainRegistry registry = new ToolchainRegistry(
                List.of(new JavaToolchainModule(), new CSharpToolchainModule()), settings);
        ChallengeLanguagePolicy creation = new ChallengeLanguagePolicy(registry, SqlFeature.disabled(), environment);
        ChallengeCompositionAvailability composition = new ChallengeCompositionAvailability(
                language -> List.of(FrontendKind.NONE), settings, null, null);
        PracticalTechnologyCatalogService service = new PracticalTechnologyCatalogService(registry,
                language -> List.of(FrontendKind.NONE), new StaticAnalyzerRegistry(), settings, null, composition,
                creation);

        PracticalTechnologyResponse csharp = service.catalog().technologies().stream()
                .filter(entry -> entry.id().equals("csharp")).findFirst().orElseThrow();

        // The entry stays visible. Creation refuses the run types without the kafka Sandbox, but VPCR never
        // runs code, so only its frontend-less combination is available.
        assertThat(csharp.available()).isTrue();
        assertThat(csharp.challengeTypes()).isNotEmpty()
                .allSatisfy(entry -> assertThat(entry.challengeType()).isEqualTo("VIRTUAL_PEER_CODE_REVIEW"));
        assertThat(csharp.challengeTypes()).anySatisfy(entry -> {
            assertThat(entry.frontendKind()).isEqualTo("none");
            assertThat(entry.available()).isTrue();
        });
        assertThat(csharp.challengeTypes()).filteredOn(entry -> !"none".equals(entry.frontendKind()))
                .allSatisfy(entry -> assertThat(entry.available()).isFalse());
    }

    @Test
    void csharpPublishesTheFrontendCombinationItsRuntimeCanCompose() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("app.toolchain.csharp.enabled", "true")
                .withProperty("app.toolchain.csharp.sandbox-profile-id", "dotnet10-mstest")
                .withProperty("app.engine.sandbox.mode", "kafka")
                .withProperty("app.toolchain.csharp.frontend.angular.base-template-repository", "org/csharp-angular")
                .withProperty("app.toolchain.csharp.frontend.angular.base-template-commit-sha", "a".repeat(40));
        ToolchainProperties settings = ToolchainProperties.from(environment);
        ToolchainRegistry registry = new ToolchainRegistry(
                List.of(new JavaToolchainModule(), new CSharpToolchainModule()), settings);
        ChallengeLanguagePolicy creation = new ChallengeLanguagePolicy(registry, SqlFeature.disabled(), environment);
        ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendStackAvailabilityPort stacks =
                language -> language == ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage.CSHARP
                        ? List.of(FrontendKind.NONE, FrontendKind.ANGULAR) : List.of(FrontendKind.NONE);
        ChallengeCompositionAvailability composition = new ChallengeCompositionAvailability(stacks, settings, null,
                null);
        PracticalTechnologyCatalogService service = new PracticalTechnologyCatalogService(registry, stacks,
                new StaticAnalyzerRegistry(), settings, null, composition, creation);

        PracticalTechnologyResponse csharp = service.catalog().technologies().stream()
                .filter(entry -> entry.id().equals("csharp")).findFirst().orElseThrow();

        // A C# challenge composes a frontend only where the deployment can run both toolchains and the pair is
        // pinned; the combination is offered then, on the same terms as Java. The inline types publish the pair as
        // unavailable, because they show one file.
        assertThat(csharp.availableFrontendKinds()).containsExactly("none", "angular");
        assertThat(csharp.challengeTypes())
                .filteredOn(entry -> entry.frontendKind().equals("angular")
                        && entry.challengeType().equals("ALGORITHMS_WITH_AUTOMATIC_TESTS"))
                .singleElement()
                .satisfies(entry -> assertThat(entry.available()).isTrue());
    }

    private static PracticalTechnologyResponse csharpWithBugFixing(String bugFixingSwitch) {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("app.toolchain.csharp.enabled", "true")
                .withProperty("app.toolchain.csharp.sandbox-profile-id", "dotnet10-mstest")
                .withProperty("app.toolchain.csharp.base-template-repository", "org/csharp")
                .withProperty("app.toolchain.csharp.base-template-commit-sha", "b".repeat(40))
                .withProperty("app.engine.sandbox.mode", "kafka")
                .withProperty("app.toolchain.csharp.frontend.angular.base-template-repository", "org/csharp-angular")
                .withProperty("app.toolchain.csharp.frontend.angular.base-template-commit-sha", "a".repeat(40));
        if (bugFixingSwitch != null) {
            environment.setProperty(ChallengeLanguagePolicy.BUG_FIXING_CSHARP_PROPERTY, bugFixingSwitch);
        }
        ToolchainProperties settings = ToolchainProperties.from(environment);
        ToolchainRegistry registry = new ToolchainRegistry(
                List.of(new JavaToolchainModule(), new CSharpToolchainModule()), settings);
        ChallengeLanguagePolicy creation = new ChallengeLanguagePolicy(registry, SqlFeature.disabled(), environment);
        ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendStackAvailabilityPort stacks =
                language -> language == ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage.CSHARP
                        ? List.of(FrontendKind.NONE, FrontendKind.ANGULAR) : List.of(FrontendKind.NONE);
        ChallengeCompositionAvailability composition = new ChallengeCompositionAvailability(stacks, settings, null,
                null);
        PracticalTechnologyCatalogService service = new PracticalTechnologyCatalogService(registry, stacks,
                new StaticAnalyzerRegistry(), settings, null, composition, creation);
        return service.catalog().technologies().stream().filter(entry -> entry.id().equals("csharp")).findFirst()
                .orElseThrow();
    }

    @Test
    void csharpPublishesBugFixingOnlyForTheConsoleProjectAndOnlyWhileItsSwitchIsOn() {
        assertThat(csharpWithBugFixing(null).challengeTypes())
                .noneMatch(entry -> entry.challengeType().equals("BUG_FIXING"));

        PracticalTechnologyResponse csharp = csharpWithBugFixing("true");

        assertThat(csharp.challengeTypes()).filteredOn(entry -> entry.challengeType().equals("BUG_FIXING"))
                .anySatisfy(entry -> assertThat(entry.frontendKind().equals("none") && entry.available()).isTrue())
                .filteredOn(entry -> !entry.frontendKind().equals("none"))
                .isNotEmpty().allSatisfy(entry -> {
                    assertThat(entry.available()).isFalse();
                    assertThat(entry.availabilityReason()).contains("no frontend");
                });
        assertThat(csharp.challengeTypes()).noneMatch(entry -> entry.challengeType().equals("REFACTORING"));
    }

    @Test
    void csharpPublishesComplexityAndStyleWhileJavaAndJavaScriptKeepTheirBaseline() {
        ToolchainRegistry registry = new ToolchainRegistry(List.of(new JavaToolchainModule(),
                new JavaScriptToolchainModule(), new TypeScriptToolchainModule(), new CSharpToolchainModule()),
                enabledFrontendAndCSharp());
        PracticalTechnologyCatalogResponse catalog = new PracticalTechnologyCatalogService(registry,
                SqlFeature.disabled(), enabledFrontendAndCSharp()).catalog();

        PracticalTechnologyResponse csharp = byId(catalog, "csharp");
        assertThat(csharp.evaluation().applicableDimensions())
                .containsExactly("correctness", "complexity", "style");
        assertThat(csharp.evaluation().availableStyleChecks()).containsExactly("NAMING", "LONG_METHOD",
                "DUPLICATE_LITERAL", "UNUSED_CODE", "EMPTY_OR_BROAD_CATCH", "SYSTEM_OUT_OUTSIDE_MAIN", "LARGE_CLASS");
        assertThat(csharp.evaluation().defaultStyleChecks())
                .containsExactly("NAMING", "LONG_METHOD", "DUPLICATE_LITERAL");

        PracticalTechnologyResponse java = byId(catalog, "java");
        assertThat(java.evaluation().applicableDimensions())
                .containsExactly("correctness", "performance", "complexity", "style");
        assertThat(java.evaluation().availableStyleChecks()).containsExactly("NAMING", "LONG_METHOD",
                "DUPLICATE_LITERAL", "UNUSED_CODE", "EMPTY_OR_BROAD_CATCH", "SYSTEM_OUT_OUTSIDE_MAIN", "LARGE_CLASS");
        assertThat(java.evaluation().defaultStyleChecks())
                .containsExactly("NAMING", "LONG_METHOD", "DUPLICATE_LITERAL");

        PracticalTechnologyResponse javascript = byId(catalog, "javascript");
        assertThat(javascript.evaluation().applicableDimensions()).containsExactly("correctness");
        assertThat(javascript.evaluation().availableStyleChecks()).isEmpty();
        assertThat(javascript.evaluation().defaultStyleChecks()).isEmpty();
    }

    private static PracticalTechnologyResponse byId(PracticalTechnologyCatalogResponse catalog, String id) {
        return catalog.technologies().stream().filter(entry -> entry.id().equals(id)).findFirst().orElseThrow();
    }

    @Test
    void offersH2OnlyWhenTheJavaH2TemplatePinIsComplete() {
        assertThat(h2With("https://example.test/java-h2", "0123456789abcdef0123456789abcdef01234567").available())
                .isTrue();
        assertThat(h2With("https://example.test/java-h2", null).available()).isFalse();
        assertThat(h2With("https://example.test/java-h2", "not-a-sha").available()).isFalse();
        assertThat(h2With(null, null).available()).isFalse();
    }

    private static PracticalTechnologyResponse h2With(String repository, String commit) {
        ToolchainProperties.FrontendSettings pin = new ToolchainProperties.FrontendSettings();
        pin.setBaseTemplateRepository(repository);
        pin.setBaseTemplateCommitSha(commit);
        ToolchainProperties.Settings java = new ToolchainProperties.Settings();
        java.setEnabled(true);
        java.setH2(pin);
        ToolchainProperties settings = ToolchainProperties.of(Map.of("java", java));
        ToolchainRegistry registry = new ToolchainRegistry(List.of(new JavaToolchainModule()), settings);
        return new PracticalTechnologyCatalogService(registry, SqlFeature.disabled(), settings).catalog()
                .technologies().stream().filter(entry -> entry.id().equals("h2")).findFirst().orElseThrow();
    }

    private static ToolchainProperties enabledFrontendAndCSharp() {
        ToolchainProperties.Settings javascript = new ToolchainProperties.Settings();
        javascript.setEnabled(true);
        ToolchainProperties.Settings typescript = new ToolchainProperties.Settings();
        typescript.setEnabled(true);
        typescript.setBaseTemplateRepository("course/typescript-template");
        ToolchainProperties.Settings csharp = new ToolchainProperties.Settings();
        csharp.setEnabled(true);
        csharp.setSandboxProfileId("dotnet10-mstest");
        csharp.setBaseTemplateRepository("course/csharp-template");
        csharp.setBaseTemplateCommitSha("0123456789abcdef0123456789abcdef01234567");
        return ToolchainProperties.of(Map.of("javascript", javascript, "typescript", typescript,
                "csharp", csharp));
    }

    @Test
    void publishesTheAnswerOfCreationForEachChallengeTypeAndFrontendOfAnAvailableLanguage() {
        ToolchainRegistry registry = new ToolchainRegistry(List.of(new JavaToolchainModule()),
                ToolchainProperties.none());
        PracticalChallengeCatalog bindings = org.mockito.Mockito.mock(PracticalChallengeCatalog.class);
        org.mockito.Mockito.when(bindings.findType(
                ar.edu.utn.frc.tup.p4.enums.ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS,
                ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage.JAVA,
                ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind.JAVASCRIPT))
                .thenReturn(java.util.Optional.of(ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity.builder()
                        .id("row").templateRepositoryUrl("org/java-javascript").build()));
        ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties git =
                new ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties();
        git.getGithub().setBaseTemplateRepository("org/base-template");
        ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendStackAvailabilityPort stack = language ->
                List.of(ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind.NONE,
                        ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind.JAVASCRIPT);

        PracticalTechnologyResponse java = new PracticalTechnologyCatalogService(registry, SqlFeature.disabled(),
                stack, new ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry(),
                ToolchainProperties.none(), bindings, new ChallengeCompositionAvailability(stack,
                        ToolchainProperties.none(), bindings, git)).catalog().technologies().get(0);

        assertThat(java.available()).isTrue();
        assertThat(java.challengeTypes()).isNotEmpty();
        assertThat(java.challengeTypes()).filteredOn(entry -> entry.persistenceKind().equals("none"))
                .filteredOn(entry -> entry.frontendKind().equals("none"))
                .allMatch(entry -> entry.available() && entry.availabilityReason() == null);
        // The language stays available while only one type has its JavaScript frontend template bound.
        assertThat(java.challengeTypes()).filteredOn(entry -> entry.persistenceKind().equals("none"))
                .filteredOn(entry -> entry.frontendKind().equals("javascript"))
                .filteredOn(entry -> entry.challengeType().equals("ALGORITHMS_WITH_AUTOMATIC_TESTS"))
                .singleElement().satisfies(entry -> assertThat(entry.available()).isTrue());
        List<String> noFrontend = List.of("REFACTORING", "BUG_HUNTING", "CODE_COMPLETION", "VIRTUAL_PEER_CODE_REVIEW");
        assertThat(java.challengeTypes()).filteredOn(entry -> entry.persistenceKind().equals("none"))
                .filteredOn(entry -> entry.frontendKind().equals("javascript"))
                .filteredOn(entry -> !entry.challengeType().equals("ALGORITHMS_WITH_AUTOMATIC_TESTS"))
                .filteredOn(entry -> !noFrontend.contains(entry.challengeType()))
                .isNotEmpty().allMatch(entry -> !entry.available() && entry.availabilityReason()
                        .equals("JavaScript base template is not configured for this challenge type"));
        // Angular is not composable by this stack, whatever is bound; refactoring has its own reason.
        assertThat(java.challengeTypes()).filteredOn(entry -> entry.persistenceKind().equals("none"))
                .filteredOn(entry -> entry.frontendKind().equals("angular"))
                .filteredOn(entry -> !noFrontend.contains(entry.challengeType()))
                .isNotEmpty().allMatch(entry -> !entry.available() && entry.availabilityReason()
                        .equals("Angular frontend stack is not configured for composition"));
        // A type that takes no frontend says so first, whatever its template or stack.
        assertThat(java.challengeTypes()).filteredOn(entry -> entry.persistenceKind().equals("none"))
                .filteredOn(entry -> !entry.frontendKind().equals("none"))
                .filteredOn(entry -> noFrontend.contains(entry.challengeType()))
                .isNotEmpty().allMatch(entry -> !entry.available() && entry.availabilityReason()
                        .equals("The challenge type " + entry.challengeType() + " does not accept a frontend_kind"));
        assertThat(java.challengeTypes()).extracting(entry -> entry.challengeType())
                .doesNotContain("SQL_QUERY", "TIMED_HACKATHON")
                .contains("VIRTUAL_PEER_CODE_REVIEW");
        // H2 has no verified template, so no combination offers it and each one says why.
        assertThat(java.challengeTypes()).filteredOn(entry -> entry.persistenceKind().equals("h2"))
                .isNotEmpty().extracting(entry -> entry.frontendKind()).contains("none", "angular");
        List<String> codeInline = List.of("BUG_HUNTING", "CODE_COMPLETION");
        assertThat(java.challengeTypes()).filteredOn(entry -> entry.persistenceKind().equals("h2"))
                .filteredOn(entry -> !codeInline.contains(entry.challengeType()))
                .allMatch(entry -> !entry.available() && entry.availabilityReason().contains("H2"));
        // A code inline type takes no persistence at all, so its reason leads even once H2 has a template.
        assertThat(java.challengeTypes()).filteredOn(entry -> entry.persistenceKind().equals("h2"))
                .filteredOn(entry -> codeInline.contains(entry.challengeType()))
                .isNotEmpty().allMatch(entry -> !entry.available() && entry.availabilityReason()
                        .equals("persistence_kind does not apply to a " + entry.challengeType()
                                + " challenge, which shows one file"));
        assertThat(java.challengeTypes()).extracting(entry -> entry.persistenceKind()).containsOnly("none", "h2");
    }

    @Test
    void anUnavailableEntryAndAFrameworkEntryPublishNoCombinations() {
        ToolchainRegistry registry = new ToolchainRegistry(List.of(new JavaToolchainModule()),
                ToolchainProperties.none());

        PracticalTechnologyCatalogResponse catalog = new PracticalTechnologyCatalogService(registry,
                SqlFeature.disabled(), language -> List.of()).catalog();

        assertThat(catalog.technologies().get(0).challengeTypes()).isNotEmpty();
        assertThat(catalog.technologies().subList(1, catalog.technologies().size()))
                .allMatch(entry -> entry.challengeTypes().isEmpty());
    }
}
