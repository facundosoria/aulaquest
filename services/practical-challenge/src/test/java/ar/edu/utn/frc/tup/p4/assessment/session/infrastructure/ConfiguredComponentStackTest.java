package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.ChallengeEnvironmentPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKindPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.HttpServiceStackPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.PublishedCompositionPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.PublishedCompositionPort.PublishedComposition;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentMisconfiguredException;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionParser;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.publication.infrastructure.ConfiguredRuntimeDigests;
import ar.edu.utn.frc.tup.p4.publication.infrastructure.PublicationProperties;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The stack of an attempt pinned to a frozen multi-component composition: a version 2 stack built only from the
 * frozen plan, in the shape the Desktop stack v2 parser accepts, while every other attempt keeps version 1.
 */
class ConfiguredComponentStackTest {

    private static final String DIGEST = "sha256:" + "ab".repeat(32);

    private static final String JAVA = "app.assessment.stack.";

    private static final String TS = "app.assessment.stack.languages.typescript.";

    private static final String CS = "app.assessment.stack.languages.csharp.";

    private static final AttemptEntity ATTEMPT = AttemptEntity.builder().id("a-1").build();

    @Configuration
    @Import({ConfiguredChallengeEnvironmentAdapter.class, ConfiguredHttpServicePort.class})
    static class Adapters {
    }

    private static CompositionDocument fixture(String name) {
        try (InputStream stream = ConfiguredComponentStackTest.class.getResourceAsStream("/composition/" + name)) {
            return CompositionParser.parsePublic(stream.readAllBytes()).document();
        } catch (IOException unreadable) {
            throw new IllegalStateException(unreadable);
        }
    }

    private static PublishedCompositionPort pinnedTo(String fixture, String digest) {
        CompositionDocument document = fixture(fixture);
        Map<String, String> digests = new java.util.HashMap<>();
        document.components().forEach(component -> digests.put(component.id(), digest));
        return attempt -> Optional.of(new PublishedComposition(UUID.randomUUID(), "f".repeat(64), document, digests));
    }

    private static ApplicationContextRunner deployment(PublishedCompositionPort published) {
        return new ApplicationContextRunner().withUserConfiguration(Adapters.class)
                .withBean(FrontendKindPort.class, () -> attempt -> FrontendKind.NONE)
                .withBean(PublishedCompositionPort.class, () -> published)
                .withPropertyValues(JAVA + "toolchain-alias=maven", JAVA + "image=maven@" + DIGEST,
                        TS + "toolchain-alias=node", TS + "image=node@" + DIGEST,
                        CS + "toolchain-alias=dotnet", CS + "image=dotnet@" + DIGEST);
    }

    private static Map<String, Object> stackOf(ApplicationContext context) {
        return context.getBean(ChallengeEnvironmentPort.class).stackOf(ATTEMPT);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> listOf(Map<String, Object> stack, String key) {
        return (List<Map<String, Object>>) stack.get(key);
    }

    @Test
    void aFrozenMultiComponentCompositionBecomesAVersionTwoStackOfItsComponents() {
        deployment(pinnedTo("java-csharp-angular.json", DIGEST)).withPropertyValues(JAVA + "http-port=8080")
                .run(context -> {
                    Map<String, Object> stack = stackOf(context);
                    List<Map<String, Object>> toolchains = listOf(stack, "toolchains");

                    assertThat(stack).containsEntry("schema_version", 2).containsEntry("services", List.of());
                    assertThat(toolchains).extracting(toolchain -> toolchain.get("alias"))
                            .containsExactly("orders", "ledger", "web");
                    assertThat(toolchains).extracting(toolchain -> toolchain.get("workdir")).containsExactly(
                            "/workspace/components/orders", "/workspace/components/ledger",
                            "/workspace/components/web");
                    assertThat(toolchains).extracting(toolchain -> toolchain.get("runner_profile"))
                            .containsExactly("maven", "dotnet", "node");
                    assertThat(toolchains).extracting(toolchain -> toolchain.get("image")).containsExactly(
                            "maven@" + DIGEST, "dotnet@" + DIGEST, "node@" + DIGEST);
                    assertThat(toolchains.get(0)).containsEntry("component",
                            Map.of("function", "BACKEND", "mode", "HTTP_SERVICE"))
                            .containsEntry("host_publication", "AUTO").doesNotContainKey("depends_on")
                            .containsEntry("command", List.of("mvn", "-B", "spring-boot:run"))
                            .containsEntry("tasks", List.of(
                                    Map.of("kind", "RUN", "command", List.of("mvn", "-B", "spring-boot:run")),
                                    Map.of("kind", "TEST", "command", List.of("mvn", "-B", "test"))));
                    assertThat(toolchains.get(1)).containsEntry("component",
                            Map.of("function", "BACKEND", "mode", "CONSOLE"))
                            .doesNotContainKeys("host_publication", "depends_on", "command")
                            .containsEntry("tasks", List.of(
                                    Map.of("kind", "TEST", "command", List.of("dotnet", "test"))));
                    assertThat(toolchains.get(2)).containsEntry("host_publication", "AUTO")
                            .containsEntry("command", List.of("npm", "start", "--", "--host", "0.0.0.0", "--port",
                                    "4200"))
                            .containsEntry("depends_on", List.of(Map.of("component_id", "orders")));
                    assertThat(listOf(stack, "ports")).containsExactly(
                            Map.of("name", "orders", "container_port", 8080, "protocol", "tcp", "toolchain", "orders"),
                            Map.of("name", "web", "container_port", 4200, "protocol", "tcp", "toolchain", "web"));
                    assertThat(stack.get("network")).isEqualTo(Map.of("egress", "ALLOWLIST", "hosts", List.of()));
                });
    }

    @Test
    void aConsoleComponentCarriesNeitherAPreviewPathNorAPreviewPort() {
        deployment(pinnedTo("java-csharp-angular.json", DIGEST)).withPropertyValues(JAVA + "http-port=8080")
                .run(context -> {
                    Map<String, Object> stack = stackOf(context);
                    List<Map<String, Object>> toolchains = listOf(stack, "toolchains");

                    assertThat(toolchains.get(1)).containsEntry("component",
                            Map.of("function", "BACKEND", "mode", "CONSOLE"))
                            .doesNotContainKey("preview_path");
                    assertThat(toolchains.get(0)).doesNotContainKey("preview_path");
                    assertThat(listOf(stack, "ports")).extracting(port -> port.get("name"))
                            .containsExactly("orders", "web");
                    assertThat(listOf(stack, "ports")).allSatisfy(port ->
                            assertThat(port).doesNotContainKey("preview"));
                });
    }

    @Test
    void anHttpServiceIsRefusedWhereItsToolchainDeclaresNoPortInsteadOfInventingOne() {
        deployment(pinnedTo("java-csharp-angular.json", DIGEST)).run(context ->
                assertThatThrownBy(() -> stackOf(context)).isInstanceOf(AssessmentMisconfiguredException.class)
                        .hasMessageContaining("app.assessment.stack.http-port"));
    }

    @Test
    void aServerComponentIsRefusedWhereItsToolchainDoesNotServeRunInsteadOfShippingAStackDesktopRefuses() {
        deployment(pinnedTo("java-csharp-angular.json", DIGEST)).withPropertyValues(JAVA + "http-port=8080",
                JAVA + "kinds=BUILD,TEST").run(context ->
                        assertThatThrownBy(() -> stackOf(context)).isInstanceOf(AssessmentMisconfiguredException.class)
                                .hasMessageContaining("must include RUN"));
    }

    @Test
    void angularFreezesTheTypeScriptDigestAndExecutesWhenJavaScriptPinsAnotherImage() {
        String javascript = "sha256:" + "11".repeat(32);
        String typescript = "sha256:" + "22".repeat(32);
        AtomicReference<PublishedComposition> frozen = new AtomicReference<>();
        CompositionDocument document = fixture("java-csharp-angular.json");
        ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(Adapters.class)
                .withBean(FrontendKindPort.class, () -> attempt -> FrontendKind.NONE)
                .withBean(PublishedCompositionPort.class, () -> attempt -> Optional.of(frozen.get()))
                .withPropertyValues(JAVA + "toolchain-alias=maven", JAVA + "image=maven@" + DIGEST,
                        JAVA + "http-port=8080",
                        "app.assessment.stack.languages.javascript.toolchain-alias=node",
                        "app.assessment.stack.languages.javascript.image=node@" + javascript,
                        TS + "toolchain-alias=node", TS + "image=node-ts@" + typescript,
                        CS + "toolchain-alias=dotnet", CS + "image=dotnet@" + DIGEST);

        runner.run(context -> {
            ConfiguredRuntimeDigests digests = new ConfiguredRuntimeDigests(new PublicationProperties(),
                    context.getEnvironment());
            Map<String, String> digestOf = new HashMap<>();
            document.components().forEach(component -> digestOf.put(component.id(),
                    digests.verifiedDigest(component.runtimeRef(), component.technologyId()).orElse(DIGEST)));
            frozen.set(new PublishedComposition(UUID.randomUUID(), "f".repeat(64), document, digestOf));

            assertThat(digestOf.get("web")).isEqualTo(typescript);
            assertThat(listOf(stackOf(context), "toolchains").get(2)).containsEntry("image", "node-ts@" + typescript);
        });
    }

    @Test
    void anImageThatMovedSinceThePublicationIsRefusedBecauseTheFrozenDigestIsTheAuthority() {
        deployment(pinnedTo("java-csharp-angular.json", "sha256:" + "cd".repeat(32)))
                .withPropertyValues(JAVA + "http-port=8080").run(context ->
                        assertThatThrownBy(() -> stackOf(context)).isInstanceOf(AssessmentMisconfiguredException.class)
                                .hasMessageContaining("runtime digest frozen for component orders"));
    }

    @Test
    void aFrozenCompositionVersionOneCanExpressKeepsTheVersionOneStackOfAnUnpinnedAttempt() {
        deployment(pinnedTo("java-angular-v1-isomorphic.json", DIGEST)).run(pinned -> deployment(attempt ->
                Optional.empty()).run(unpinned -> {
                    assertThat(stackOf(pinned)).containsEntry("schema_version", 1);
                    assertThat(stackOf(pinned)).isEqualTo(stackOf(unpinned));
                }));
    }

    @Test
    void theHttpServicePortIsReportedOnlyForAToolchainThatServesRunAndDeclaresIt() {
        deployment(attempt -> Optional.empty()).withPropertyValues(JAVA + "http-port=8080").run(context -> {
            HttpServiceStackPort ports = context.getBean(HttpServiceStackPort.class);

            assertThat(ports.httpServicePort(ProgrammingLanguage.JAVA)).hasValue(8080);
            assertThat(ports.httpServicePort(ProgrammingLanguage.CSHARP)).isEmpty();
        });
        deployment(attempt -> Optional.empty()).withPropertyValues(JAVA + "http-port=8080", JAVA + "kinds=BUILD,TEST")
                .run(context -> assertThat(context.getBean(HttpServiceStackPort.class)
                        .httpServicePort(ProgrammingLanguage.JAVA)).isEmpty());
        deployment(attempt -> Optional.empty()).withPropertyValues(JAVA + "http-port=70000")
                .run(context -> assertThat(context.getBean(HttpServiceStackPort.class)
                        .httpServicePort(ProgrammingLanguage.JAVA)).isEmpty());
    }
}
