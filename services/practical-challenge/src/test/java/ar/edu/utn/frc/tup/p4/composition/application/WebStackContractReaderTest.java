package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.domain.InvalidCompositionException;
import ar.edu.utn.frc.tup.p4.composition.domain.WebStackContract;
import ar.edu.utn.frc.tup.p4.composition.domain.WebStackContract.Stack;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class WebStackContractReaderTest {

    /** Same digest is pinned by the Sandbox contract test: a drift in one copy fails in its repository. */
    static final String FIXTURE_SHA256 = "fbd6c74ae50f020eb594489cdc689532b3f13fc00420b84b5a54ab552ea00f7f";

    private static String fixture() {
        try (InputStream stream = WebStackContractReaderTest.class
                .getResourceAsStream("/fullstack/web-stacks-v1.json")) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException unreadable) {
            throw new IllegalStateException(unreadable);
        }
    }

    private static WebStackContract parsed() {
        return WebStackContractReader.parse(fixture().getBytes(StandardCharsets.UTF_8));
    }

    /** The published contract plus a frontend stack this build cannot run yet. */
    private static String withAnAngularStack() {
        return fixture().replace("\n  ]\n}", ",\n    {\"id\": \"angular-ui\", \"technology_id\": \"angular\","
                + " \"framework\": \"none\", \"persistence\": \"none\", \"mode\": \"BROWSER_DEV_SERVER\","
                + " \"grading_profile\": \"node20-vitest\", \"status\": \"PLANNED\"}\n  ]\n}");
    }

    private static String codeOf(String text) {
        Throwable failure = catchThrowable(() -> WebStackContractReader.parse(text.getBytes(StandardCharsets.UTF_8)));
        assertThat(failure).isInstanceOf(InvalidCompositionException.class);
        return ((InvalidCompositionException) failure).getDiagnostics().get(0).code();
    }

    private static String sha256(String text) throws NoSuchAlgorithmException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(text.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void fixtureIsPinnedByDigest() throws Exception {
        assertThat(sha256(fixture())).isEqualTo(FIXTURE_SHA256);
    }

    @Test
    void theAspNetStacksCarrySelfSufficientCommands() {
        WebStackContract contract = parsed();
        for (String id : List.of("aspnet-core", "aspnet-core-efcore-sqlite")) {
            Stack stack = contract.stacks().stream().filter(item -> item.id().equals(id)).findFirst()
                    .orElseThrow(() -> new AssertionError("the contract must declare " + id));
            // A challenge workspace arrives without obj/ and the container has no network: each command restores.
            assertThat(stack.commands().build()).containsExactly("dotnet", "build");
            assertThat(stack.commands().test()).containsExactly("dotnet", "test");
            // `dotnet run` does not resolve the template's Exercise.slnx, so the project is named.
            assertThat(stack.commands().run()).containsExactly("dotnet", "run", "--project", "src/Exercise",
                    "--urls", "http://0.0.0.0:8080");
        }
    }

    @Test
    void theScriptConsoleStacksAreResolvableAndKeepTheFrontendStacksApart() {
        WebStackContract contract = parsed();

        for (String id : List.of("javascript-console", "typescript-console")) {
            Stack stack = contract.stacks().stream().filter(item -> item.id().equals(id)).findFirst()
                    .orElseThrow(() -> new AssertionError("the contract must declare " + id));
            assertThat(stack.mode()).as(id).isEqualTo("CONSOLE");
            assertThat(stack.gradingProfile()).as(id).isEqualTo("node22-vitest");
            assertThat(stack.framework()).as(id).isEqualTo("none");
            assertThat(stack.persistence()).as(id).isEqualTo("none");
            assertThat(WebStackContractReader.isResolvable(stack)).as(id).isTrue();
        }
        assertThat(contract.stacks().stream().filter(item -> item.technologyId().equals("javascript")
                && item.framework().equals("none")).map(Stack::mode).toList())
                .containsExactlyInAnyOrder("BROWSER_DEV_SERVER", "CONSOLE");
    }

    @Test
    void acceptsTheSupportedCombinations() {
        WebStackContract contract = parsed();

        assertThat(contract.stacks()).hasSize(10);
        assertThat(contract.find("java", "spring_boot", "none")).isPresent();
        assertThat(contract.find("java", "spring_boot", "jpa_h2")).isPresent();
        assertThat(contract.find("csharp", "aspnet_core", "none")).isPresent();
        assertThat(contract.find("csharp", "aspnet_core", "efcore_sqlite")).isPresent();
    }

    @Test
    void preservesTheLegacyConsoleStacks() {
        WebStackContract contract = parsed();

        Stack java = contract.find("java", "none", "none").orElseThrow();
        Stack csharp = contract.find("csharp", "none", "none").orElseThrow();
        assertThat(java.mode()).isEqualTo("CONSOLE");
        assertThat(java.status()).isEqualTo(WebStackContract.STATUS_LEGACY);
        assertThat(java.gradingProfile()).isEqualTo("java21-junit");
        assertThat(java.commands()).isNull();
        assertThat(csharp.mode()).isEqualTo("CONSOLE");
        assertThat(csharp.gradingProfile()).isEqualTo("dotnet10-mstest");
        assertThat(csharp.internalPort()).isNull();
    }

    @Test
    void webStacksArePlannedAndDeclareTheWholeRuntimeContract() {
        WebStackContract contract = parsed();

        Stack spring = contract.find("java", "spring_boot", "none").orElseThrow();
        assertThat(spring.status()).isEqualTo(WebStackContract.STATUS_PLANNED);
        assertThat(spring.commands().run()).containsExactly("mvn", "-B", "spring-boot:run");
        assertThat(spring.readiness().path()).isEqualTo("/actuator/health");
        assertThat(spring.openapiPath()).isNotEqualTo(spring.swaggerUiPath());
        Stack aspnet = contract.find("csharp", "aspnet_core", "efcore_sqlite").orElseThrow();
        assertThat(aspnet.commands().run()).contains("--urls", "http://0.0.0.0:8080");
    }

    @Test
    void aSpringStackRunsTheSpringProfileAndTheConsoleStackKeepsThePlainJavaOne() {
        WebStackContract contract = parsed();

        assertThat(contract.find("java", "spring_boot", "none").orElseThrow().gradingProfile())
                .isEqualTo("java21-spring");
        assertThat(contract.find("java", "spring_boot", "jpa_h2").orElseThrow().gradingProfile())
                .isEqualTo("java21-spring");
        assertThat(contract.find("java", "none", "none").orElseThrow().gradingProfile())
                .isEqualTo("java21-junit");
    }

    @Test
    void rejectsAProfileThatDoesNotRunTheFrameworkOfTheStack() {
        String springWithThePlainProfile = fixture().replace(
                "\"grading_profile\": \"java21-spring\", \"status\": \"PLANNED\"",
                "\"grading_profile\": \"java21-junit\", \"status\": \"PLANNED\"");
        String consoleWithTheSpringProfile = fixture().replace(
                "\"mode\": \"CONSOLE\", \"grading_profile\": \"java21-junit\"",
                "\"mode\": \"CONSOLE\", \"grading_profile\": \"java21-spring\"");

        assertThat(codeOf(springWithThePlainProfile)).isEqualTo("STACK_PROFILE_MISMATCH");
        assertThat(codeOf(consoleWithTheSpringProfile)).isEqualTo("STACK_PROFILE_MISMATCH");
    }

    @Test
    void unsupportedCombinationsAreNotFoundAndNotSubstituted() {
        WebStackContract contract = parsed();

        assertThat(contract.find("java", "aspnet_core", "none")).isEmpty();
        assertThat(contract.find("csharp", "spring_boot", "none")).isEmpty();
        assertThat(contract.find("java", "spring_boot", "efcore_sqlite")).isEmpty();
        assertThat(contract.find("csharp", "aspnet_core", "jpa_h2")).isEmpty();
        assertThat(contract.find("java", "none", "jpa_h2")).isEmpty();
    }

    @Test
    void aNewStackThisBuildCannotResolveIsReadInsteadOfBreakingStartup() {
        WebStackContract contract = WebStackContractReader.parse(withAnAngularStack().getBytes(
                StandardCharsets.UTF_8));

        // The frontend stack is published by the contract before this build can run it: it reads, it is kept.
        assertThat(contract.stacks()).hasSize(11);
        Stack angular = contract.stacks().stream().filter(item -> item.id().equals("angular-ui")).findFirst()
                .orElseThrow();
        assertThat(angular.technologyId()).isEqualTo("angular");
        assertThat(angular.mode()).isEqualTo("BROWSER_DEV_SERVER");
        assertThat(angular.gradingProfile()).isEqualTo("node20-vitest");
        assertThat(WebStackContractReader.isResolvable(angular)).isFalse();
        // Every stack that was already published reads exactly as before.
        Stack spring = contract.find("java", "spring_boot", "none").orElseThrow();
        assertThat(spring.commands().run()).containsExactly("mvn", "-B", "spring-boot:run");
        assertThat(spring.readiness().path()).isEqualTo("/actuator/health");
        assertThat(spring.internalPort()).isEqualTo(8080);
        assertThat(spring.gradingProfile()).isEqualTo("java21-spring");
        assertThat(contract.find("java", "none", "none").orElseThrow().gradingProfile()).isEqualTo("java21-junit");
        assertThat(contract.find("csharp", "aspnet_core", "none").orElseThrow().status())
                .isEqualTo(WebStackContract.STATUS_PLANNED);
    }

    @Test
    void aStructurallyInvalidNewStackIsStillRefused() {
        String frontendWithAPort = withAnAngularStack().replace("\"mode\": \"BROWSER_DEV_SERVER\"",
                "\"mode\": \"BROWSER_DEV_SERVER\", \"internal_port\": 8080");
        String missingMode = fixture().replace("\"mode\": \"CONSOLE\", \"grading_profile\": \"java21-junit\"",
                "\"grading_profile\": \"java21-junit\"");

        assertThat(codeOf(frontendWithAPort)).isEqualTo("STACK_RUNTIME_INCOMPLETE");
        assertThat(codeOf(missingMode)).isEqualTo("STACK_DOCUMENT_INVALID");
    }

    @Test
    void combinationsThisBuildDoesNotRunAreReadButNotResolvable() {
        WebStackContract unknownFramework = WebStackContractReader.parse(
                fixture().replace("\"spring_boot\"", "\"quarkus\"").getBytes(StandardCharsets.UTF_8));
        WebStackContract unknownPersistence = WebStackContractReader.parse(
                fixture().replace("\"jpa_h2\"", "\"postgres\"").getBytes(StandardCharsets.UTF_8));

        assertThat(unknownFramework.find("java", "quarkus", "none")).isPresent();
        assertThat(WebStackContractReader.isResolvable(unknownFramework.find("java", "quarkus", "none")
                .orElseThrow())).isFalse();
        assertThat(unknownPersistence.find("java", "spring_boot", "postgres")).isPresent();
        assertThat(WebStackContractReader.isResolvable(unknownPersistence.find("java", "spring_boot", "postgres")
                .orElseThrow())).isFalse();
        // The combinations that were already published stay resolvable.
        assertThat(WebStackContractReader.isResolvable(parsed().find("csharp", "aspnet_core", "efcore_sqlite")
                .orElseThrow())).isTrue();
    }

    @Test
    void rejectsAReadinessProbeThisDeploymentCannotRun() {
        assertThat(codeOf(fixture().replace("{\"kind\": \"HTTP\"", "{\"kind\": \"GRPC\"")))
                .isEqualTo("STACK_CAPABILITY_UNKNOWN");
    }

    @Test
    void rejectsALifecycleStateTheContractDoesNotDefine() {
        assertThat(codeOf(fixture().replace("\"status\": \"LEGACY\"", "\"status\": \"RETIRED\"")))
                .isEqualTo("STACK_CAPABILITY_UNKNOWN");
    }

    @Test
    void aModeThatIsNotAServiceCannotDeclareOne() {
        assertThat(codeOf(fixture().replace("\"HTTP_SERVICE\"", "\"WORKER\"")))
                .isEqualTo("STACK_RUNTIME_INCOMPLETE");
    }

    @Test
    void rejectsCamelCaseAndUnknownMembers() {
        assertThat(codeOf(fixture().replace("internal_port", "internalPort"))).isEqualTo("STACK_DOCUMENT_INVALID");
        assertThat(codeOf(fixture().replace("\"status\": \"LEGACY\"", "\"status\": \"LEGACY\", \"extra\": 1")))
                .isEqualTo("STACK_DOCUMENT_INVALID");
    }

    @Test
    void rejectsAnotherVersionAndMalformedDocuments() {
        assertThat(codeOf(fixture().replace("\"contract_version\": 1", "\"contract_version\": 2")))
                .isEqualTo("STACK_VERSION_UNSUPPORTED");
        assertThat(codeOf("{")).isEqualTo("STACK_DOCUMENT_INVALID");
        assertThat(codeOf("[]")).isEqualTo("STACK_DOCUMENT_INVALID");
    }

    @Test
    void rejectsAProfileThatDoesNotRunTheTechnology() {
        String text = fixture().replace("\"grading_profile\": \"dotnet10-mstest\", \"status\": \"LEGACY\"",
                "\"grading_profile\": \"java21-junit\", \"status\": \"LEGACY\"");

        assertThat(codeOf(text)).isEqualTo("STACK_PROFILE_MISMATCH");
    }

    @Test
    void rejectsAWebStackWithoutItsRuntimeContract() {
        String noReadiness = fixture().replace("\"readiness\": {\"kind\": \"HTTP\", \"path\": \"/health\", "
                + "\"timeout_sec\": 120},\n", "");

        assertThat(codeOf(noReadiness)).isEqualTo("STACK_RUNTIME_INCOMPLETE");
        assertThat(codeOf(fixture().replace("\"internal_port\": 8080", "\"internal_port\": 80")))
                .isEqualTo("STACK_RUNTIME_INCOMPLETE");
        assertThat(codeOf(fixture().replace("\"swagger_ui_path\": \"/swagger/index.html\"",
                "\"swagger_ui_path\": \"/openapi/v1.json\""))).isEqualTo("STACK_RUNTIME_INCOMPLETE");
    }

    @Test
    void rejectsAConsoleStackThatDeclaresServiceMembers() {
        String text = fixture().replace("\"mode\": \"CONSOLE\", \"grading_profile\": \"java21-junit\"",
                "\"mode\": \"CONSOLE\", \"internal_port\": 8080, \"grading_profile\": \"java21-junit\"");

        assertThat(codeOf(text)).isEqualTo("STACK_RUNTIME_INCOMPLETE");
    }

    @Test
    void rejectsDuplicatedIdsAndCombinations() {
        assertThat(codeOf(fixture().replace("\"id\": \"csharp-console\"", "\"id\": \"java-console\"")))
                .isEqualTo("STACK_DUPLICATED");
        String sameCombination = fixture().replace("\"id\": \"csharp-console\", \"technology_id\": \"csharp\"",
                "\"id\": \"other\", \"technology_id\": \"java\"")
                .replace("\"dotnet10-mstest\", \"status\": \"LEGACY\"", "\"java21-junit\", \"status\": \"LEGACY\"");
        assertThat(codeOf(sameCombination)).isEqualTo("STACK_DUPLICATED");
    }

    @Test
    void aRealDuplicateTripleWithTheSameModeIsRejected() {
        String sameTripleSameMode = fixture()
                .replace("\"id\": \"typescript-console\", \"technology_id\": \"typescript\"",
                "\"id\": \"javascript-console-2\", \"technology_id\": \"javascript\"");

        assertThat(sameTripleSameMode).isNotEqualTo(fixture());
        assertThat(codeOf(sameTripleSameMode)).isEqualTo("STACK_DUPLICATED");
    }
}
