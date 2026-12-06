package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKindPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendStackAvailabilityPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentMisconfiguredException;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.application.port.BaseTemplateResolver;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ResolvedBaseTemplate;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Verifies the shipped Java frontend configuration with a deployed JavaScript Node image. */
class CompositeFrontendConfigurationTest {

    private static final String DIGEST = "7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5";

    private static final String NODE_IMAGE = "node@sha256:" + DIGEST;

    @Configuration(proxyBeanMethods = false)
    @Import(ConfiguredChallengeEnvironmentAdapter.class)
    static class Wiring {
    }

    private final ApplicationContextRunner configured = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(Wiring.class)
            .withPropertyValues("app.assessment.stack.toolchain-alias=maven",
                    "app.assessment.stack.image=maven@sha256:" + DIGEST,
                    "app.assessment.stack.languages.javascript.toolchain-alias=node",
                    "app.assessment.stack.languages.javascript.image=" + NODE_IMAGE);

    private ApplicationContextRunner withYamlHosts() {
        return configured.withPropertyValues("spring.config.import=classpath:composite-frontend-hosts.yml")
                .withBean(FrontendKindPort.class, () -> attempt -> FrontendKind.ANGULAR);
    }

    @Test
    void javaCatalogOffersEveryFrontendWhenTheNodeImageIsConfigured() {
        configured.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(FrontendStackAvailabilityPort.class)
                    .availableFrontendKinds(ProgrammingLanguage.JAVA))
                    .containsExactly(FrontendKind.values());
            ConfiguredChallengeEnvironmentAdapter adapter =
                    context.getBean(ConfiguredChallengeEnvironmentAdapter.class);
            assertThat(adapter.frontendToolchainOf(FrontendKind.ANGULAR).orElseThrow())
                    .containsEntry("image", NODE_IMAGE);
            assertThat(adapter.frontendToolchainOf(FrontendKind.TYPESCRIPT).orElseThrow())
                    .containsEntry("image", NODE_IMAGE);
        });
    }

    @Test
    void eachFrontendResolvesItsPinnedCompositeTemplate() {
        configured.run(context -> {
            BaseTemplateResolver resolver = new BaseTemplateResolver(context.getEnvironment());
            assertTemplate(resolver, FrontendKind.ANGULAR,
                    "Plataforma-Unificada-TPI/base-template-java-angular",
                    "adf8a365d58dfd577eb287cebcd34d536cfd3e3f");
            assertTemplate(resolver, FrontendKind.TYPESCRIPT,
                    "Plataforma-Unificada-TPI/base-template-java-typescript",
                    "40e347eef51ab4354c9acd2f845599819856655b");
            assertTemplate(resolver, FrontendKind.JAVASCRIPT,
                    "Plataforma-Unificada-TPI/base-template-java-javascript",
                    "1094227e80e73eb9fbd4d2eed1ed0150ab61b63c");
            assertTemplate(resolver, FrontendKind.STATIC,
                    "Plataforma-Unificada-TPI/base-template-java-static",
                    "135da4d6991eaeccb8fb350082090f8722d9056a");
        });
    }

    @Test
    void eachCSharpFrontendResolvesItsPinnedCompositeTemplate() {
        configured.run(context -> {
            BaseTemplateResolver resolver = new BaseTemplateResolver(context.getEnvironment());
            // The angular and static pins are the heads that already carry the tests branch lineage.
            assertCSharpTemplate(resolver, FrontendKind.ANGULAR, "base-template-csharp-angular",
                    "550369b6bd6fd2c7e591908509abcd8d7eb16a3f");
            assertCSharpTemplate(resolver, FrontendKind.TYPESCRIPT, "base-template-csharp-typescript",
                    "6ba2b78aac97774c75bd7b3ca4fb2c7c56c3184f");
            assertCSharpTemplate(resolver, FrontendKind.JAVASCRIPT, "base-template-csharp-javascript",
                    "c6651482efc522b2a1439d9d5f5047f105d0dbac");
            assertCSharpTemplate(resolver, FrontendKind.STATIC, "base-template-csharp-static",
                    "c6276a78a74edfb0ea65642ae7fde8a4903ce178");
        });
    }

    @Test
    void typescriptInheritsJavascriptHostsBoundFromAnIndexedYamlList() {
        withYamlHosts().run(context -> {
            assertThat(context).hasNotFailed();
            List<String> javascriptHosts = Binder.get(context.getEnvironment())
                    .bind("app.assessment.stack.languages.javascript.network.hosts",
                            Bindable.listOf(String.class))
                    .orElseThrow(() -> new AssertionError("JavaScript hosts were not bound"));
            Map<String, Object> stack = context.getBean(ConfiguredChallengeEnvironmentAdapter.class)
                    .stackOf(AttemptEntity.builder().id("attempt-1").build());

            assertThat(javascriptHosts).containsExactly("registry.npmjs.org", "api.example.org");
            assertThat(stack.get("network")).isEqualTo(Map.of("egress", "ALLOWLIST", "hosts", javascriptHosts));
        });
    }

    @Test
    void explicitTypescriptHostsOverrideTheJavascriptYamlList() {
        withYamlHosts().withPropertyValues(
                "app.assessment.stack.languages.typescript.network.hosts[0]=typescript.example.org")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    Map<String, Object> stack = context.getBean(ConfiguredChallengeEnvironmentAdapter.class)
                            .stackOf(AttemptEntity.builder().id("attempt-2").build());

                    assertThat(stack.get("network")).isEqualTo(Map.of("egress", "ALLOWLIST",
                            "hosts", List.of("typescript.example.org")));
                });
    }

    @Test
    void explicitlyEmptyTypescriptHostsDoNotInheritJavascriptHosts() {
        withYamlHosts().withPropertyValues(
                "app.assessment.stack.languages.typescript.network.hosts=")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    Map<String, Object> stack = context.getBean(ConfiguredChallengeEnvironmentAdapter.class)
                            .stackOf(AttemptEntity.builder().id("attempt-3").build());

                    assertThat(stack.get("network")).isEqualTo(Map.of("egress", "ALLOWLIST",
                            "hosts", List.of()));
                });
    }

    @Test
    void standaloneTypescriptDoesNotInheritJavascriptHosts() {
        withYamlHosts().run(context -> {
            Map<String, Object> stack = context.getBean(ConfiguredChallengeEnvironmentAdapter.class)
                    .stackOf(typescriptAttempt());

            assertThat(stack.get("network")).isEqualTo(Map.of("egress", "ALLOWLIST", "hosts", List.of()));
        });
    }

    @Test
    void closedTypescriptNetworkDoesNotInheritJavascriptHosts() {
        withYamlHosts().withPropertyValues("app.assessment.stack.languages.typescript.network.egress=NONE")
                .run(context -> {
                    ConfiguredChallengeEnvironmentAdapter adapter =
                            context.getBean(ConfiguredChallengeEnvironmentAdapter.class);
                    Map<String, Object> stack = adapter.stackOf(AttemptEntity.builder().id("attempt-closed").build());

                    assertThat(stack.get("network")).isEqualTo(Map.of("egress", "ALLOWLIST", "hosts", List.of()));
                    assertThat(adapter.availableFrontendKinds(ProgrammingLanguage.JAVA))
                            .containsExactly(FrontendKind.values());
                });
    }

    @Test
    void absentTypescriptNetworkReachesConfigurationValidation() {
        StackProperties selected = new StackProperties("node", NODE_IMAGE, "/workspace", List.of("BUILD"),
                new StackProperties.Limits(2, 2048, 600, 512), null, List.of());
        ConfiguredChallengeEnvironmentAdapter adapter = new ConfiguredChallengeEnvironmentAdapter(selected);

        StackProperties inherited = adapter.inheritJavascriptHosts(selected,
                "app.assessment.stack.languages.typescript");

        assertThat(inherited.network().egress()).isNull();
        assertThatThrownBy(() -> new ConfiguredChallengeEnvironmentAdapter(inherited)
                .stackOf(AttemptEntity.builder().id("attempt-missing-network").build()))
                .isInstanceOf(AssessmentMisconfiguredException.class)
                .hasMessageContaining("app.assessment.stack.network.egress");
    }

    private static AttemptEntity typescriptAttempt() {
        LanguageEntity language = LanguageEntity.builder().name("TYPESCRIPT").build();
        ProfileEntity profile = ProfileEntity.builder().language(language).build();
        ChallengeTypeEntity type = ChallengeTypeEntity.builder().profile(profile).build();
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().challengeType(type).build();
        return AttemptEntity.builder().id("attempt-typescript").practicalChallenge(challenge).build();
    }

    private static void assertCSharpTemplate(BaseTemplateResolver resolver, FrontendKind kind,
            String repository, String commitSha) {
        assertThat(resolver.resolve(null, null, "org/java", "java-sha", ProgrammingLanguage.CSHARP, kind))
                .isEqualTo(new ResolvedBaseTemplate("Plataforma-Unificada-TPI/" + repository, commitSha));
    }

    private static void assertTemplate(BaseTemplateResolver resolver, FrontendKind kind,
            String repository, String commitSha) {
        assertThat(resolver.resolve(null, null, "org/java", "java-sha", ProgrammingLanguage.JAVA, kind))
                .isEqualTo(new ResolvedBaseTemplate(repository, commitSha));
    }
}
