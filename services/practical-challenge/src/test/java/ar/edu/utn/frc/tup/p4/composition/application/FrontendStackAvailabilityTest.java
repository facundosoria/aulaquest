package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDiagnostic;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Task;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.composition.domain.TaskKind;
import ar.edu.utn.frc.tup.p4.composition.domain.WebStackContract;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionCapabilitiesResponse.WebStack;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The frontend stacks of the contract ({@code javascript-frontend}, {@code typescript-frontend}) are graded by the
 * Sandbox Vitest runner. Practical names one on a component only when the deployment opted in to it with the
 * contract's grading profile, so it never sends a stack id the Sandbox does not know.
 */
class FrontendStackAvailabilityTest {

    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";

    private static WebStackAvailabilityService service(Map<String, WebStackSettings> settings) {
        return new WebStackAvailabilityService(WebStackAvailabilityServiceTestSupport::contract,
                definition -> Optional.empty(),
                new WebStackTemplateSources(settings::get, (repository, commit, organization) -> List.of()),
                settings::get);
    }

    private static Map<String, WebStackSettings> frontendOn() {
        Map<String, WebStackSettings> settings = new HashMap<>();
        settings.put("javascript-frontend", new WebStackSettings(true, "node22-vitest", null, null));
        settings.put("typescript-frontend", new WebStackSettings(true, "node22-vitest", null, null));
        return settings;
    }

    private static Component frontend(String technology, String stackId, String root) {
        return new Component("web", technology, "node", ExecutionFunction.FRONTEND, ExecutionMode.BROWSER_DEV_SERVER,
                root, List.of(new Task("run", TaskKind.RUN), new Task("test", TaskKind.TEST)), List.of(), List.of(),
                stackId, null);
    }

    private static List<String> codes(ComponentStackPolicy policy, Component... components) {
        return policy.problems(new CompositionDocument(2, 1, List.of(components))).stream()
                .map(CompositionDiagnostic::code).toList();
    }

    @Test
    void theBundledContractDeclaresTheFrontendStacksAsResolvableBrowserStacks() {
        WebStackContract contract = WebStackAvailabilityServiceTestSupport.contract();

        for (String id : List.of("javascript-frontend", "typescript-frontend")) {
            WebStackContract.Stack stack = contract.stacks().stream().filter(item -> item.id().equals(id))
                    .findFirst().orElseThrow();
            assertThat(stack.mode()).isEqualTo("BROWSER_DEV_SERVER");
            assertThat(stack.gradingProfile()).isEqualTo("node22-vitest");
            assertThat(stack.status()).isEqualTo("PLANNED");
            assertThat(WebStackContractReader.isResolvable(stack)).as(id).isTrue();
        }
    }

    @Test
    void aFrontendStackIsAvailableOnlyWhenTheDeploymentOptsInWithTheContractProfile() {
        Map<String, WebStackSettings> wrongProfile = new HashMap<>();
        wrongProfile.put("javascript-frontend", new WebStackSettings(true, "node20-vitest", null, null));

        assertThat(service(frontendOn()).frontendStackAvailability("javascript-frontend"))
                .map(WebStack::available).contains(true);
        assertThat(service(Map.of()).frontendStackAvailability("javascript-frontend")).get()
                .extracting(WebStack::unavailableReason).asString().startsWith("STACK_NOT_ENABLED");
        assertThat(service(wrongProfile).frontendStackAvailability("javascript-frontend")).get()
                .extracting(WebStack::unavailableReason).asString().startsWith("GRADING_PROFILE_MISMATCH");
        assertThat(service(frontendOn()).frontendStackAvailability("spring-boot")).isEmpty();
    }

    @Test
    void theFrontendStacksAreNeverOfferedAsWebStacks() {
        assertThat(service(frontendOn()).webStacks()).extracting(WebStack::stackId)
                .doesNotContain("javascript-frontend", "typescript-frontend");
        assertThat(service(frontendOn()).availabilityOf("javascript-frontend")).isEmpty();
    }

    @Test
    void aFrontendStackIsUsableInTheFolderTheProfessorChoseWhenTheDeploymentRunsIt() {
        ComponentStackPolicy on = new ComponentStackPolicy(service(frontendOn()));
        ComponentStackPolicy off = new ComponentStackPolicy(service(Map.of()));

        assertThat(codes(on, frontend("javascript", "javascript-frontend", "web"))).isEmpty();
        assertThat(codes(on, frontend("typescript", "typescript-frontend", "frontend"))).isEmpty();
        assertThat(codes(off, frontend("javascript", "javascript-frontend", "web")))
                .containsExactly("STACK_UNAVAILABLE");
        assertThat(codes(on, frontend("typescript", "javascript-frontend", "web")))
                .containsExactly("STACK_TECHNOLOGY_MISMATCH");
        assertThat(codes(new ComponentStackPolicy(null), frontend("javascript", "javascript-frontend", "web")))
                .containsExactly("STACK_UNAVAILABLE");
    }

    @Test
    void aFrontendIsNeverCountedAsAnHttpService() {
        Map<String, WebStackSettings> settings = frontendOn();
        settings.put("spring-boot", new WebStackSettings(true, "java21-spring", "org/spring", SHA));
        ComponentStackPolicy policy = new ComponentStackPolicy(service(settings), 1);
        Component spring = new Component("api", "java", "java", ExecutionFunction.BACKEND, ExecutionMode.HTTP_SERVICE,
                "components/api", List.of(new Task("run", TaskKind.RUN)), List.of(), List.of(), "spring-boot", null);
        Component stackedFrontendAsService = new Component("web", "javascript", "node", ExecutionFunction.FRONTEND,
                ExecutionMode.HTTP_SERVICE, "web", List.of(new Task("run", TaskKind.RUN)), List.of(), List.of(),
                "javascript-frontend", null);

        assertThat(codes(policy, spring, frontend("javascript", "javascript-frontend", "web"))).isEmpty();
        assertThat(codes(policy, spring, stackedFrontendAsService)).doesNotContain("STACK_MULTI_SERVICE_UNAVAILABLE");
    }

    @Test
    void theFrontendStackOfATechnologyIsNamedInOnePlace() {
        assertThat(ComponentStackPolicy.frontendStackId("javascript")).contains("javascript-frontend");
        assertThat(ComponentStackPolicy.frontendStackId("typescript")).contains("typescript-frontend");
        assertThat(ComponentStackPolicy.frontendStackId("angular")).isEmpty();
        assertThat(ComponentStackPolicy.frontendStackId("java")).isEmpty();
    }
}
