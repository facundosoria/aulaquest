package com.utn.socialnotifications.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class ErrorContractOpenApiConfigTest {

    private final ErrorContractOpenApiConfig config = new ErrorContractOpenApiConfig();

    @Test
    void problemSchemaListsEveryCodeOfTheEnum() {
        OpenAPI openApi = new OpenAPI();

        config.errorContractCustomizer().customise(openApi);

        Schema<?> problem = openApi.getComponents().getSchemas().get(ErrorContractOpenApiConfig.PROBLEM_SCHEMA);
        assertNotNull(problem);
        List<String> expected = Arrays.stream(NotificationsErrorCode.values()).map(Enum::name).toList();
        assertEquals(expected, problem.getProperties().get("code").getEnum());
        Schema<?> fieldError = openApi.getComponents().getSchemas()
                .get(ErrorContractOpenApiConfig.FIELD_ERROR_SCHEMA);
        assertEquals(expected, fieldError.getProperties().get("code").getEnum());
    }

    @Test
    void everyOperationGetsADefaultProblemResponseUnlessItDeclaresOne() {
        ApiResponse own = new ApiResponse().description("own");
        Operation plain = new Operation().responses(new ApiResponses()
                .addApiResponse("200", new ApiResponse().description("ok")));
        Operation declared = new Operation().responses(new ApiResponses()
                .addApiResponse("default", own));
        OpenAPI openApi = new OpenAPI().paths(new Paths()
                .addPathItem("/a", new PathItem().get(plain))
                .addPathItem("/b", new PathItem().post(declared)));

        config.errorContractCustomizer().customise(openApi);

        ApiResponse added = plain.getResponses().get("default");
        assertEquals("#/components/schemas/Problem",
                added.getContent().get("application/problem+json").getSchema().get$ref());
        assertEquals(own, declared.getResponses().get("default"));
    }
}
