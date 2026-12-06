package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.ChallengeEnvironmentPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKindPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.PublishedCompositionPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentMisconfiguredException;
import ar.edu.utn.frc.tup.p4.composition.application.WebStackAvailabilityService;
import ar.edu.utn.frc.tup.p4.composition.application.WebStackContractReader;
import ar.edu.utn.frc.tup.p4.composition.application.WebStackSettings;
import ar.edu.utn.frc.tup.p4.composition.application.WebStackTemplateSources;
import ar.edu.utn.frc.tup.p4.composition.domain.WebStackContract;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A challenge created with a web stack delivers the toolchain whose folder holds the project the provisioning laid
 * out, the command the contract declares, its readiness probe and its published port, for C# and for Java alike.
 * A challenge without a stack keeps the stack it always had.
 */
class ConfiguredDeclaredStackTest {

    private static final String DIGEST = "sha256:" + "ab".repeat(32);

    private static final String JAVA = "app.assessment.stack.";

    private static final String CS = "app.assessment.stack.languages.csharp.";

    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";

    /** Folder the provisioning of a stack challenge moves the backend project to. */
    private static final String STACK_ROOT = "/workspace/components/api";

    /** Folder a composed challenge keeps its frontend project in. */
    private static final String FRONTEND_ROOT = "/workspace/frontend";

    @Configuration
    @Import(ConfiguredChallengeEnvironmentAdapter.class)
    static class Adapters {
    }

    private static WebStackContract contract() {
        try (InputStream in = ConfiguredDeclaredStackTest.class.getResourceAsStream("/fullstack/web-stacks-v1.json")) {
            return WebStackContractReader.parse(in.readAllBytes());
        } catch (IOException unreadable) {
            throw new IllegalStateException(unreadable);
        }
    }

    private static WebStackContract.Stack declared(String stackId) {
        return contract().stacks().stream().filter(stack -> stack.id().equals(stackId)).findFirst().orElseThrow();
    }

    private static WebStackAvailabilityService webStacks(Map<String, WebStackSettings> settings) {
        return webStacks(contract(), settings);
    }

    private static WebStackAvailabilityService webStacks(WebStackContract stackContract,
            Map<String, WebStackSettings> settings) {
        return new WebStackAvailabilityService(() -> stackContract, definition -> Optional.empty(),
                new WebStackTemplateSources(settings::get, (repository, commit, organization) -> List.of()),
                settings::get);
    }

    /** The bundled contract with the project root of one stack replaced, to exercise what the reader accepts. */
    private static WebStackContract withProjectRoot(String stackId, String projectRoot) {
        return new WebStackContract(WebStackContract.VERSION, contract().stacks().stream()
                .map(stack -> stack.id().equals(stackId)
                        ? new WebStackContract.Stack(stack.id(), stack.technologyId(), stack.framework(),
                                stack.persistence(), stack.mode(), projectRoot, stack.internalPort(), stack.commands(),
                                stack.readiness(), stack.openapiPath(), stack.swaggerUiPath(), stack.gradingProfile(),
                                stack.status())
                        : stack)
                .toList());
    }

    private static Map<String, WebStackSettings> allOn() {
        return Map.of("spring-boot", new WebStackSettings(true, "java21-spring", "org/t", SHA),
                "aspnet-core", new WebStackSettings(true, "dotnet10-mstest", "org/c", SHA),
                "aspnet-core-efcore-sqlite", new WebStackSettings(true, "dotnet10-mstest", "org/c", SHA));
    }

    private static AttemptEntity attempt(ProgrammingLanguage language, String stackId) {
        return attempt(language, stackId, true);
    }

    private static AttemptEntity attempt(ProgrammingLanguage language, String stackId, boolean componentsLayout) {
        ChallengeTypeEntity type = ChallengeTypeEntity.builder().id("type")
                .profile(ProfileEntity.builder().language(LanguageEntity.builder()
                        .id(language.name().toLowerCase(java.util.Locale.ROOT)).name(language.name()).build())
                        .build())
                .build();
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id("c-1").challengeType(type)
                .stackId(stackId).componentsLayout(componentsLayout).build();
        return AttemptEntity.builder().id("a-1").practicalChallenge(challenge).build();
    }

    private static ApplicationContextRunner deployment(Map<String, WebStackSettings> settings,
            FrontendKind kind) {
        return deployment(contract(), settings, kind);
    }

    private static ApplicationContextRunner deployment(WebStackContract stackContract,
            Map<String, WebStackSettings> settings, FrontendKind kind) {
        return new ApplicationContextRunner().withUserConfiguration(Adapters.class)
                .withBean(FrontendKindPort.class, () -> current -> kind)
                .withBean(PublishedCompositionPort.class, () -> current -> Optional.empty())
                .withBean(WebStackAvailabilityService.class, () -> webStacks(stackContract, settings))
                .withPropertyValues(JAVA + "toolchain-alias=maven", JAVA + "image=maven@" + DIGEST,
                        JAVA + "http-port=9999", CS + "toolchain-alias=dotnet", CS + "image=dotnet@" + DIGEST,
                        CS + "http-port=8080",
                        JAVA + "languages.javascript.toolchain-alias=node",
                        JAVA + "languages.javascript.image=node@" + DIGEST,
                        JAVA + "languages.typescript.toolchain-alias=node",
                        JAVA + "languages.typescript.image=node@" + DIGEST);
    }

    private static Map<String, Object> stackOf(ApplicationContext context, AttemptEntity attempt) {
        return context.getBean(ChallengeEnvironmentPort.class).stackOf(attempt);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> listOf(Map<String, Object> stack, String key) {
        return (List<Map<String, Object>>) stack.get(key);
    }

    @Test
    void anAspNetChallengeRunsItsServiceInTheComponentFolderWithTheContractCommand() {
        deployment(allOn(), FrontendKind.NONE).run(context -> {
            WebStackContract.Stack declared = declared("aspnet-core-efcore-sqlite");
            Map<String, Object> stack = stackOf(context, attempt(ProgrammingLanguage.CSHARP,
                    "aspnet-core-efcore-sqlite"));

            assertThat(stack).containsEntry("schema_version", 1).containsEntry("services", List.of());
            Map<String, Object> toolchain = listOf(stack, "toolchains").get(0);
            assertThat(toolchain).containsEntry("alias", "dotnet")
                    .containsEntry("workdir", STACK_ROOT)
                    .containsEntry("command", declared.commands().run())
                    .containsEntry("readiness", Map.of("kind", declared.readiness().kind(),
                            "path", declared.readiness().path(), "timeout_sec", declared.readiness().timeoutSec()))
                    .containsEntry("kinds", List.of("BUILD", "RUN", "TEST"));
            assertThat(listOf(stack, "ports")).containsExactly(Map.of("name", "http", "container_port", 8080,
                    "host_port", 8080, "protocol", "tcp", "toolchain", "dotnet"));
        });
    }

    @Test
    void aSpringChallengeRunsItsServiceInTheComponentFolderToo() {
        deployment(allOn(), FrontendKind.NONE).run(context -> {
            WebStackContract.Stack declared = declared("spring-boot");
            Map<String, Object> toolchain = listOf(stackOf(context, attempt(ProgrammingLanguage.JAVA,
                    "spring-boot")), "toolchains").get(0);

            assertThat(toolchain).containsEntry("alias", "maven").containsEntry("workdir", STACK_ROOT)
                    .containsEntry("command", declared.commands().run());
            assertThat(listOf(stackOf(context, attempt(ProgrammingLanguage.JAVA, "spring-boot")), "ports"))
                    .containsExactly(Map.of("name", "http", "container_port", 8080, "host_port", 8080,
                            "protocol", "tcp", "toolchain", "maven"));
        });
    }

    @Test
    void aChallengeWithoutAStackKeepsTheStackItAlwaysHad() {
        deployment(allOn(), FrontendKind.NONE).run(context -> {
            Map<String, Object> stack = stackOf(context, attempt(ProgrammingLanguage.CSHARP, null));
            Map<String, Object> toolchain = listOf(stack, "toolchains").get(0);

            assertThat(toolchain).containsEntry("workdir", "/workspace").doesNotContainKeys("command", "readiness");
            assertThat(listOf(stack, "ports")).isEmpty();
        });
    }

    @Test
    void aChallengeProvisionedBeforeTheMoveKeepsTheWorkdirTheDeploymentConfigures() {
        deployment(allOn(), FrontendKind.NONE).withPropertyValues(CS + "workdir=/app").run(context -> {
            Map<String, Object> toolchain = listOf(stackOf(context, attempt(ProgrammingLanguage.CSHARP,
                    "aspnet-core-efcore-sqlite", false)), "toolchains").get(0);

            // Rows provisioned before the projection moved keep their project where the deployment runs it.
            assertThat(toolchain).containsEntry("workdir", "/app");
        });
    }

    @Test
    void aContractProjectRootIsHonouredBelowTheComponent() {
        deployment(withProjectRoot("aspnet-core", "src/Exercise"), allOn(), FrontendKind.NONE).run(context -> {
            Map<String, Object> toolchain = listOf(stackOf(context, attempt(ProgrammingLanguage.CSHARP,
                    "aspnet-core")), "toolchains").get(0);

            assertThat(toolchain).containsEntry("workdir", STACK_ROOT + "/src/Exercise");
        });
    }

    @Test
    void aProjectRootThatCouldLeaveTheComponentIsRefused() {
        deployment(withProjectRoot("aspnet-core", "../escape"), allOn(), FrontendKind.NONE).run(context ->
                assertThatThrownBy(() -> stackOf(context, attempt(ProgrammingLanguage.CSHARP, "aspnet-core")))
                        .isInstanceOf(AssessmentMisconfiguredException.class)
                        .hasMessageContaining("project_root"));
    }

    @Test
    void aFrontendNextToTheStackRunsInItsOwnFolderAndPublishesItsPort() {
        deployment(allOn(), FrontendKind.ANGULAR).run(context -> {
            Map<String, Object> stack = stackOf(context, attempt(ProgrammingLanguage.CSHARP,
                    "aspnet-core-efcore-sqlite"));
            List<Map<String, Object>> toolchains = listOf(stack, "toolchains");

            assertThat(toolchains).extracting(toolchain -> toolchain.get("alias")).containsExactly("dotnet", "node");
            assertThat(toolchains.get(0)).containsEntry("workdir", STACK_ROOT);
            assertThat(toolchains.get(1)).containsEntry("workdir", FRONTEND_ROOT);
            assertThat(listOf(stack, "ports")).extracting(port -> port.get("name"))
                    .containsExactly("http", "frontend");
        });
    }

    @Test
    void aSpringChallengeWithAFrontendRunsBothProjectsInTheirOwnFolders() {
        deployment(allOn(), FrontendKind.ANGULAR).run(context -> {
            WebStackContract.Stack declared = declared("spring-boot");
            Map<String, Object> stack = stackOf(context, attempt(ProgrammingLanguage.JAVA, "spring-boot"));
            List<Map<String, Object>> toolchains = listOf(stack, "toolchains");

            // Java reads its own flat section, so this covers the branch that does not build a language adapter.
            assertThat(toolchains).extracting(toolchain -> toolchain.get("alias")).containsExactly("maven", "node");
            assertThat(toolchains.get(0)).containsEntry("workdir", STACK_ROOT)
                    .containsEntry("command", declared.commands().run())
                    .containsEntry("readiness", Map.of("kind", declared.readiness().kind(),
                            "path", declared.readiness().path(), "timeout_sec", declared.readiness().timeoutSec()));
            assertThat(toolchains.get(1)).containsEntry("workdir", FRONTEND_ROOT);
            assertThat(listOf(stack, "ports")).extracting(port -> port.get("name"))
                    .containsExactly("http", "frontend");
        });
    }

    @Test
    void aStackThisDeploymentCannotRunFailsClosedInsteadOfInventingOne() {
        deployment(Map.of("aspnet-core-efcore-sqlite",
                new WebStackSettings(false, "dotnet10-mstest", "org/c", SHA)), FrontendKind.NONE).run(context -> {
                    AttemptEntity attempt = attempt(ProgrammingLanguage.CSHARP, "aspnet-core-efcore-sqlite");

                    assertThatThrownBy(() -> stackOf(context, attempt))
                            .isInstanceOf(AssessmentMisconfiguredException.class)
                            .hasMessageContaining("aspnet-core-efcore-sqlite")
                            .hasMessageContaining("STACK_NOT_ENABLED");
                });
    }

    @Test
    void aStackThatIsNotInTheContractFailsClosed() {
        deployment(allOn(), FrontendKind.NONE).run(context -> {
            AttemptEntity attempt = attempt(ProgrammingLanguage.CSHARP, "aspnet-core-efcore-sqlite-v2");

            assertThatThrownBy(() -> stackOf(context, attempt))
                    .isInstanceOf(AssessmentMisconfiguredException.class)
                    .hasMessageContaining("challenge.stack_id")
                    .hasMessageContaining("aspnet-core-efcore-sqlite-v2");
        });
    }
}
