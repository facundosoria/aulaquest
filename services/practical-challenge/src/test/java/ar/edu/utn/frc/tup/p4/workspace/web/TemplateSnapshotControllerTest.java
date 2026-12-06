package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.exceptions.FrontendKindException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateSnapshotService;
import ar.edu.utn.frc.tup.p4.workspace.domain.TemplateSnapshot;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderNotFoundException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.TemplateSnapshotNotFoundException;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.TemplateSnapshotResponse;

import com.fasterxml.jackson.annotation.JsonProperty;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TemplateSnapshotControllerTest {

    private static final UUID PERSON_ORGANIZATION = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID SERVICE_ORGANIZATION_A = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final UUID SERVICE_ORGANIZATION_B = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
    private static final ChallengeType TYPE = ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS;

    private final TemplateSnapshotService service = mock(TemplateSnapshotService.class);

    private final OrganizationAccess organizationAccess = mock(OrganizationAccess.class);

    private final AuthzProperties authzProperties = new AuthzProperties();

    private final TemplateSnapshotController controller =
            new TemplateSnapshotController(service, organizationAccess, authzProperties);

    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void mapsTheSnapshotToTheResponseAndIgnoresAPersonQueryOrganization() {
        asPerson();
        when(organizationAccess.currentPersonOrganization()).thenReturn(PERSON_ORGANIZATION);
        when(service.snapshotForType(TYPE, FrontendKind.NONE, PERSON_ORGANIZATION))
                .thenReturn(snapshot("sha", "org/base", "a", "b"));

        TemplateSnapshotResponse response = controller.templateSnapshot(
                "algorithms_with_automatic_tests", null, "cohort-1", SERVICE_ORGANIZATION_A.toString());

        assertThat(response.snapshotId()).isEqualTo("sha");
        assertThat(response.baseRepository()).isEqualTo("org/base");
        assertThat(response.treeSha()).isEqualTo("tree");
        assertThat(response.files()).extracting("path", "content").containsExactly(
                org.assertj.core.groups.Tuple.tuple("a", "b"));
        verify(service).snapshotForType(TYPE, FrontendKind.NONE, PERSON_ORGANIZATION);
    }

    @Test
    void selectedFrontendReadsTheCompositeSnapshot() {
        asPerson();
        when(organizationAccess.currentPersonOrganization()).thenReturn(PERSON_ORGANIZATION);
        when(service.snapshotForType(TYPE, FrontendKind.ANGULAR, PERSON_ORGANIZATION))
                .thenReturn(new TemplateSnapshot("angular-sha", "org/java-angular", "tree",
                        List.of(new WorkspaceFile("frontend/angular.json", "{}"))));

        TemplateSnapshotResponse response = controller.templateSnapshot(
                "algorithms_with_automatic_tests", "angular", "cohort-1", null);

        assertThat(response.baseRepository()).isEqualTo("org/java-angular");
        assertThat(response.files()).extracting("path").containsExactly("frontend/angular.json");
        verify(service).snapshotForType(TYPE, FrontendKind.ANGULAR, PERSON_ORGANIZATION);
    }

    @Test
    void aServiceUsesItsExplicitOrganization() {
        asService();
        when(service.snapshotForType(TYPE, FrontendKind.NONE, SERVICE_ORGANIZATION_A))
                .thenReturn(snapshot("sha", "org/base", "a", "b"));

        controller.templateSnapshot("algorithms_with_automatic_tests", null, null,
                SERVICE_ORGANIZATION_A.toString());

        verify(service).snapshotForType(TYPE, FrontendKind.NONE, SERVICE_ORGANIZATION_A);
    }

    @Test
    void aServiceWithoutTenantFailsClosed() {
        asService();
        assertThatThrownBy(() -> controller.templateSnapshot("algorithms_with_automatic_tests", null, null, null))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void aServiceWithAMalformedTenantFailsClosed() {
        asService();
        assertThatThrownBy(() -> controller.templateSnapshot(
                "algorithms_with_automatic_tests", null, null, "not-an-organization"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void twoServicesKeepTheirOwnOrganization() {
        asService();
        when(service.snapshotForType(TYPE, FrontendKind.NONE, SERVICE_ORGANIZATION_A))
                .thenReturn(snapshot("sha-a", "org/a", "a", "b"));
        when(service.snapshotForType(TYPE, FrontendKind.NONE, SERVICE_ORGANIZATION_B))
                .thenReturn(snapshot("sha-b", "org/b", "a", "b"));

        TemplateSnapshotResponse first = controller.templateSnapshot(
                "algorithms_with_automatic_tests", null, null, SERVICE_ORGANIZATION_A.toString());
        TemplateSnapshotResponse second = controller.templateSnapshot(
                "algorithms_with_automatic_tests", null, null, SERVICE_ORGANIZATION_B.toString());

        assertThat(first.baseRepository()).isEqualTo("org/a");
        assertThat(second.baseRepository()).isEqualTo("org/b");
        verify(service).snapshotForType(TYPE, FrontendKind.NONE, SERVICE_ORGANIZATION_A);
        verify(service).snapshotForType(TYPE, FrontendKind.NONE, SERVICE_ORGANIZATION_B);
    }

    @Test
    void anUnknownTypeNameIsNotFound() {
        asPerson();
        assertThatThrownBy(() -> controller.templateSnapshot("nope", null, null, null))
                .isInstanceOf(TemplateSnapshotNotFoundException.class);
    }

    @Test
    void anUnknownFrontendKindIsRejectedInsteadOfUsingJavaOnly() {
        asPerson();
        assertThatThrownBy(() -> controller.templateSnapshot(
                "algorithms_with_automatic_tests", "unknown", null, null))
                .isInstanceOfSatisfying(FrontendKindException.class,
                        exception -> assertThat(exception.code()).isEqualTo(PracticalErrorCode.FRONTEND_KIND_UNKNOWN));
    }

    @Test
    void theHandlerAnswersAnUnknownFrontendAsACodedProblem() {
        ResponseEntity<ErrorApi> response = new TemplateSnapshotExceptionHandler()
                .invalidFrontendKind(new FrontendKindException(PracticalErrorCode.FRONTEND_KIND_UNKNOWN,
                        "Unknown frontend_kind: unknown"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody().getType()).isEqualTo("https://tpi.utn.frc/errors/frontend-kind-unknown");
        assertThat(response.getBody().getCode()).isEqualTo("FRONTEND_KIND_UNKNOWN");
        assertThat(response.getBody().getDetail()).isEqualTo("Unknown frontend_kind: unknown");
    }

    @Test
    void theResponseUsesSnakeCaseOnTheWire() throws Exception {
        TemplateSnapshotResponse response = new TemplateSnapshotResponse("sha", "org/base", "tree",
                List.of(new ar.edu.utn.frc.tup.p4.workspace.web.dto.WorkspaceFileResponse("a", "b")));

        var tree = JsonMapper.builder().build().readTree(JsonMapper.builder().build().writeValueAsString(response));

        assertThat(tree.propertyNames()).containsExactlyInAnyOrder("snapshot_id", "base_repository", "tree_sha",
                "files");
        assertThat(tree.get("files").get(0).propertyNames()).containsExactlyInAnyOrder("path", "content");
        for (var component : TemplateSnapshotResponse.class.getRecordComponents()) {
            assertThat(component.getAccessor().getAnnotation(JsonProperty.class))
                    .as(component.getName()).isNotNull();
        }
    }

    @Test
    void theHandlerAnswersNotFoundAsAProblem() {
        ResponseEntity<ErrorApi> response = new TemplateSnapshotExceptionHandler()
                .notFound(new TemplateSnapshotNotFoundException("no template"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody().getType()).endsWith("/template-snapshot-not-found");
    }

    @Test
    void theHandlerMapsProviderFailuresToBadGatewayWithoutEchoingTheProviderMessage() {
        ResponseEntity<ErrorApi> response = new TemplateSnapshotExceptionHandler()
                .baseTemplateUnavailable(new ProviderNotFoundException("secret-org/secret-repo"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThat(response.getBody().getType()).endsWith("/template-base-unavailable");
        assertThat(response.getBody().getMessage()).doesNotContain("secret");
    }

    private void asPerson() {
        request("user");
    }

    private void asService() {
        request("service");
    }

    private void request(String principalType) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(authzProperties.getHeaders().getPrincipalType(), principalType);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    private static TemplateSnapshot snapshot(String id, String repository, String path, String content) {
        return new TemplateSnapshot(id, repository, "tree", List.of(new WorkspaceFile(path, content)));
    }
}
