package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.ChallengeEnvironmentPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentMisconfiguredException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.MockChallengeEnvironmentAdapter;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The stack read from configuration: a valid configuration produces the CON-400 wire shape,
 * and a missing or invalid one fails closed with a 503-mapped exception.
 */
class ConfiguredChallengeEnvironmentAdapterTest {

    private static final AttemptEntity ATTEMPT = AttemptEntity.builder().id("a-1").build();

    private static final String DIGEST = "7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5";

    private static final String IMAGE = "maven@sha256:" + DIGEST;

    @Configuration
    @Import({MockChallengeEnvironmentAdapter.class, ConfiguredChallengeEnvironmentAdapter.class})
    static class Adapters {
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(Adapters.class);

    private ApplicationContextRunner valid() {
        return runner.withPropertyValues(
                "app.assessment.stack.toolchain-alias=maven",
                "app.assessment.stack.image=" + IMAGE);
    }

    @Test
    @SuppressWarnings("unchecked")
    void aValidConfigurationProducesTheCon400Stack() {
        valid().withPropertyValues(
                "app.assessment.stack.workdir=/work",
                "app.assessment.stack.kinds=BUILD,TEST",
                "app.assessment.stack.limits.cpus=4",
                "app.assessment.stack.limits.memory-mb=4096",
                "app.assessment.stack.limits.timeout-sec=300",
                "app.assessment.stack.limits.pids=256",
                "app.assessment.stack.network.egress=ALLOWLIST",
                "app.assessment.stack.network.hosts=repo.maven.apache.org,registry.npmjs.org").run(context -> {
                    ChallengeEnvironmentPort port = context.getBean(ChallengeEnvironmentPort.class);
                    Map<String, Object> stack = port.stackOf(ATTEMPT);

                    assertThat(stack).containsEntry("schema_version", 1)
                            .containsEntry("services", List.of()).containsEntry("ports", List.of());
                    Map<String, Object> toolchain = ((List<Map<String, Object>>) stack.get("toolchains")).get(0);
                    assertThat(toolchain).containsEntry("alias", "maven").containsEntry("image", IMAGE)
                            .containsEntry("workdir", "/work").containsEntry("kinds", List.of("BUILD", "TEST"))
                            .containsEntry("limits", Map.of("cpus", 4, "memory_mb", 4096, "timeout_sec", 300,
                                    "pids", 256));
                    assertThat(stack.get("network")).isEqualTo(Map.of("egress", "ALLOWLIST",
                            "hosts", List.of("repo.maven.apache.org", "registry.npmjs.org")));
                    assertThat(port.aiPolicyOf(ATTEMPT)).isEqualTo("SOCRATIC_TUTOR");
                });
    }

    @Test
    @SuppressWarnings("unchecked")
    void theOptionalSettingsDefaultToTheMockShape() {
        valid().run(context -> {
            Map<String, Object> stack = context.getBean(ChallengeEnvironmentPort.class).stackOf(ATTEMPT);
            Map<String, Object> toolchain = ((List<Map<String, Object>>) stack.get("toolchains")).get(0);
            assertThat(toolchain).containsEntry("workdir", "/workspace")
                    .containsEntry("kinds", List.of("BUILD", "RUN", "TEST"))
                    .containsEntry("limits", Map.of("cpus", 2, "memory_mb", 1536, "timeout_sec", 600, "pids", 512));
            assertThat(stack.get("network")).isEqualTo(Map.of("egress", "ALLOWLIST", "hosts", List.of()));
        });
    }

    @Test
    void withoutAnyConfigurationTheStackIsUnavailableInsteadOfInvented() {
        runner.run(context -> assertThatThrownBy(() -> context.getBean(ChallengeEnvironmentPort.class)
                .stackOf(ATTEMPT)).isInstanceOf(AssessmentUnavailableException.class)
                        .hasMessageContaining("app.assessment.stack.toolchain-alias is not configured"));
    }

    @Test
    void aMissingImageIsUnavailable() {
        runner.withPropertyValues("app.assessment.stack.toolchain-alias=maven",
                        "app.assessment.stack.image=")
                .run(context -> assertThatThrownBy(() -> context.getBean(ChallengeEnvironmentPort.class)
                        .stackOf(ATTEMPT)).isInstanceOf(AssessmentMisconfiguredException.class)
                                .hasMessageContaining("app.assessment.stack.image is not configured"));
    }

    @Test
    void anImageThatIsNotPinnedByAValidDigestIsUnavailable() {
        for (String image : List.of("maven:3.9", "maven", "maven@sha256:abc", "maven@sha256:" + "G".repeat(64),
                "maven@sha256:" + DIGEST.toUpperCase(java.util.Locale.ROOT), "@sha256:" + DIGEST,
                "maven@sha512:" + DIGEST, "sha256:" + DIGEST)) {
            runner.withPropertyValues("app.assessment.stack.toolchain-alias=maven",
                            "app.assessment.stack.image=" + image)
                    .run(context -> assertThatThrownBy(() -> context.getBean(ChallengeEnvironmentPort.class)
                            .stackOf(ATTEMPT)).as(image).isInstanceOf(AssessmentUnavailableException.class)
                                    .hasMessageContaining("app.assessment.stack.image is invalid"));
        }
    }

    @Test
    void aRegistryQualifiedImagePinnedByDigestIsAccepted() {
        runner.withPropertyValues("app.assessment.stack.toolchain-alias=maven",
                        "app.assessment.stack.image=ghcr.io/org/maven@sha256:" + DIGEST)
                .run(context -> assertThat(context.getBean(ChallengeEnvironmentPort.class).stackOf(ATTEMPT))
                        .containsKey("toolchains"));
    }

    @Test
    void valuesOutsideCon400AreUnavailable() {
        assertInvalid("app.assessment.stack.workdir=relative/path", "workdir");
        assertInvalid("app.assessment.stack.kinds=BUILD,DEPLOY", "kinds");
        assertInvalid("app.assessment.stack.kinds=BUILD,BUILD", "kinds");
        assertInvalid("app.assessment.stack.limits.cpus=0", "limits.cpus");
        assertInvalid("app.assessment.stack.limits.memory-mb=-1", "limits.memory-mb");
        assertInvalid("app.assessment.stack.network.egress=ANY", "network.egress");
        assertInvalid("app.assessment.stack.toolchain-alias=Not An Alias", "toolchain-alias");
    }

    @Test
    void limitsAboveTheirCeilingAreUnavailableNamingTheSetting() {
        assertInvalid("app.assessment.stack.limits.cpus=" + (ConfiguredChallengeEnvironmentAdapter.MAX_CPUS + 1),
                "limits.cpus");
        assertInvalid("app.assessment.stack.limits.memory-mb=10000000", "limits.memory-mb");
        assertInvalid("app.assessment.stack.limits.timeout-sec="
                + (ConfiguredChallengeEnvironmentAdapter.MAX_TIMEOUT_SEC + 1), "limits.timeout-sec");
        assertInvalid("app.assessment.stack.limits.pids=1000000", "limits.pids");
    }

    @Test
    void limitsExactlyAtTheirCeilingAreAccepted() {
        valid().withPropertyValues(
                "app.assessment.stack.limits.cpus=" + ConfiguredChallengeEnvironmentAdapter.MAX_CPUS,
                "app.assessment.stack.limits.memory-mb=" + ConfiguredChallengeEnvironmentAdapter.MAX_MEMORY_MB,
                "app.assessment.stack.limits.timeout-sec=" + ConfiguredChallengeEnvironmentAdapter.MAX_TIMEOUT_SEC,
                "app.assessment.stack.limits.pids=" + ConfiguredChallengeEnvironmentAdapter.MAX_PIDS)
                .run(context -> {
                    Map<String, Object> stack = context.getBean(ChallengeEnvironmentPort.class).stackOf(ATTEMPT);
                    Map<?, ?> toolchain = (Map<?, ?>) ((List<?>) stack.get("toolchains")).get(0);
                    assertThat(toolchain.get("limits")).isEqualTo(Map.of("cpus", 8, "memory_mb", 16_384,
                            "timeout_sec", 3_600, "pids", 4_096));
                });
    }

    @Test
    void noneEgressCannotCarryHosts() {
        valid().withPropertyValues("app.assessment.stack.network.egress=NONE",
                        "app.assessment.stack.network.hosts=repo.maven.apache.org")
                .run(context -> assertThatThrownBy(() -> context.getBean(ChallengeEnvironmentPort.class)
                        .stackOf(ATTEMPT)).hasMessageContaining("network.hosts"));
        valid().withPropertyValues("app.assessment.stack.network.egress=NONE").run(context ->
                assertThat(context.getBean(ChallengeEnvironmentPort.class).stackOf(ATTEMPT).get("network"))
                        .isEqualTo(Map.of("egress", "NONE", "hosts", List.of())));
    }

    @Test
    void aHostThatIsNotAPlainHostnameIsUnavailableNamingTheSetting() {
        for (String host : List.of("10.0.0.1", "192.168.1.20", "registry npmjs.org", "https://repo.maven.apache.org",
                "repo.maven.apache.org:443", "*.maven.org")) {
            assertInvalid("app.assessment.stack.network.hosts=" + host, "network.hosts");
        }
    }

    @Test
    void aHostThatIsNotAPlainHostnameOnTheJavascriptSectionIsUnavailableNamingTheSetting() {
        valid().withPropertyValues("app.assessment.stack.languages.javascript.toolchain-alias=node",
                "app.assessment.stack.languages.javascript.image=node@sha256:" + DIGEST,
                "app.assessment.stack.languages.javascript.network.hosts=10.0.0.1").run(context ->
                assertThatThrownBy(() -> context.getBean(ChallengeEnvironmentPort.class).stackOf(javascriptAttempt()))
                        .isInstanceOf(AssessmentMisconfiguredException.class)
                        .hasMessageContaining("app.assessment.stack.languages.javascript.network.hosts"));
    }

    @Test
    void plainHostnamesStillPassOnTheJavaOnlyStack() {
        valid().withPropertyValues("app.assessment.stack.network.hosts=repo.maven.apache.org,Registry.NPMJS.org",
                "app.assessment.stack.network.egress=ALLOWLIST").run(context ->
                assertThat(context.getBean(ChallengeEnvironmentPort.class).stackOf(ATTEMPT).get("network"))
                        .isEqualTo(Map.of("egress", "ALLOWLIST",
                                "hosts", List.of("repo.maven.apache.org", "Registry.NPMJS.org"))));
    }

    @Test
    void theApplicationStillStartsWithoutAnyStackConfiguration() {
        runner.run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    void exactlyOneEnvironmentBeanExistsInEachMode() {
        runner.run(context -> {
            assertThat(context.getBeansOfType(ChallengeEnvironmentPort.class)).hasSize(1);
            assertThat(context.getBean(ChallengeEnvironmentPort.class))
                    .isInstanceOf(ConfiguredChallengeEnvironmentAdapter.class);
        });
        runner.withPropertyValues("app.assessment.mock.enabled=true").run(context -> {
            assertThat(context.getBeansOfType(ChallengeEnvironmentPort.class)).hasSize(1);
            assertThat(context.getBean(ChallengeEnvironmentPort.class))
                    .isInstanceOf(MockChallengeEnvironmentAdapter.class);
        });
    }

    private void assertInvalid(String property, String setting) {
        valid().withPropertyValues(property).run(context -> assertThatThrownBy(
                () -> context.getBean(ChallengeEnvironmentPort.class).stackOf(ATTEMPT))
                        .isInstanceOf(AssessmentUnavailableException.class)
                        .hasMessageContaining("app.assessment.stack." + setting));
    }

    private static AttemptEntity javascriptAttempt() {
        var language = ar.edu.utn.frc.tup.p4.entities.LanguageEntity.builder().name("JAVASCRIPT").build();
        var profile = ar.edu.utn.frc.tup.p4.entities.ProfileEntity.builder().language(language).build();
        var type = ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity.builder().profile(profile).build();
        var challenge = ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity.builder().challengeType(type).build();
        return AttemptEntity.builder().practicalChallenge(challenge).build();
    }

    @Test
    @SuppressWarnings("unchecked")
    void csharpStackUsesExplicitDotnetAliasWithoutNodePreviewOrMavenFallback() {
        var language = ar.edu.utn.frc.tup.p4.entities.LanguageEntity.builder().name("CSHARP").build();
        var profile = ar.edu.utn.frc.tup.p4.entities.ProfileEntity.builder().language(language).build();
        var type = ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity.builder().profile(profile).build();
        var challenge = ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity.builder().challengeType(type).build();
        var attempt = AttemptEntity.builder().practicalChallenge(challenge).build();
        assertThatThrownBy(() -> new MockChallengeEnvironmentAdapter().stackOf(attempt))
                .isInstanceOf(AssessmentMisconfiguredException.class);
        valid().withPropertyValues("app.assessment.stack.languages.csharp.toolchain-alias=dotnet",
                "app.assessment.stack.languages.csharp.image=dotnet@sha256:" + DIGEST,
                "app.assessment.stack.languages.csharp.network.egress=NONE").run(context -> {
                    var stack = context.getBean(ChallengeEnvironmentPort.class).stackOf(attempt);
                    var entries = (List<Map<String, Object>>) stack.get("toolchains");
                    assertThat(entries).hasSize(1);
                    assertThat(entries.getFirst()).containsEntry("alias", "dotnet");
                    assertThat(stack.get("ports")).isEqualTo(List.of());
                    assertThat(stack.toString()).doesNotContain("maven", "node");
                });
        valid().run(context -> assertThatThrownBy(() -> context.getBean(ChallengeEnvironmentPort.class).stackOf(attempt))
                .isInstanceOf(AssessmentMisconfiguredException.class).hasMessageContaining("languages.csharp"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void javascriptUsesItsOwnNodeStackWithoutChangingJava() {
        valid().withPropertyValues("app.assessment.stack.languages.javascript.toolchain-alias=node",
                "app.assessment.stack.languages.javascript.image=node@sha256:" + DIGEST,
                "app.assessment.stack.languages.javascript.network.hosts=registry.npmjs.org").run(context -> {
                    var port = context.getBean(ChallengeEnvironmentPort.class);
                    var stack = port.stackOf(javascriptAttempt());
                    var toolchain = ((List<Map<String, Object>>) stack.get("toolchains")).get(0);
                    assertThat(toolchain).containsEntry("alias", "node").containsEntry("image", "node@sha256:" + DIGEST);
                    assertThat(stack.get("network")).isEqualTo(Map.of("egress", "ALLOWLIST",
                            "hosts", List.of("registry.npmjs.org")));
                    assertThat(stack.get("ports")).isEqualTo(List.of(Map.of("name", "frontend",
                            "container_port", 5173, "host_port", 5173, "protocol", "tcp", "toolchain", "node")));
                    assertThat(port.stackOf(ATTEMPT).toString()).contains("maven");
                });
    }

    @Test
    void javascriptFailsClosedWithoutSettingsEvenWhenJavaIsConfigured() {
        valid().run(context -> assertThatThrownBy(() -> context.getBean(ChallengeEnvironmentPort.class)
                .stackOf(javascriptAttempt())).isInstanceOf(AssessmentMisconfiguredException.class)
                .hasMessageContaining("app.assessment.stack.languages.javascript"));
        valid().withPropertyValues("app.assessment.stack.languages.javascript.toolchain-alias=node",
                "app.assessment.stack.languages.javascript.image=node:22").run(context ->
                assertThatThrownBy(() -> context.getBean(ChallengeEnvironmentPort.class).stackOf(javascriptAttempt()))
                        .isInstanceOf(AssessmentMisconfiguredException.class)
                        .hasMessageContaining("app.assessment.stack.languages.javascript.image"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void theDevelopmentMockDeliversTheSameComposedStackForJavaAndJavaScript() {
        var mock = new MockChallengeEnvironmentAdapter();
        var stack = mock.stackOf(javascriptAttempt());
        var toolchains = (List<Map<String, Object>>) stack.get("toolchains");
        assertThat(toolchains).extracting(toolchain -> toolchain.get("alias")).containsExactly("maven", "node");
        assertThat(toolchains.get(1)).containsEntry("alias", "node")
                .containsEntry("image", MockChallengeEnvironmentAdapter.NODE_IMAGE);
        assertThat(stack).isEqualTo(mock.stackOf(ATTEMPT));
        assertThat(stack.get("services")).isEqualTo(List.of());
        assertThat(stack.get("ports")).isEqualTo(List.of(Map.of("name", "frontend", "container_port", 4200,
                "host_port", 4200, "protocol", "tcp", "toolchain", "node")));
    }


    @Test
    void malformedLanguageLimitsAndAWrongAliasFailClosed() {
        valid().withPropertyValues("app.assessment.stack.languages.javascript.toolchain-alias=node",
                "app.assessment.stack.languages.javascript.image=node@sha256:" + DIGEST,
                "app.assessment.stack.languages.javascript.limits.cpus=invalid").run(context ->
                assertThatThrownBy(() -> context.getBean(ChallengeEnvironmentPort.class).stackOf(javascriptAttempt()))
                        .isInstanceOf(AssessmentMisconfiguredException.class)
                        .hasMessageContaining("app.assessment.stack.languages.javascript"));
        valid().withPropertyValues("app.assessment.stack.languages.javascript.toolchain-alias=maven",
                "app.assessment.stack.languages.javascript.image=node@sha256:" + DIGEST).run(context ->
                assertThatThrownBy(() -> context.getBean(ChallengeEnvironmentPort.class).stackOf(javascriptAttempt()))
                        .isInstanceOf(AssessmentMisconfiguredException.class)
                        .hasMessageContaining("app.assessment.stack.languages.javascript.toolchain-alias"));
    }

    @Test
    void aiPolicyReflectsAttemptLlmPermission() {
        valid().run(context -> {
            ChallengeEnvironmentPort port = context.getBean(ChallengeEnvironmentPort.class);
            AttemptEntity allowed = AttemptEntity.builder().id("a-allowed").llmAllowed(true).build();
            AttemptEntity denied = AttemptEntity.builder().id("a-denied").llmAllowed(false).build();

            assertThat(port.aiPolicyOf(allowed)).isEqualTo(ConfiguredChallengeEnvironmentAdapter.SOCRATIC_TUTOR);
            assertThat(port.aiPolicyOf(denied)).isEqualTo(ConfiguredChallengeEnvironmentAdapter.NONE);
            assertThat(port.aiPolicyOf(null)).isEqualTo(ConfiguredChallengeEnvironmentAdapter.NONE);
        });
    }

}
