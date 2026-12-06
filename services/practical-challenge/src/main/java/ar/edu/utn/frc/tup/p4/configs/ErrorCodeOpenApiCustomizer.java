package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorFieldApi;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.Schema;

import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Publishes the {@link PracticalErrorCode} values each {@code code} field can carry as its
 * {@code enum}: the error body takes the HTTP error codes, the field errors take the
 * {@code VALIDATION_*} field codes and the feedback items take the {@code PRACTICAL_FEEDBACK_*}
 * codes, so no schema lists a code the service never emits there. The members are typed as
 * strings in the Java model so an unknown code never breaks the serialization; the enums are
 * built from {@code values()} so the documentation cannot drift from the code. Codes are
 * never renamed nor reused: a retired code stays in the enum.
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.LooseCoupling", "PMD.AtLeastOneConstructor"})
public final class ErrorCodeOpenApiCustomizer implements OpenApiCustomizer {

    /** Name of the documented field. */
    private static final String CODE = "code";

    /** Prefix of the codes carried by the feedback items. */
    private static final String FEEDBACK_PREFIX = "PRACTICAL_FEEDBACK_";

    /** Prefix of the codes carried by the field errors. */
    private static final String FIELD_PREFIX = "VALIDATION_";

    /** Schemas whose {@code code} field is one of the {@link PracticalErrorCode}, with the codes each can carry. */
    private static final Map<String, Predicate<PracticalErrorCode>> SCHEMAS = Map.of(
            ErrorApi.class.getSimpleName(), code -> !isFeedback(code) && !isField(code),
            ErrorFieldApi.class.getSimpleName(), ErrorCodeOpenApiCustomizer::isField,
            FeedbackItem.class.getSimpleName(), ErrorCodeOpenApiCustomizer::isFeedback);

    @Override
    @SuppressWarnings({"rawtypes", "unchecked"})
    public void customise(OpenAPI openApi) {
        if (openApi.getComponents() == null || openApi.getComponents().getSchemas() == null) {
            return;
        }
        Map<String, Schema> schemas = openApi.getComponents().getSchemas();
        for (Map.Entry<String, Predicate<PracticalErrorCode>> entry : SCHEMAS.entrySet()) {
            List<String> codes = Arrays.stream(PracticalErrorCode.values()).filter(entry.getValue())
                    .map(PracticalErrorCode::code).toList();
            Schema<?> schema = schemas.get(entry.getKey());
            Schema<?> property = schema == null || schema.getProperties() == null ? null
                    : (Schema<?>) schema.getProperties().get(CODE);
            if (property != null) {
                ((Schema<String>) property).setEnum(codes);
            }
        }
    }

    private static boolean isFeedback(PracticalErrorCode code) {
        return code.name().startsWith(FEEDBACK_PREFIX);
    }

    private static boolean isField(PracticalErrorCode code) {
        return code.name().startsWith(FIELD_PREFIX) && code != PracticalErrorCode.VALIDATION_ERROR;
    }
}
