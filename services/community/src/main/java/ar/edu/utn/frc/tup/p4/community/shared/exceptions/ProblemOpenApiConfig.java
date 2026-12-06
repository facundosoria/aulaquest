package ar.edu.utn.frc.tup.p4.community.shared.exceptions;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import java.util.Arrays;
import java.util.List;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Publishes the shape of every error response in the OpenAPI document, with the
 * {@link ErrorCode} values as the {@code enum} of {@code code}, so the front can
 * generate its types and its translation keys from the contract.
 */
@Configuration(proxyBeanMethods = false)
@SuppressWarnings("PMD.CommentSize")
public class ProblemOpenApiConfig {

    /** Name of the component schema that describes a problem document. */
    public static final String PROBLEM_SCHEMA = "Problem";

    /** Name of the component schema that describes one entry of {@code errors}. */
    public static final String FIELD_ERROR_SCHEMA = "ProblemFieldError";

    /**
     * Adds the problem schemas to the generated document.
     *
     * @return the customizer springdoc applies to the document
     */
    @Bean
    OpenApiCustomizer problemSchemaCustomizer() {
        return ProblemOpenApiConfig::addProblemSchemas;
    }

    /**
     * Registers {@value #PROBLEM_SCHEMA} and {@value #FIELD_ERROR_SCHEMA} as component schemas.
     *
     * @param openApi the document being generated
     */
    static void addProblemSchemas(final OpenAPI openApi) {
        if (openApi.getComponents() == null) {
            openApi.setComponents(new Components());
        }
        final List<String> codes = Arrays.stream(ErrorCode.values()).map(Enum::name).toList();

        final Schema<?> params = new ObjectSchema().additionalProperties(true)
                .description("Values the translated message interpolates; {} when there are none.");

        final Schema<?> fieldError = new ObjectSchema()
                .addProperty("field", new StringSchema().description("Name of the invalid field."))
                .addProperty("code", new StringSchema()._enum(codes)
                        .description("Stable code of this field error (VALIDATION_*)."))
                .addProperty("params", params)
                .addProperty("message", new StringSchema()
                        .description("Framework message, kept for compatibility; translate by code."))
                .description("A field-level validation failure. The value the client sent is never returned.");
        openApi.getComponents().addSchemas(FIELD_ERROR_SCHEMA, fieldError);

        final Schema<?> problem = new ObjectSchema()
                .addProperty("type", new StringSchema().description("RFC 9457 type URI."))
                .addProperty("title", new StringSchema())
                .addProperty("status", new IntegerSchema())
                .addProperty("detail", new StringSchema())
                .addProperty("instance", new StringSchema().description("Request path, without query string."))
                .addProperty("code", new StringSchema()._enum(codes)
                        .description("Stable code the front translates by. Never renamed or reused."))
                .addProperty("params", params)
                .addProperty("errors", new ArraySchema().items(new Schema<>().$ref(FIELD_ERROR_SCHEMA))
                        .description("Field errors of a validation failure; empty otherwise."))
                .addProperty("timestamp", new StringSchema().format("date-time")
                        .description("Instant of the failure, ISO-8601 in UTC."))
                .description("application/problem+json document (RFC 9457) of every 4xx/5xx response.");
        openApi.getComponents().addSchemas(PROBLEM_SCHEMA, problem);
    }
}
