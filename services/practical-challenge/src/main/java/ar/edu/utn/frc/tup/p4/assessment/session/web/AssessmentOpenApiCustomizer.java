package ar.edu.utn.frc.tup.p4.assessment.session.web;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.parameters.HeaderParameter;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import ar.edu.utn.frc.tup.p4.assessment.git.web.GitProxyAuthenticationFilter;

import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Publishes the two headers the desktop app routes need, which the controllers do not
 * declare because a filter and a policy check them: {@code X-Assessment-Contract} is
 * required on every public assessment route (a missing one is answered by
 * {@code unsupported-contract-version}, not by the framework). Private container routes
 * use gateway-validated assessment JWTs; refresh and logout use device signatures. Git
 * smart HTTP routes use gateway identity and device proof. Without
 * these headers a generated client could not call the routes.
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.LooseCoupling"})
public final class AssessmentOpenApiCustomizer implements OpenApiCustomizer {

    /** Prefix of public assessment routes. */
    private final String publicAssessment;

    /** Prefix of the launch script routes, which are plain downloads without the contract header. */
    private final String launchRoutes;

    /** Public route of the practical environment: a plain read without the contract header. */
    private final String environmentRoute;
    /** Prefix of private assessment routes. */
    private final String privateAssessment;

    /** Prefix of the Git smart HTTP routes. */
    private final String gitRoutes;

    /** Prefix of the private routes addressed by attempt (the submit route, CON-208). */
    private final String attemptRoutes;

    /**
     * Creates the customizer.
     * @param publicPath configured public prefix of the routes
     * @param privatePath configured private prefix of the routes
     */
    public AssessmentOpenApiCustomizer(@Value("${app.api.public-path}") String publicPath,
            @Value("${app.api.private-path}") String privatePath) {
        this.publicAssessment = publicPath + "/assessment/";
        this.launchRoutes = publicPath + "/assessment/launch/";
        this.environmentRoute = publicPath + "/assessment/environment";
        this.privateAssessment = privatePath + "/assessment/";
        this.gitRoutes = privatePath + "/assessment/git/";
        this.attemptRoutes = privatePath + "/assessment/attempts/";
    }

    /**
     * {@inheritDoc}
     * <p>Security requirements use the concrete type accepted by the OpenAPI model.
     */
    @Override
    public void customise(OpenAPI openApi) {
        if (openApi.getPaths() == null) {
            return;
        }
        ensureSecuritySchemes(openApi);
        SecurityRequirement bearerRequirement = new SecurityRequirement().addList("assessmentBearer");
        for (Map.Entry<String, PathItem> path : openApi.getPaths().entrySet()) {
            customisePath(path.getKey(), path.getValue(), bearerRequirement);
        }
    }

    private static Components ensureSecuritySchemes(OpenAPI openApi) {
        Components components = openApi.getComponents() == null ? new Components() : openApi.getComponents();
        components.addSecuritySchemes("assessmentBearer", new SecurityScheme().type(SecurityScheme.Type.HTTP)
                .scheme("bearer").bearerFormat("JWT assessment"));
        openApi.setComponents(components);
        return components;
    }

    private void customisePath(String path, PathItem pathItem, SecurityRequirement bearerRequirement) {
        if (!path.startsWith(publicAssessment) && !path.startsWith(privateAssessment)
                || path.startsWith(launchRoutes) || environmentRoute.equals(path)) {
            return;
        }
        for (Operation operation : pathItem.readOperations()) {
            customiseOperation(path, operation, bearerRequirement);
        }
    }

    private void customiseOperation(String path, Operation operation, SecurityRequirement bearerRequirement) {
        if (path.startsWith(gitRoutes)) {
            requireBearerAndDeviceHeaders(operation);
            requireContractHeader(operation);
            operation.addSecurityItem(bearerRequirement);
            return;
        }
        if (path.startsWith(privateAssessment)) {
            if (!isPrivateContainerRoute(path)) {
                return;
            }
            operation.addSecurityItem(bearerRequirement);
            requireContractHeader(operation);
            if (isSubmitPath(path) || isDeadlineUploadPath(path)) {
                documentSubmitScope(operation);
            }
            return;
        }
        requireContractHeader(operation);
        if (isDeviceSignedPublicPath(path)) {
            documentDeviceSignature(operation);
        }
    }

    private boolean isSubmitPath(String path) {
        return path.startsWith(attemptRoutes) && path.endsWith("/submit");
    }

    private boolean isDeadlineUploadPath(String path) {
        return path.startsWith(attemptRoutes) && path.endsWith("/deadline-upload");
    }

    private boolean isPrivateContainerRoute(String path) {
        return isSubmitPath(path) || isDeadlineUploadPath(path) || path.startsWith(gitRoutes)
                || path.contains("/assessment/sessions/") && (path.endsWith("/batches")
                        || path.endsWith("/ai/messages")
                        || path.endsWith("/ai/conversation") || path.endsWith("/ai/materials")
                        || path.contains("/git/")
                        || path.endsWith("/dev/ping") || path.endsWith("/dev/heartbeat")
                        || path.endsWith("/heartbeat") || path.endsWith("/ready") || path.endsWith("/status")
                        || path.contains("/stack-layer/")
                        || path.endsWith("/robot-skin") || path.endsWith("/robot-skins"));
    }

    /**
     * The submit and deadline upload routes (CON-208, SES-019) require the assessment Bearer token and the
     * SUBMIT scope.
     * @param operation the operation
     */
    private static void documentSubmitScope(Operation operation) {
        String scope = "Requires assessment.submit; the gateway attempt identity must match the attempt "
                + "of the path.";
        operation.setDescription(operation.getDescription() == null ? scope : operation.getDescription() + " " + scope);
    }

    private static boolean isDeviceSignedPublicPath(String path) {
        return path.endsWith("/token/refresh") || path.endsWith("/logout");
    }

    private static void documentDeviceSignature(Operation operation) {
        String description = "Public route authenticated by the paired device signature in signed_at/signature; "
                + "an assessment JWT is not required.";
        operation.setDescription(operation.getDescription() == null ? description
                : operation.getDescription() + " " + description);
    }

    private static void requireBearerAndDeviceHeaders(Operation operation) {
        List<Parameter> parameters = operation.getParameters() == null
                ? new ArrayList<>() : new ArrayList<>(operation.getParameters());
        addHeader(parameters, "Authorization", "Bearer Users-issued assessment JWT");
        addHeader(parameters, GitProxyAuthenticationFilter.CHALLENGE_HEADER, "Single-use device challenge id");
        addHeader(parameters, GitProxyAuthenticationFilter.INSTALL_ID_HEADER, "Device installation id");
        addHeader(parameters, GitProxyAuthenticationFilter.DEVICE_PROOF_HEADER, "Signature of the device challenge");
        operation.setParameters(parameters);
    }

    private static void addHeader(List<Parameter> parameters, String name, String description) {
        parameters.removeIf(parameter -> "header".equals(parameter.getIn()) && name.equalsIgnoreCase(parameter.getName()));
        parameters.add(new HeaderParameter().name(name).required(true).description(description).schema(new StringSchema()));
    }

    private static void requireContractHeader(Operation operation) {
        List<Parameter> parameters = operation.getParameters() == null
                ? new ArrayList<>()
                : new ArrayList<>(operation.getParameters());
        parameters.removeIf(parameter -> "header".equals(parameter.getIn())
                && PublicSessionController.CONTRACT_HEADER.equalsIgnoreCase(parameter.getName()));
        parameters.add(new HeaderParameter()
                .name(PublicSessionController.CONTRACT_HEADER)
                .required(true)
                .description("Shared contract version the app speaks, MAJOR.MINOR (CON-200, CON-900); a "
                        + "missing or unsupported one is answered with unsupported-contract-version")
                .schema(new StringSchema()));
        operation.setParameters(parameters);
    }
}
