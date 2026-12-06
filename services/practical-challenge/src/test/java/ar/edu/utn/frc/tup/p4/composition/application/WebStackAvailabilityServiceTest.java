package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.ConfiguredHttpServicePort;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.ConfiguredRuntimeImage;
import ar.edu.utn.frc.tup.p4.composition.domain.WebStackContract;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionCapabilitiesResponse.WebStack;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TechnologyDefinition;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class WebStackAvailabilityServiceTest {

    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";

    private static final WebStackContract CONTRACT = contract();

    private static WebStackContract contract() {
        try (InputStream in = WebStackAvailabilityServiceTest.class
                .getResourceAsStream("/fullstack/web-stacks-v1.json")) {
            return WebStackContractReader.parse(in.readAllBytes());
        } catch (IOException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static WebStackSettings ready(String profile) {
        return new WebStackSettings(true, profile, "org/template", SHA);
    }

    private static WebStackAvailabilityService service(Map<String, WebStackSettings> settings,
            String unavailableTechnology) {
        return new WebStackAvailabilityService(() -> CONTRACT,
                definition -> definition.id().equals(unavailableTechnology) ? Optional.of("toolchain off")
                        : Optional.empty(),
                new WebStackTemplateSources(settings::get, (repository, commit, organization) -> List.of()),
                settings::get);
    }

    private static WebStack stack(WebStackAvailabilityService service, String id) {
        return service.webStacks().stream().filter(item -> item.stackId().equals(id)).findFirst().orElseThrow();
    }

    @Test
    void nothingConfiguredMeansEveryWebStackIsUnavailableWithItsReason() {
        List<WebStack> stacks = service(Map.of(), null).webStacks();

        assertThat(stacks).extracting(WebStack::stackId).containsExactly("spring-boot", "spring-boot-jpa-h2",
                "aspnet-core", "aspnet-core-efcore-sqlite");
        assertThat(stacks).allSatisfy(item -> {
            assertThat(item.available()).isFalse();
            assertThat(item.unavailableReason()).startsWith("STACK_NOT_ENABLED");
            assertThat(item.mode()).isEqualTo("HTTP_SERVICE");
        });
    }

    @Test
    void aFullyConfiguredStackIsAvailableAndOthersStayOff() {
        WebStackAvailabilityService service = service(Map.of("spring-boot", ready("java21-spring")), null);

        WebStack on = stack(service, "spring-boot");
        assertThat(on.available()).isTrue();
        assertThat(on.unavailableReason()).isNull();
        assertThat(on.technologyId()).isEqualTo("java");
        assertThat(on.framework()).isEqualTo("spring_boot");
        assertThat(on.persistence()).isEqualTo("none");
        assertThat(stack(service, "spring-boot-jpa-h2").available()).isFalse();
    }

    @Test
    void javaBeingEnabledDoesNotEnableTheStackNorABackendInference() {
        WebStackAvailabilityService service = service(Map.of(), null);

        assertThat(stack(service, "spring-boot").available()).isFalse();
    }

    @Test
    void eachMissingPrerequisiteHasItsOwnStableReason() {
        Map<String, WebStackSettings> settings = new HashMap<>();
        settings.put("spring-boot", new WebStackSettings(true, null, "org/t", SHA));
        settings.put("spring-boot-jpa-h2", new WebStackSettings(true, "wrong-profile", "org/t", SHA));
        settings.put("aspnet-core", new WebStackSettings(true, "dotnet10-mstest", "org/t", "main"));
        settings.put("aspnet-core-efcore-sqlite", new WebStackSettings(true, "dotnet10-mstest", null, SHA));
        WebStackAvailabilityService service = service(settings, null);

        assertThat(stack(service, "spring-boot").unavailableReason()).startsWith("GRADING_PROFILE_NOT_CONFIGURED");
        assertThat(stack(service, "spring-boot-jpa-h2").unavailableReason()).startsWith("GRADING_PROFILE_MISMATCH");
        assertThat(stack(service, "aspnet-core").unavailableReason()).startsWith("TEMPLATE_PIN_MISSING");
        assertThat(stack(service, "aspnet-core-efcore-sqlite").unavailableReason())
                .startsWith("TEMPLATE_SOURCE_UNAVAILABLE");
    }

    @Test
    void anUnavailableToolchainBlocksTheStackWithTheCatalogReason() {
        WebStackAvailabilityService service = service(Map.of("aspnet-core", ready("dotnet10-mstest")), "csharp");

        WebStack blocked = stack(service, "aspnet-core");
        assertThat(blocked.available()).isFalse();
        assertThat(blocked.unavailableReason()).startsWith("TECHNOLOGY_UNAVAILABLE").contains("toolchain off");
    }

    @Test
    void aTechnologyWhoseToolchainDeclaresNoHttpServiceBlocksItsStacksWithAStableReason() {
        Map<String, WebStackSettings> settings = Map.of("spring-boot", ready("java21-spring"),
                "aspnet-core", ready("dotnet10-mstest"));
        WebStackAvailabilityService service = new WebStackAvailabilityService(() -> CONTRACT,
                definition -> Optional.empty(),
                new WebStackTemplateSources(settings::get, (repository, commit, organization) -> List.of()),
                settings::get, definition -> "java".equals(definition.id()));

        assertThat(stack(service, "spring-boot").available()).isTrue();
        WebStack blocked = stack(service, "aspnet-core");
        assertThat(blocked.available()).isFalse();
        assertThat(blocked.unavailableReason()).startsWith("HTTP_SERVICE_TOOLCHAIN_MISSING").contains("csharp");
    }

    private static WebStackAvailabilityService deployed(Map<String, WebStackSettings> settings,
            String... environment) {
        MockEnvironment deployment = new MockEnvironment();
        for (String property : environment) {
            int separator = property.indexOf('=');
            deployment = deployment.withProperty(property.substring(0, separator),
                    property.substring(separator + 1));
        }
        Predicate<TechnologyDefinition> httpService = CompositionCapabilityService.httpServiceOf(
                new ConfiguredHttpServicePort(deployment));
        return new WebStackAvailabilityService(() -> CONTRACT, definition -> Optional.empty(),
                new WebStackTemplateSources(settings::get, (repository, commit, organization) -> List.of()),
                settings::get, httpService);
    }

    private static WebStackAvailabilityService deployedWithImages(Map<String, WebStackSettings> settings,
            String... environment) {
        MockEnvironment deployment = new MockEnvironment();
        for (String property : environment) {
            int separator = property.indexOf('=');
            deployment = deployment.withProperty(property.substring(0, separator),
                    property.substring(separator + 1));
        }
        return new WebStackAvailabilityService(() -> CONTRACT, definition -> Optional.empty(),
                new WebStackTemplateSources(settings::get, (repository, commit, organization) -> List.of()),
                settings::get, CompositionCapabilityService.httpServiceOf(new ConfiguredHttpServicePort(deployment)),
                WebStackAvailabilityService.imageProblemOf(new ConfiguredRuntimeImage(deployment)));
    }

    private static Map<String, WebStackSettings> everyStackReady() {
        return Map.of("spring-boot", ready("java21-spring"), "spring-boot-jpa-h2", ready("java21-spring"),
                "aspnet-core", ready("dotnet10-mstest"), "aspnet-core-efcore-sqlite", ready("dotnet10-mstest"));
    }

    @Test
    void aStackWhoseTechnologyDeclaresNoRuntimeImageIsUnavailableWithItsOwnReason() {
        WebStackAvailabilityService service = deployedWithImages(everyStackReady(),
                "app.assessment.stack.http-port=8080", "app.assessment.stack.languages.csharp.http-port=8080");

        assertThat(service.webStacks()).allSatisfy(item -> {
            assertThat(item.available()).isFalse();
            assertThat(item.unavailableReason()).startsWith("RUNTIME_IMAGE_MISSING");
        });
    }

    @Test
    void theRuntimeImageOfEachLanguageDecidesOnlyItsOwnStacks() {
        WebStackAvailabilityService service = deployedWithImages(everyStackReady(),
                "app.assessment.stack.http-port=8080",
                "app.assessment.stack.image=maven@sha256:" + "a".repeat(64),
                "app.assessment.stack.languages.csharp.http-port=8080");

        assertThat(service.webStacks()).extracting(WebStack::stackId, WebStack::available).containsExactly(
                tuple("spring-boot", true),
                tuple("spring-boot-jpa-h2", true),
                tuple("aspnet-core", false),
                tuple("aspnet-core-efcore-sqlite", false));
        assertThat(stack(service, "aspnet-core").unavailableReason())
                .startsWith("RUNTIME_IMAGE_MISSING").contains("csharp");
    }

    @Test
    void aDeclaredRuntimeImageMakesItsStacksAvailableAgain() {
        WebStackAvailabilityService service = deployedWithImages(everyStackReady(),
                "app.assessment.stack.http-port=8080",
                "app.assessment.stack.image=maven@sha256:" + "a".repeat(64),
                "app.assessment.stack.languages.csharp.http-port=8080",
                "app.assessment.stack.languages.csharp.image=dotnet@sha256:" + "b".repeat(64));

        assertThat(service.webStacks()).allSatisfy(item -> assertThat(item.available()).isTrue());
    }

    @Test
    void javaAndCsharpAreAvailableWhenTheirSectionsServeRunAndDeclareAnHttpPort() {
        WebStackAvailabilityService service = deployed(everyStackReady(), "app.assessment.stack.http-port=8080",
                "app.assessment.stack.languages.csharp.http-port=8080");

        assertThat(service.webStacks()).extracting(WebStack::stackId, WebStack::available).containsExactly(
                tuple("spring-boot", true),
                tuple("spring-boot-jpa-h2", true),
                tuple("aspnet-core", true),
                tuple("aspnet-core-efcore-sqlite", true));
    }

    @Test
    void aSectionThatDeclaresNoHttpPortKeepsItsStacksUnavailableAndTheOthersAvailable() {
        WebStackAvailabilityService service = deployed(everyStackReady(), "app.assessment.stack.http-port=8080");

        assertThat(stack(service, "spring-boot").available()).isTrue();
        WebStack blocked = stack(service, "aspnet-core");
        assertThat(blocked.available()).isFalse();
        assertThat(blocked.unavailableReason()).startsWith("HTTP_SERVICE_TOOLCHAIN_MISSING").contains("csharp");
    }

    @Test
    void aStackWithoutPortOrReadinessInTheContractIsRuntimeIncomplete() {
        WebStackContract.Stack base = CONTRACT.stacks().stream().filter(item -> item.id().equals("spring-boot"))
                .findFirst().orElseThrow();
        WebStackContract.Stack noPort = new WebStackContract.Stack(base.id(), base.technologyId(), base.framework(),
                base.persistence(), base.mode(), base.projectRoot(), null, base.commands(), base.readiness(),
                base.openapiPath(), base.swaggerUiPath(), base.gradingProfile(), base.status());
        WebStackAvailabilityService service = new WebStackAvailabilityService(
                () -> new WebStackContract(1, List.of(noPort)), definition -> Optional.empty(),
                new WebStackTemplateSources(id -> ready("java21-spring"), (r, c, o) -> List.of()),
                id -> ready("java21-spring"));

        assertThat(service.webStacks().get(0).unavailableReason()).startsWith("STACK_RUNTIME_INCOMPLETE");
    }

    @Test
    void anUnknownCombinationIsUnavailableAndNeverMappedToANearbyStack() {
        WebStackAvailabilityService service = service(Map.of("spring-boot", ready("java21-spring")), null);

        WebStack unknown = service.find("java", "spring_boot", "efcore_sqlite");
        assertThat(unknown.available()).isFalse();
        assertThat(unknown.stackId()).isNull();
        assertThat(unknown.unavailableReason()).startsWith("STACK_UNKNOWN");
        assertThat(service.find("csharp", "spring_boot", "none").available()).isFalse();
        assertThat(service.find("java", "spring_boot", "none").available()).isTrue();
    }

    @Test
    void noContractMeansNoStacks() {
        WebStackAvailabilityService service = new WebStackAvailabilityService(() -> null,
                definition -> Optional.empty(), new WebStackTemplateSources(id -> null, (r, c, o) -> List.of()),
                id -> null);

        assertThat(service.webStacks()).isEmpty();
        assertThat(service.find("java", "spring_boot", "none").unavailableReason()).startsWith("STACK_UNKNOWN");
    }

    @Test
    void aStackThisBuildCannotResolveIsNotOffered() {
        String withAngular = fixture().replace("\n  ]\n}", ",\n    {\"id\": \"angular-ui\","
                + " \"technology_id\": \"angular\", \"framework\": \"none\", \"persistence\": \"none\","
                + " \"mode\": \"BROWSER_DEV_SERVER\", \"grading_profile\": \"node20-vitest\","
                + " \"status\": \"PLANNED\"}\n  ]\n}");
        WebStackContract contract = WebStackContractReader.parse(withAngular.getBytes(StandardCharsets.UTF_8));
        WebStackAvailabilityService service = new WebStackAvailabilityService(() -> contract,
                definition -> Optional.empty(),
                new WebStackTemplateSources(id -> ready("node20-vitest"), (r, c, o) -> List.of()),
                id -> ready("node20-vitest"));

        assertThat(service.webStacks()).extracting(WebStack::stackId).containsExactly("spring-boot",
                "spring-boot-jpa-h2", "aspnet-core", "aspnet-core-efcore-sqlite");
        assertThat(service.find("angular", "none", "none").available()).isFalse();
        assertThat(service.find("angular", "none", "none").unavailableReason()).startsWith("STACK_UNKNOWN");
    }

    private static String fixture() {
        try (InputStream in = WebStackAvailabilityServiceTest.class
                .getResourceAsStream("/fullstack/web-stacks-v1.json")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException failure) {
            throw new IllegalStateException(failure);
        }
    }
}
