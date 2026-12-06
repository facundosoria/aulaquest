package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendStackAvailabilityPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentMisconfiguredException;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The toolchain of a challenge frontend: read from the section of its language, with the same
 * fail-closed rules as any non-Java language, and without enabling the TypeScript toolchain.
 */
class ConfiguredFrontendToolchainTest {

    private static final String DIGEST = "7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5";

    private static final String NODE_IMAGE = "node@sha256:" + DIGEST;

    private static final String TS = "app.assessment.stack.languages.typescript.";

    private static final String JS = "app.assessment.stack.languages.javascript.";

    @Configuration
    @Import(ConfiguredChallengeEnvironmentAdapter.class)
    static class Adapters {
    }

    /** Only Java is enabled, so {@code require} of TypeScript or JavaScript on this registry throws. */
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Adapters.class)
            .withBean(ToolchainRegistry.class, () -> new ToolchainRegistry(List.of(new JavaToolchainModule())))
            .withPropertyValues("app.assessment.stack.toolchain-alias=maven",
                    "app.assessment.stack.image=maven@sha256:" + DIGEST);

    private ApplicationContextRunner withSection(String prefix) {
        return runner.withPropertyValues(prefix + "toolchain-alias=node", prefix + "image=" + NODE_IMAGE);
    }

    private static ConfiguredChallengeEnvironmentAdapter adapterOf(
            org.springframework.context.ApplicationContext context) {
        return context.getBean(ConfiguredChallengeEnvironmentAdapter.class);
    }

    @Test
    void noFrontendHasNoToolchain() {
        runner.run(context -> assertThat(adapterOf(context).frontendToolchainOf(FrontendKind.NONE)).isEmpty());
    }

    @Test
    void catalogListsOnlyFrontendKindsWhoseFullStackCanBeComposed() {
        runner.run(context -> assertThat(context.getBean(FrontendStackAvailabilityPort.class)
                .availableFrontendKinds(ProgrammingLanguage.JAVA))
                .containsExactly(FrontendKind.NONE));

        withSection(JS).run(context -> assertThat(context.getBean(FrontendStackAvailabilityPort.class)
                .availableFrontendKinds(ProgrammingLanguage.JAVA))
                .containsExactly(FrontendKind.NONE, FrontendKind.JAVASCRIPT, FrontendKind.STATIC));

        withSection(TS).run(context -> assertThat(context.getBean(FrontendStackAvailabilityPort.class)
                .availableFrontendKinds(ProgrammingLanguage.JAVA))
                .containsExactly(FrontendKind.NONE, FrontendKind.ANGULAR, FrontendKind.TYPESCRIPT));

        withSection(JS).withPropertyValues(TS + "toolchain-alias=node", TS + "image=" + NODE_IMAGE)
                .run(context -> assertThat(context.getBean(FrontendStackAvailabilityPort.class)
                        .availableFrontendKinds(ProgrammingLanguage.JAVA))
                        .containsExactly(FrontendKind.values()));
    }

    @Test
    void catalogDoesNotOfferFrontendsForNonJavaChallenges() {
        withSection(JS).withPropertyValues(TS + "toolchain-alias=node", TS + "image=" + NODE_IMAGE)
                .run(context -> assertThat(context.getBean(FrontendStackAvailabilityPort.class)
                        .availableFrontendKinds(ProgrammingLanguage.TYPESCRIPT))
                        .containsExactly(FrontendKind.NONE));
    }

    @Test
    void javascriptAndStaticReadTheJavascriptSection() {
        withSection(JS).withPropertyValues(JS + "workdir=/app", JS + "kinds=BUILD,RUN").run(context -> {
            for (FrontendKind kind : List.of(FrontendKind.JAVASCRIPT, FrontendKind.STATIC)) {
                Map<String, Object> toolchain = adapterOf(context).frontendToolchainOf(kind).orElseThrow();
                assertThat(toolchain).containsEntry("alias", "node").containsEntry("image", NODE_IMAGE)
                        .containsEntry("workdir", "/app").containsEntry("kinds", List.of("BUILD", "RUN"))
                        .containsEntry("limits", Map.of("cpus", 2, "memory_mb", 1024, "timeout_sec", 600,
                                "pids", 512));
            }
        });
    }

    @Test
    void angularAndTypescriptReadTheTypescriptSectionWithoutEnablingItsToolchain() {
        withSection(TS).run(context -> {
            for (FrontendKind kind : List.of(FrontendKind.ANGULAR, FrontendKind.TYPESCRIPT)) {
                assertThat(adapterOf(context).frontendToolchainOf(kind).orElseThrow())
                        .containsEntry("alias", "node").containsEntry("image", NODE_IMAGE);
            }
        });
    }

    @Test
    void aMissingSectionFailsClosedNamingTheSetting() {
        withSection(JS).run(context -> assertThatThrownBy(() ->
                adapterOf(context).frontendToolchainOf(FrontendKind.ANGULAR))
                .isInstanceOf(AssessmentMisconfiguredException.class)
                .hasMessageContaining("app.assessment.stack.languages.typescript"));
    }

    @Test
    void anAliasOtherThanNodeFailsClosedNamingTheSetting() {
        runner.withPropertyValues(TS + "toolchain-alias=maven", TS + "image=" + NODE_IMAGE).run(context ->
                assertThatThrownBy(() -> adapterOf(context).frontendToolchainOf(FrontendKind.TYPESCRIPT))
                        .isInstanceOf(AssessmentMisconfiguredException.class)
                        .hasMessageContaining(TS + "toolchain-alias"));
    }

    @Test
    void anImageWithoutDigestFailsClosedNamingTheSetting() {
        runner.withPropertyValues(JS + "toolchain-alias=node", JS + "image=node:22").run(context ->
                assertThatThrownBy(() -> adapterOf(context).frontendToolchainOf(FrontendKind.STATIC))
                        .isInstanceOf(AssessmentMisconfiguredException.class)
                        .hasMessageContaining(JS + "image"));
    }

    @Test
    void aRelativeWorkdirFailsClosedNamingTheSetting() {
        withSection(TS).withPropertyValues(TS + "workdir=app").run(context ->
                assertThatThrownBy(() -> adapterOf(context).frontendToolchainOf(FrontendKind.ANGULAR))
                        .isInstanceOf(AssessmentMisconfiguredException.class)
                        .hasMessageContaining(TS + "workdir"));
    }

    @Test
    void invalidKindsFailClosedNamingTheSetting() {
        withSection(TS).withPropertyValues(TS + "kinds=BUILD,DEPLOY").run(context ->
                assertThatThrownBy(() -> adapterOf(context).frontendToolchainOf(FrontendKind.ANGULAR))
                        .isInstanceOf(AssessmentMisconfiguredException.class)
                        .hasMessageContaining(TS + "kinds"));
    }

    @Test
    void everyLimitAboveItsCeilingFailsClosedNamingTheSetting() {
        for (String[] limit : new String[][] {{"limits.cpus", "9"}, {"limits.memory-mb", "16385"},
                {"limits.timeout-sec", "3601"}, {"limits.pids", "4097"}}) {
            withSection(TS).withPropertyValues(TS + limit[0] + "=" + limit[1]).run(context ->
                    assertThatThrownBy(() -> adapterOf(context).frontendToolchainOf(FrontendKind.ANGULAR))
                            .isInstanceOf(AssessmentMisconfiguredException.class)
                            .hasMessageContaining(TS + limit[0]));
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void theJavaStackKeepsItsExactShapeWhenAFrontendIsConfigured() {
        withSection(TS).run(context -> {
            Map<String, Object> stack = context.getBean(
                    ar.edu.utn.frc.tup.p4.assessment.session.domain.ChallengeEnvironmentPort.class)
                    .stackOf(ar.edu.utn.frc.tup.p4.entities.AttemptEntity.builder().id("a-1").build());

            assertThat(stack.keySet()).containsExactly("schema_version", "toolchains", "services", "ports",
                    "network");
            assertThat(stack).containsEntry("schema_version", 1).containsEntry("services", List.of())
                    .containsEntry("ports", List.of());
            List<Map<String, Object>> toolchains = (List<Map<String, Object>>) stack.get("toolchains");
            assertThat(toolchains).hasSize(1);
            assertThat(toolchains.get(0).keySet()).containsExactly("alias", "image", "workdir", "kinds",
                    "limits");
            assertThat(toolchains.get(0)).containsEntry("alias", "maven")
                    .containsEntry("image", "maven@sha256:" + DIGEST).containsEntry("workdir", "/workspace")
                    .containsEntry("kinds", List.of("BUILD", "RUN", "TEST"));
            assertThat(stack.get("network")).isEqualTo(Map.of("egress", "ALLOWLIST", "hosts", List.of()));
        });
    }
}
