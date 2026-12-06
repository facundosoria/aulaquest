package ar.edu.utn.frc.tup.p4.assessment.session.web;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.parameters.HeaderParameter;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.security.SecurityScheme;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AssessmentOpenApiCustomizerTest {

    private static final String PUBLIC = "/api/practical-challenge/public";
    private static final String EXCHANGE = PUBLIC + "/assessment/sessions";
    private static final String PRIVATE = "/api/practical-challenge";
    private static final String BATCHES = PRIVATE + "/assessment/sessions/{sessionId}/batches";
    private static final String REFRESH = PUBLIC + "/assessment/sessions/{sessionId}/token/refresh";
    private static final String LAUNCH = PUBLIC + "/assessment/launch/run.ps1";
    private static final String ENVIRONMENT = PUBLIC + "/assessment/environment";
    private static final String LOGOUT = PUBLIC + "/assessment/sessions/{sessionId}/logout";
    private static final String GIT = PRIVATE + "/assessment/git/**";
    private static final String SUBMIT = PRIVATE + "/assessment/attempts/{attemptId}/submit";
    private static final String STUDENT_ROUTE = "/api/practical-challenge/assessment/attempts/{attemptId}/pairing-codes";

    private final AssessmentOpenApiCustomizer customizer = new AssessmentOpenApiCustomizer(PUBLIC, PRIVATE);

    private static OpenAPI api() {
        Operation exchange = new Operation().addParametersItem(new HeaderParameter()
                .name("X-Assessment-Contract").required(false));
        return new OpenAPI().paths(new Paths()
                .addPathItem(EXCHANGE, new PathItem().post(exchange))
                .addPathItem(BATCHES, new PathItem().post(new Operation()))
                .addPathItem(REFRESH, new PathItem().post(new Operation()))
                .addPathItem(LOGOUT, new PathItem().post(new Operation()))
                .addPathItem(GIT, new PathItem().post(new Operation()))
                .addPathItem(LAUNCH, new PathItem().get(new Operation()))
                .addPathItem(ENVIRONMENT, new PathItem().get(new Operation()))
                .addPathItem(STUDENT_ROUTE, new PathItem().post(new Operation())));
    }

    private static List<Parameter> contractHeaders(Operation operation) {
        return operation.getParameters() == null ? List.of() : operation.getParameters().stream()
                .filter(parameter -> "X-Assessment-Contract".equals(parameter.getName())).toList();
    }

    @Test
    void everyPublicAssessmentRouteRequiresTheContractHeaderOnce() {
        OpenAPI api = api();

        customizer.customise(api);

        assertThat(contractHeaders(api.getPaths().get(EXCHANGE).getPost()))
                .singleElement().satisfies(header -> assertThat(header.getRequired()).isTrue());
        assertThat(contractHeaders(api.getPaths().get(BATCHES).getPost()))
                .singleElement().satisfies(header -> assertThat(header.getIn()).isEqualTo("header"));
        assertThat(contractHeaders(api.getPaths().get(STUDENT_ROUTE).getPost())).isEmpty();
    }

    @Test
    void thePracticalEnvironmentRouteIsLeftWithoutTheContractHeader() {
        OpenAPI api = api();

        customizer.customise(api);

        assertThat(contractHeaders(api.getPaths().get(ENVIRONMENT).getGet())).isEmpty();
        assertThat(api.getPaths().get(ENVIRONMENT).getGet().getSecurity()).isNull();
    }

    @Test
    void theLaunchScriptRoutesAreLeftWithoutTheContractHeader() {
        OpenAPI api = api();

        customizer.customise(api);

        assertThat(contractHeaders(api.getPaths().get(LAUNCH).getGet())).isEmpty();
        assertThat(api.getPaths().get(LAUNCH).getGet().getSecurity()).isNull();
    }

    @Test
    void theGitRoutesCarryContractBearerAndDeviceProofHeaders() {
        OpenAPI api = api();

        customizer.customise(api);

        Operation git = api.getPaths().get(GIT).getPost();
        assertThat(git.getParameters()).extracting(parameter -> parameter.getName())
                .contains("Authorization", "X-Assessment-Contract", "X-Assessment-Challenge-Id",
                        "X-Assessment-Install-Id", "X-Assessment-Device-Proof");
        assertThat(git.getSecurity()).singleElement().satisfies(requirement ->
                assertThat(requirement).containsKey("assessmentBearer"));
    }

    @Test
    void privateRoutesRequireTheAssessmentBearerAndPublicRefreshAndLogoutRemainUnsignedByJwt() {
        OpenAPI api = api();

        customizer.customise(api);

        assertThat(api.getComponents().getSecuritySchemes().get("assessmentBearer").getScheme()).isEqualTo("bearer");
        assertThat(api.getPaths().get(BATCHES).getPost().getSecurity())
                .singleElement().satisfies(requirement ->
                        assertThat(requirement).containsKey("assessmentBearer"));
        assertThat(api.getPaths().get(REFRESH).getPost().getSecurity()).isNull();
        assertThat(api.getPaths().get(LOGOUT).getPost().getSecurity()).isNull();
        assertThat(api.getPaths().get(EXCHANGE).getPost().getSecurity()).isNull();
        assertThat(api.getPaths().get(STUDENT_ROUTE).getPost().getSecurity()).isNull();
    }

    @Test
    void thePrivateSubmitRouteDocumentsTheAssessmentScope() {
        OpenAPI api = api();
        api.getPaths().addPathItem(SUBMIT, new PathItem().post(new Operation()));

        customizer.customise(api);

        Operation submit = api.getPaths().get(SUBMIT).getPost();
        assertThat(contractHeaders(submit)).singleElement().satisfies(header ->
                assertThat(header.getRequired()).isTrue());
        assertThat(submit.getSecurity()).singleElement().satisfies(requirement ->
                assertThat(requirement).containsKey("assessmentBearer"));
        assertThat(submit.getDescription()).contains("assessment.submit");
    }

    @Test
    void anApiWithoutPathsIsLeftAsItIs() {
        OpenAPI api = new OpenAPI();

        customizer.customise(api);

        assertThat(api.getComponents()).isNull();
    }

    @Test
    void stackLayerRouteRequiresBearerAndContractHeader() {
        OpenAPI api = api();
        String manifestPath = PRIVATE + "/assessment/sessions/{sessionId}/stack-layer/manifest";
        api.getPaths().addPathItem(manifestPath, new PathItem().get(new Operation()));

        customizer.customise(api);

        Operation manifestOp = api.getPaths().get(manifestPath).getGet();
        assertThat(contractHeaders(manifestOp)).singleElement().satisfies(header ->
                assertThat(header.getRequired()).isTrue());
        assertThat(manifestOp.getSecurity()).singleElement().satisfies(requirement ->
                assertThat(requirement).containsKey("assessmentBearer"));
    }
}
