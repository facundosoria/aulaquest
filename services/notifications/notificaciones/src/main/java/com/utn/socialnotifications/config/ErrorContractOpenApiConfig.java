package com.utn.socialnotifications.config;

import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import java.util.Arrays;
import java.util.List;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Documents the common error contract in the OpenAPI: a {@code Problem} schema
 * whose {@code code} is the enum of every {@link NotificationsErrorCode}, and a
 * {@code default} problem+json response on every operation that lacks one.
 */
@Configuration
@SuppressWarnings("PMD.AtLeastOneConstructor")
public class ErrorContractOpenApiConfig {

    /** Schema name of an error body. */
    public static final String PROBLEM_SCHEMA = "Problem";

    /** Schema name of an {@code errors[]} entry. */
    public static final String FIELD_ERROR_SCHEMA = "FieldError";

    /** Media type of every error body. */
    private static final String PROBLEM_JSON = "application/problem+json";

    /** Property holding the error code. */
    private static final String CODE = "code";

    /** Property holding the variable data. */
    private static final String PARAMS = "params";

    /** Reference prefix of component schemas. */
    private static final String SCHEMA_REF = "#/components/schemas/";

    /**
     * Adds the error schemas and the default error response.
     *
     * @return the customizer.
     */
    @Bean
    public OpenApiCustomizer errorContractCustomizer() {
        return openApi -> {
            if (openApi.getComponents() == null) {
                openApi.setComponents(new Components());
            }
            openApi.getComponents()
                    .addSchemas(FIELD_ERROR_SCHEMA, fieldErrorSchema())
                    .addSchemas(PROBLEM_SCHEMA, problemSchema());
            if (openApi.getPaths() == null) {
                return;
            }
            openApi.getPaths().values().forEach(path -> path.readOperations().forEach(operation -> {
                if (operation.getResponses() != null && !operation.getResponses().containsKey("default")) {
                    operation.getResponses().addApiResponse("default", defaultResponse());
                }
            }));
        };
    }

    /**
     * Lists every code of the contract, in declaration order.
     *
     * @return code names.
     */
    public static List<String> codes() {
        return Arrays.stream(NotificationsErrorCode.values()).map(Enum::name).toList();
    }

    private static Schema<?> codeSchema() {
        StringSchema code = new StringSchema();
        code.setEnum(codes());
        code.setDescription("Stable error identifier. The frontend picks the translated text by this value only.");
        return code;
    }

    private static Schema<?> fieldErrorSchema() {
        return new ObjectSchema()
                .addProperty("field", new StringSchema().description("Field name as it travels on the wire."))
                .addProperty(CODE, codeSchema())
                .addProperty(PARAMS, new ObjectSchema().description("min, max or allowed when they apply."))
                .required(List.of("field", CODE, PARAMS));
    }

    private static Schema<?> problemSchema() {
        return new ObjectSchema()
                .description("RFC 9457 problem with the common error contract fields.")
                .addProperty("type", new StringSchema())
                .addProperty("title", new StringSchema())
                .addProperty("status", new IntegerSchema())
                .addProperty("detail", new StringSchema().description("For humans and debugging only."))
                .addProperty("instance", new StringSchema())
                .addProperty(CODE, codeSchema())
                .addProperty(PARAMS, new ObjectSchema().description("Variable data of the message, camelCase keys."))
                .addProperty("errors", new ArraySchema().items(new Schema<>().$ref(SCHEMA_REF + FIELD_ERROR_SCHEMA)))
                .addProperty("timestamp", new StringSchema().format("date-time"))
                .addProperty("requestId", new StringSchema())
                .required(List.of("type", "title", "status", "detail", CODE, PARAMS, "errors", "timestamp"));
    }

    private static ApiResponse defaultResponse() {
        return new ApiResponse()
                .description("Error in the common contract shape.")
                .content(new Content().addMediaType(PROBLEM_JSON,
                        new MediaType().schema(new Schema<>().$ref(SCHEMA_REF + PROBLEM_SCHEMA))));
    }
}
