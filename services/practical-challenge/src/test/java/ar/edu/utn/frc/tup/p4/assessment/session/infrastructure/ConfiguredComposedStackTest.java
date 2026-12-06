package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.ChallengeEnvironmentPort;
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

import ar.edu.utn.frc.tup.p4.assessment.contract.JcsCanonicalizer;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The stack of an attempt whose challenge declares a frontend (S3-HU23-B): the Java toolchain first,
 * the frontend toolchain after it, and one network block for both.
 */
class ConfiguredComposedStackTest {

    private static final String DIGEST = "7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5";

    private static final String NODE_IMAGE = "node@sha256:" + DIGEST;

    private static final String JAVA = "app.assessment.stack.";

    private static final String TS = "app.assessment.stack.languages.typescript.";

    private static final String JS = "app.assessment.stack.languages.javascript.";

    private static final String CS = "app.assessment.stack.languages.csharp.";

    private static final AttemptEntity ATTEMPT = AttemptEntity.builder().id("a-1").build();

    private static final AttemptEntity CSHARP_ATTEMPT = attemptIn("CSHARP");

    /** The snapshot column is unbounded text; this is the size a stack with 20 long hosts must stay under. */
    private static final int MAX_SNAPSHOT_BYTES = 4096;

    @Configuration
    @Import(ConfiguredChallengeEnvironmentAdapter.class)
    static class Adapters {
    }

    private static ApplicationContextRunner runnerWith(FrontendKind kind) {
        return new ApplicationContextRunner().withUserConfiguration(Adapters.class)
                .withBean(FrontendKindPort.class, () -> attempt -> kind)
                .withPropertyValues(JAVA + "toolchain-alias=maven", JAVA + "image=maven@sha256:" + DIGEST);
    }

    private static ApplicationContextRunner angular() {
        return runnerWith(FrontendKind.ANGULAR).withPropertyValues(TS + "toolchain-alias=node",
                TS + "image=" + NODE_IMAGE);
    }

    private static Map<String, Object> stackOf(org.springframework.context.ApplicationContext context) {
        return context.getBean(ChallengeEnvironmentPort.class).stackOf(ATTEMPT);
    }

    private static Map<String, Object> stackOf(org.springframework.context.ApplicationContext context,
            AttemptEntity attempt) {
        return context.getBean(ChallengeEnvironmentPort.class).stackOf(attempt);
    }

    private static FrontendStackAvailabilityPort availabilityOf(
            org.springframework.context.ApplicationContext context) {
        return context.getBean(FrontendStackAvailabilityPort.class);
    }

    private static AttemptEntity attemptIn(String languageName) {
        LanguageEntity language = LanguageEntity.builder().name(languageName).build();
        ProfileEntity profile = ProfileEntity.builder().language(language).build();
        ChallengeTypeEntity type = ChallengeTypeEntity.builder().profile(profile).build();
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().challengeType(type).build();
        return AttemptEntity.builder().practicalChallenge(challenge).build();
    }

    private static ApplicationContextRunner csharp(FrontendKind kind) {
        return runnerWith(kind).withPropertyValues(CS + "toolchain-alias=dotnet",
                CS + "image=dotnet@sha256:" + DIGEST);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> toolchainsOf(Map<String, Object> stack) {
        return (List<Map<String, Object>>) stack.get("toolchains");
    }

    @Test
    void aChallengeWithoutFrontendKeepsTheSingleMavenToolchain() {
        runnerWith(FrontendKind.NONE).withPropertyValues(TS + "toolchain-alias=node", TS + "image=" + NODE_IMAGE)
                .run(context -> {
                    Map<String, Object> stack = stackOf(context);

                    assertThat(stack.keySet()).containsExactly("schema_version", "toolchains", "services",
                            "ports", "network");
                    assertThat(toolchainsOf(stack)).hasSize(1);
                    assertThat(stack.get("ports")).isEqualTo(List.of());
                    assertThat(toolchainsOf(stack).get(0)).containsEntry("alias", "maven");
                    assertThat(stack.get("network")).isEqualTo(Map.of("egress", "ALLOWLIST", "hosts", List.of()));
                });
    }

    @Test
    void aChallengeWithFrontendDeliversMavenFirstAndNodeAfterIt() {
        angular().run(context -> {
            Map<String, Object> stack = stackOf(context);

            assertThat(stack.keySet()).containsExactly("schema_version", "toolchains", "services", "ports",
                    "network");
            assertThat(stack).containsEntry("schema_version", 1).containsEntry("services", List.of());
            List<Map<String, Object>> toolchains = toolchainsOf(stack);
            assertThat(toolchains).extracting(toolchain -> toolchain.get("alias")).containsExactly("maven", "node");
            assertThat(toolchains.get(0)).containsEntry("image", "maven@sha256:" + DIGEST);
            // The frontend project of a composed challenge lives in frontend/, so the node toolchain runs there
            // and not at the repository root, where only the backend project is.
            assertThat(toolchains.get(1)).containsEntry("image", NODE_IMAGE).containsEntry("workdir",
                    "/workspace/frontend")
                    .containsEntry("kinds", List.of("BUILD", "RUN", "TEST"))
                    .containsEntry("limits", Map.of("cpus", 2, "memory_mb", 1024, "timeout_sec", 600, "pids", 512));
            assertThat(toolchains.get(1).keySet()).containsExactly("alias", "image", "workdir", "kinds", "limits");
        });
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> portsOf(Map<String, Object> stack) {
        return (List<Map<String, Object>>) stack.get("ports");
    }

    @Test
    void aChallengeWithFrontendDeclaresItsDevServerPortOnTheNodeToolchain() {
        Map<FrontendKind, Integer> expected = Map.of(FrontendKind.ANGULAR, 4200, FrontendKind.TYPESCRIPT, 5173,
                FrontendKind.JAVASCRIPT, 5173, FrontendKind.STATIC, 5173);
        for (Map.Entry<FrontendKind, Integer> entry : expected.entrySet()) {
            String section = entry.getKey().toolchainLanguage().orElseThrow() == ProgrammingLanguage.TYPESCRIPT
                    ? TS : JS;
            runnerWith(entry.getKey()).withPropertyValues(section + "toolchain-alias=node",
                    section + "image=" + NODE_IMAGE).run(context -> {
                        List<Map<String, Object>> ports = portsOf(stackOf(context));

                        assertThat(ports).as(entry.getKey().name()).hasSize(1);
                        assertThat(ports.get(0)).containsEntry("name", "frontend")
                                .containsEntry("container_port", entry.getValue())
                                .containsEntry("host_port", entry.getValue()).containsEntry("protocol", "tcp")
                                .containsEntry("toolchain", "node");
                        assertThat(ports.get(0).keySet()).containsExactly("name", "container_port", "host_port",
                                "protocol", "toolchain");
                    });
        }
    }

    @Test
    void javascriptAndStaticFrontendsReadTheJavascriptSection() {
        for (FrontendKind kind : List.of(FrontendKind.JAVASCRIPT, FrontendKind.STATIC)) {
            runnerWith(kind).withPropertyValues(JS + "toolchain-alias=node", JS + "image=" + NODE_IMAGE)
                    .run(context -> assertThat(toolchainsOf(stackOf(context)))
                            .extracting(toolchain -> toolchain.get("alias")).containsExactly("maven", "node"));
        }
    }

    @Test
    void theNetworkIsTheUnionOfBothConfigurationsWithoutRepeatedHosts() {
        angular().withPropertyValues(JAVA + "network.hosts=repo.maven.apache.org,Registry.npmjs.org",
                TS + "network.hosts=registry.npmjs.org,cdn.example.org").run(context ->
                assertThat(stackOf(context).get("network")).isEqualTo(Map.of("egress", "ALLOWLIST",
                        "hosts", List.of("repo.maven.apache.org", "Registry.npmjs.org", "cdn.example.org"))));
    }

    @Test
    void egressNoneSurvivesOnlyWhenBothConfigurationsDeclareIt() {
        angular().withPropertyValues(JAVA + "network.egress=NONE", TS + "network.egress=NONE").run(context ->
                assertThat(stackOf(context).get("network")).isEqualTo(Map.of("egress", "NONE", "hosts", List.of())));
        angular().withPropertyValues(JAVA + "network.egress=NONE", TS + "network.hosts=registry.npmjs.org")
                .run(context -> assertThat(stackOf(context).get("network")).isEqualTo(
                        Map.of("egress", "ALLOWLIST", "hosts", List.of("registry.npmjs.org"))));
        angular().withPropertyValues(TS + "network.egress=NONE", JAVA + "network.hosts=repo.maven.apache.org")
                .run(context -> assertThat(stackOf(context).get("network")).isEqualTo(
                        Map.of("egress", "ALLOWLIST", "hosts", List.of("repo.maven.apache.org"))));
    }

    @Test
    void aFrontendThatClosesTheNetworkCannotCarryHostsEither() {
        angular().withPropertyValues(TS + "network.egress=NONE", TS + "network.hosts=registry.npmjs.org")
                .run(context -> assertThatThrownBy(() -> stackOf(context))
                        .isInstanceOf(AssessmentMisconfiguredException.class)
                        .hasMessageContaining(TS + "network.hosts"));
    }

    @Test
    void anEgressPolicyOutsideTheContractOnTheFrontendAnswers503NamingTheSetting() {
        angular().withPropertyValues(TS + "network.egress=OPEN").run(context ->
                assertThatThrownBy(() -> stackOf(context)).isInstanceOf(AssessmentMisconfiguredException.class)
                        .hasMessageContaining(TS + "network.egress"));
    }

    @Test
    void hostsAreTrimmedAndTheFirstSpellingWinsWhenTheyRepeatAcrossConfigurations() {
        angular().withPropertyValues(JAVA + "network.hosts= Repo.Maven.Apache.Org ",
                TS + "network.hosts=repo.maven.apache.org,registry.npmjs.org").run(context ->
                assertThat(stackOf(context).get("network")).isEqualTo(Map.of("egress", "ALLOWLIST",
                        "hosts", List.of("Repo.Maven.Apache.Org", "registry.npmjs.org"))));
    }

    @Test
    void aFrontendWithoutItsSectionAnswers503NamingTheSetting() {
        runnerWith(FrontendKind.ANGULAR).run(context -> assertThatThrownBy(() -> stackOf(context))
                .isInstanceOf(AssessmentMisconfiguredException.class)
                .hasMessageContaining("app.assessment.stack.languages.typescript"));
    }

    @Test
    void aFrontendImageWithoutDigestAnswers503InsteadOfAPartialStack() {
        runnerWith(FrontendKind.ANGULAR).withPropertyValues(TS + "toolchain-alias=node", TS + "image=node:22")
                .run(context -> assertThatThrownBy(() -> stackOf(context))
                        .isInstanceOf(AssessmentMisconfiguredException.class)
                        .hasMessageContaining(TS + "image"));
    }

    @Test
    void aRepeatedAliasAnswers503() {
        angular().withPropertyValues(JAVA + "toolchain-alias=node").run(context ->
                assertThatThrownBy(() -> stackOf(context)).isInstanceOf(AssessmentMisconfiguredException.class)
                        .hasMessageContaining(TS + "toolchain-alias").hasMessageContaining("duplicate"));
    }

    @Test
    void aBlankHostInEitherConfigurationAnswers503NamingTheSetting() {
        angular().withPropertyValues(TS + "network.hosts=registry.npmjs.org,  ").run(context ->
                assertThatThrownBy(() -> stackOf(context)).isInstanceOf(AssessmentMisconfiguredException.class)
                        .hasMessageContaining(TS + "network.hosts"));
        angular().withPropertyValues(JAVA + "network.hosts= ,repo.maven.apache.org").run(context ->
                assertThatThrownBy(() -> stackOf(context)).isInstanceOf(AssessmentMisconfiguredException.class)
                        .hasMessageContaining(JAVA + "network.hosts"));
    }

    @Test
    void aHostWithWhitespaceOrAnIpAddressAnswers503NamingTheSetting() {
        for (String host : List.of("registry npmjs.org", "10.0.0.1", "192.168.1.20")) {
            angular().withPropertyValues(TS + "network.hosts=" + host).run(context ->
                    assertThatThrownBy(() -> stackOf(context)).isInstanceOf(AssessmentMisconfiguredException.class)
                            .hasMessageContaining(TS + "network.hosts"));
            angular().withPropertyValues(JAVA + "network.hosts=" + host).run(context ->
                    assertThatThrownBy(() -> stackOf(context)).isInstanceOf(AssessmentMisconfiguredException.class)
                            .hasMessageContaining(JAVA + "network.hosts"));
        }
    }

    @Test
    void aHostWhoseLastLabelIsNumericIsNotAHostnameOnAnyStack() {
        for (String host : List.of("2130706433", "1.2.3", "0x7f.1", "registry.123", "registry.0x1f")) {
            runnerWith(FrontendKind.NONE).withPropertyValues(JAVA + "network.hosts=" + host).run(context ->
                    assertThatThrownBy(() -> stackOf(context)).isInstanceOf(AssessmentMisconfiguredException.class)
                            .hasMessageContaining(JAVA + "network.hosts"));
            angular().withPropertyValues(TS + "network.hosts=" + host).run(context ->
                    assertThatThrownBy(() -> stackOf(context)).isInstanceOf(AssessmentMisconfiguredException.class)
                            .hasMessageContaining(TS + "network.hosts"));
        }
    }

    @Test
    void hostsWithDigitsOutsideTheLastLabelStillPass() {
        angular().withPropertyValues(JAVA + "network.hosts=node1.example.org,1password.com",
                TS + "network.hosts=10.example.org").run(context ->
                assertThat(stackOf(context).get("network")).isEqualTo(Map.of("egress", "ALLOWLIST",
                        "hosts", List.of("node1.example.org", "1password.com", "10.example.org"))));
    }

    @Test
    void theRealComposedStackSurvivesTheCanonicalSnapshotAndStaysSmall() {
        String longImage = "registry.example.org/team/" + "a".repeat(60) + "@sha256:" + DIGEST;
        String javaHosts = String.join(",", hosts("java"));
        String frontendHosts = String.join(",", hosts("front"));
        angular().withPropertyValues(JAVA + "image=" + longImage, TS + "image=" + longImage,
                JAVA + "network.hosts=" + javaHosts, TS + "network.hosts=" + frontendHosts,
                JAVA + "limits.cpus=8", JAVA + "limits.memory-mb=16384", JAVA + "limits.timeout-sec=3600",
                JAVA + "limits.pids=4096").run(context -> {
                    JsonMapper mapper = JsonMapper.builder().build();
                    JsonNode tree = mapper.valueToTree(stackOf(context));

                    byte[] snapshot = JcsCanonicalizer.canonicalize(tree);

                    assertThat(mapper.readTree(new String(snapshot, StandardCharsets.UTF_8))).isEqualTo(tree);
                    assertThat(tree.get("toolchains")).hasSize(2);
                    assertThat(tree.get("network").get("hosts")).hasSize(20);
                    assertThat(snapshot.length).isLessThan(MAX_SNAPSHOT_BYTES);
                });
    }

    private static List<String> hosts(String prefix) {
        return java.util.stream.IntStream.range(0, 10)
                .mapToObj(index -> prefix + "-" + index + ".region-" + "a".repeat(40) + ".example.org").toList();
    }

    @Test
    void aJavascriptOnlyChallengeKeepsItsSingleNodeToolchainWhateverTheFrontendKind() {
        var language = ar.edu.utn.frc.tup.p4.entities.LanguageEntity.builder().name("JAVASCRIPT").build();
        var profile = ar.edu.utn.frc.tup.p4.entities.ProfileEntity.builder().language(language).build();
        var type = ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity.builder().profile(profile).build();
        var challenge = ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity.builder().challengeType(type).build();
        AttemptEntity javascript = AttemptEntity.builder().practicalChallenge(challenge).build();
        angular().withPropertyValues(JS + "toolchain-alias=node", JS + "image=" + NODE_IMAGE).run(context ->
                assertThat(toolchainsOf(context.getBean(ChallengeEnvironmentPort.class).stackOf(javascript)))
                        .extracting(toolchain -> toolchain.get("alias")).containsExactly("node"));
    }

    @Test
    void aCsharpChallengeWithAFrontendDeliversDotnetFirstAndNodeAfterIt() {
        csharp(FrontendKind.ANGULAR).withPropertyValues(TS + "toolchain-alias=node", TS + "image=" + NODE_IMAGE,
                CS + "network.hosts=api.nuget.org", TS + "network.hosts=registry.npmjs.org").run(context -> {
                    Map<String, Object> stack = stackOf(context, CSHARP_ATTEMPT);

                    assertThat(stack.keySet()).containsExactly("schema_version", "toolchains", "services", "ports",
                            "network");
                    assertThat(stack).containsEntry("schema_version", 1).containsEntry("services", List.of());
                    assertThat(toolchainsOf(stack)).extracting(toolchain -> toolchain.get("alias"))
                            .containsExactly("dotnet", "node");
                    assertThat(portsOf(stack)).containsExactly(Map.of("name", "frontend", "container_port", 4200,
                            "host_port", 4200, "protocol", "tcp", "toolchain", "node"));
                    assertThat(stack.get("network")).isEqualTo(Map.of("egress", "ALLOWLIST",
                            "hosts", List.of("api.nuget.org", "registry.npmjs.org")));
                });
    }

    @Test
    void aCsharpChallengeClosesTheComposedNetworkOnlyWhenBothConfigurationsCloseIt() {
        csharp(FrontendKind.ANGULAR).withPropertyValues(TS + "toolchain-alias=node", TS + "image=" + NODE_IMAGE)
                .withPropertyValues(CS + "network.egress=NONE", TS + "network.egress=NONE").run(context ->
                        assertThat(stackOf(context, CSHARP_ATTEMPT).get("network")).isEqualTo(
                                Map.of("egress", "NONE", "hosts", List.of())));
        csharp(FrontendKind.ANGULAR).withPropertyValues(TS + "toolchain-alias=node", TS + "image=" + NODE_IMAGE,
                CS + "network.egress=NONE", TS + "network.hosts=registry.npmjs.org").run(context ->
                        assertThat(stackOf(context, CSHARP_ATTEMPT).get("network")).isEqualTo(
                                Map.of("egress", "ALLOWLIST", "hosts", List.of("registry.npmjs.org"))));
    }

    @Test
    void aCsharpChallengeWithAFrontendThatReadsTheJavascriptSectionAlsoComposes() {
        csharp(FrontendKind.JAVASCRIPT).withPropertyValues(JS + "toolchain-alias=node", JS + "image=" + NODE_IMAGE)
                .run(context -> assertThat(toolchainsOf(stackOf(context, CSHARP_ATTEMPT))).extracting(
                        toolchain -> toolchain.get("alias")).containsExactly("dotnet", "node"));
    }

    @Test
    void aCsharpChallengeWithoutAFrontendKeepsItsSingleDotnetToolchain() {
        csharp(FrontendKind.NONE).withPropertyValues(CS + "network.hosts=api.nuget.org").run(context -> {
            Map<String, Object> stack = stackOf(context, CSHARP_ATTEMPT);

            assertThat(toolchainsOf(stack)).extracting(toolchain -> toolchain.get("alias"))
                    .containsExactly("dotnet");
            assertThat(stack.get("ports")).isEqualTo(List.of());
            assertThat(stack.get("network")).isEqualTo(Map.of("egress", "ALLOWLIST",
                    "hosts", List.of("api.nuget.org")));
        });
    }

    @Test
    void csharpListsOnlyFrontendKindsWhoseComposedStackIsValid() {
        csharp(FrontendKind.NONE).run(context ->
                assertThat(availabilityOf(context).availableFrontendKinds(ProgrammingLanguage.CSHARP))
                        .containsExactly(FrontendKind.NONE));
        csharp(FrontendKind.NONE).withPropertyValues(TS + "toolchain-alias=node", TS + "image=" + NODE_IMAGE)
                .run(context -> assertThat(availabilityOf(context).availableFrontendKinds(ProgrammingLanguage.CSHARP))
                        .containsExactly(FrontendKind.NONE, FrontendKind.ANGULAR, FrontendKind.TYPESCRIPT));
        csharp(FrontendKind.NONE).withPropertyValues(JS + "toolchain-alias=node", JS + "image=" + NODE_IMAGE)
                .run(context -> assertThat(availabilityOf(context).availableFrontendKinds(ProgrammingLanguage.CSHARP))
                        .containsExactly(FrontendKind.NONE, FrontendKind.JAVASCRIPT, FrontendKind.STATIC));
    }

    @Test
    void aLanguageThatCannotCarryAFrontendStillListsOnlyNone() {
        csharp(FrontendKind.NONE).withPropertyValues(TS + "toolchain-alias=node", TS + "image=" + NODE_IMAGE,
                JS + "toolchain-alias=node", JS + "image=" + NODE_IMAGE).run(context -> {
                    assertThat(availabilityOf(context).availableFrontendKinds(ProgrammingLanguage.TYPESCRIPT))
                            .containsExactly(FrontendKind.NONE);
                    assertThat(availabilityOf(context).availableFrontendKinds(ProgrammingLanguage.JAVASCRIPT))
                            .containsExactly(FrontendKind.NONE);
                    assertThat(availabilityOf(context).availableFrontendKinds(ProgrammingLanguage.SQL))
                            .containsExactly(FrontendKind.NONE);
                });
    }

    @Test
    void theDefaultMemoryOfEachToolchainDependsOnItsAlias() {
        angular().run(context -> assertThat(toolchainsOf(stackOf(context)))
                .extracting(toolchain -> (Object) ((Map<?, ?>) toolchain.get("limits")).get("memory_mb"))
                .containsExactly(1536, 1024));
        csharp(FrontendKind.NONE).withPropertyValues(CS + "network.hosts=api.nuget.org").run(context ->
                assertThat(toolchainsOf(stackOf(context, CSHARP_ATTEMPT)))
                        .extracting(toolchain -> (Object) ((Map<?, ?>) toolchain.get("limits")).get("memory_mb"))
                        .containsExactly(1280));
    }

    @Test
    void anExplicitMemoryLimitWinsOverTheDefaultOfTheAlias() {
        angular().withPropertyValues(JAVA + "limits.memory-mb=3072", TS + "limits.memory-mb=2048")
                .run(context -> assertThat(toolchainsOf(stackOf(context)))
                        .extracting(toolchain -> (Object) ((Map<?, ?>) toolchain.get("limits")).get("memory_mb"))
                        .containsExactly(3072, 2048));
    }
}
