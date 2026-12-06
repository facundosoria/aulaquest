package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource.Baseline;
import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource.CanonicalTemplate;
import ar.edu.utn.frc.tup.p4.composition.application.ChallengeStacks.ChallengeStack;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentTemplateSources.TemplateSource;
import ar.edu.utn.frc.tup.p4.composition.application.InitialCompositionPlanner.Stack;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.composition.web.InitialCompositionRequest;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewRequest;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewRequest.Draft;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewRequest.Intent;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewResponse;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewResponse.ProposedFile;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.TemplateSyncRequest.TemplateRefExpectation;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The preview services give the planners the backend port of the deployment, so a frontend added beside one HTTP
 * backend reaches it by its component id and port, and depends on it.
 */
class FrontendProxyServiceWiringTest {

    private static final String MAIN = "a".repeat(40);
    private static final String TESTS = "b".repeat(40);
    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";
    private static final int JAVA_PORT = 8080;
    private static final String PROXY = "{\"/api\": {\"target\": \"http://backend:8080\", \"secure\": false}}";

    private static final String HTTP_BACKEND = "{\"id\": \"api\", \"technology_id\": \"java\","
            + " \"runtime_ref\": \"java\", \"function\": \"BACKEND\", \"mode\": \"HTTP_SERVICE\","
            + " \"root\": \"components/api\", \"tasks\": [{\"id\": \"run\", \"kind\": \"RUN\"},"
            + " {\"id\": \"test\", \"kind\": \"TEST\"}], \"depends_on\": [], \"tests\": [],"
            + " \"stack_id\": \"spring-boot\"}";

    private static final String DRAFT = "{\"composition_version\": 2, \"catalog_version\": 1, \"components\": ["
            + HTTP_BACKEND + "]}";

    private static final CompositionLimits LIMITS = new CompositionLimits(6);

    private static Baseline fresh() {
        return new Baseline(UUID.fromString("00000000-0000-0000-0000-000000000001"), MAIN, TESTS);
    }

    private static List<TemplateRefExpectation> refs() {
        return List.of(new TemplateRefExpectation("refs/heads/main", MAIN),
                new TemplateRefExpectation("refs/heads/tests", TESTS));
    }

    private static CompositionCapabilityService capabilities() {
        WebStackSettings on = new WebStackSettings(true, "java21-spring", "Org/spring", SHA);
        WebStackAvailabilityService availability = new WebStackAvailabilityService(
                WebStackAvailabilityServiceTestSupport::contract, definition -> Optional.empty(),
                new WebStackTemplateSources(id -> on, (repo, commit, org) -> List.of()), id -> on);
        return new CompositionCapabilityService(definition -> Optional.empty(), LIMITS, definition -> true,
                availability, language -> language == ProgrammingLanguage.JAVA ? OptionalInt.of(JAVA_PORT) : OptionalInt.empty());
    }

    private static String content(ScaffoldPreviewResponse response, String path) {
        return response.proposedFiles().stream().filter(file -> path.equals(file.path())).map(ProposedFile::content)
                .findFirst().orElseThrow();
    }

    private static CompositionDocument composition(ScaffoldPreviewResponse response) {
        return CompositionParser.parsePublic(content(response, CompositionDocument.PATH)
                .getBytes(StandardCharsets.UTF_8)).document();
    }

    @Test
    void scaffoldPreviewOfAJavaScriptFrontendProxiesToTheHttpBackend() {
        ComponentTemplateSources sources = new ComponentTemplateSources() {
            @Override
            public TemplateSource resolve(String technologyId, ExecutionFunction function,
                    ProgrammingLanguage backendLanguage) {
                return TemplateSource.of("Org/frontend", SHA, "");
            }

            @Override
            public List<WorkspaceFile> read(TemplateSource verified, UUID organizationId) {
                return List.of(new WorkspaceFile("package.json", "{}"), new WorkspaceFile("proxy.conf.json", PROXY));
            }
        };
        CanonicalTemplate template = new CanonicalTemplate(fresh(), List.of());
        ComponentScaffoldService service = new ComponentScaffoldService((challengeId, professorId) -> template,
                capabilities(), sources, new WebStackTemplateSources(id -> null, (repo, commit, org) -> List.of()),
                (technologyId, function) -> List.of(), new ComponentScaffoldPlanner(LIMITS),
                Mockito.mock(PracticalChallengeJpaRepository.class));

        ScaffoldPreviewResponse response = service.preview("c1", "p1", new ScaffoldPreviewRequest(refs(),
                new Intent("javascript", "FRONTEND", "web", "web"), new Draft(DRAFT, null, List.of("pom.xml"))));

        assertThat(response.status()).as(response.diagnostics().toString()).isEqualTo("PROPOSED");
        assertThat(content(response, "web/proxy.conf.json")).contains("http://api:8080")
                .doesNotContain("http://backend:8080");
        assertThat(composition(response).components().get(1).dependsOn()).extracting(item -> item.componentId())
                .containsExactly("api");
    }

    @Test
    void initialPreviewOfJavaWithAJavaScriptFrontendAndAStackProxiesToTheBackend() {
        List<WorkspaceFile> files = List.of(new WorkspaceFile("package.json", "{}"),
                new WorkspaceFile("frontend/package.json", "{}"), new WorkspaceFile("frontend/proxy.conf.json", PROXY));
        InitialCompositionService service = new InitialCompositionService(
                (challengeId, professorId) -> new CanonicalTemplate(fresh(), files),
                challengeId -> Optional.of(new ChallengeStack(true,
                        new Stack(ProgrammingLanguage.JAVA, FrontendKind.JAVASCRIPT, null))),
                capabilities(), (technologyId, function) -> ExecutionFunction.FRONTEND == function
                        ? List.of("package.json") : List.of(),
                new InitialCompositionPlanner(LIMITS),
                new WebStackTemplateSources(id -> new WebStackSettings(true, "java21-spring", "Org/spring", SHA),
                        (repo, commit, org) -> List.of(new WorkspaceFile("pom.xml", "<project/>"))),
                Mockito.mock(PracticalChallengeJpaRepository.class));

        ScaffoldPreviewResponse response = service.preview("c1", "p1",
                new InitialCompositionRequest(refs(), null, "spring-boot", false));

        assertThat(response.status()).as(response.diagnostics().toString()).isEqualTo("PROPOSED");
        assertThat(content(response, "frontend/proxy.conf.json")).contains("http://api:8080");
        assertThat(composition(response).components().get(1).dependsOn()).extracting(item -> item.componentId())
                .containsExactly("api");
    }
}
