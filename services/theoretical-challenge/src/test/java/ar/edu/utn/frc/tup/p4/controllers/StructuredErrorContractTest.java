package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.configs.BulkCorrectionSettings;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.corrections.BulkRectifyRequest;
import ar.edu.utn.frc.tup.p4.exceptions.FieldRuleViolationException;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.BulkRectifyMode;
import ar.edu.utn.frc.tup.p4.models.CorrectionReasonLimits;
import ar.edu.utn.frc.tup.p4.services.BulkRectificationValidator;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.http.HttpStatus;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/** Etapa 2 / issue #93: el contrato distingue causas y datos sin interpretar el mensaje de compatibilidad. */
class StructuredErrorContractTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler(Clock.systemUTC(), new SimpleMeterRegistry());

    private final JsonMapper mapper = JsonMapper.builder().build();

    @ParameterizedTest
    @EnumSource(value = TheoryErrorCode.class, names = {"THEORY_CORRECTION_DEADLINE_PASSED",
        "THEORY_CORRECTION_BULK_TOO_LARGE", "THEORY_INTEGRITY_FLAG_RESOLVED", "THEORY_INTEGRITY_ANNUL_NEEDS_CORRECTION"})
    @DisplayName("HU82/HU56/HU117: codigo y status no dependen de la ortografia del mensaje")
    void knownCauseDoesNotDependOnWording(final TheoryErrorCode code) {
        final Map<String, Object> params = code == TheoryErrorCode.THEORY_CORRECTION_BULK_TOO_LARGE
                ? Map.of("max", 37) : Map.of();
        final var response = handler.withStatus(new TheoryException(code, "Otra redaccion de compatibilidad", params));
        final ErrorApi body = response.getBody();

        assertThat(response.getStatusCode()).isEqualTo(code.status());
        assertThat(response.getHeaders().getContentType().toString()).isEqualTo("application/problem+json");
        assertThat(body.getCode()).isEqualTo(code.name());
        assertThat(body.getParams()).isEqualTo(params);
        assertThat(body.getErrors()).isEmpty();
        assertThat(body.getMessage()).isEqualTo("Otra redaccion de compatibilidad");
        assertThat(body.getDetail()).isEqualTo(body.getMessage());
    }

    @Test
    @DisplayName("HU56 / CI-75: el contrato entrega el tope configurado, sin fijarlo en 100 ni cambiar el mensaje anterior")
    void bulkLimitComesFromConfiguration() {
        final var validator = new BulkRectificationValidator(new BulkCorrectionSettings(37));
        final var request = request(Collections.nCopies(38, UUID.randomUUID()), "Motivo valido");
        final TheoryException rejection = catchThrowableOfType(TheoryException.class, () -> validator.validate(request));
        final ErrorApi body = handler.withStatus(rejection).getBody();

        assertThat(body.getStatus()).isEqualTo(400);
        assertThat(body.getCode()).isEqualTo("THEORY_CORRECTION_BULK_TOO_LARGE");
        assertThat(body.getParams()).containsExactlyEntriesOf(Map.of("max", 37));
        assertThat(body.getMessage()).isEqualTo("correction_ids: correction.bulk.too_large");
    }

    @Test
    @DisplayName("HU34/HU56: el motivo opcional conserva campo, regla y maximo sin agregar parametros al mensaje legado")
    void reasonRuleSurvivesSerialization() {
        final var validator = new BulkRectificationValidator(new BulkCorrectionSettings(100));
        final String tooLong = "a".repeat(CorrectionReasonLimits.MANUAL_MAX_CODE_POINTS + 1);
        final FieldRuleViolationException rejection = catchThrowableOfType(FieldRuleViolationException.class,
                () -> validator.validate(request(List.of(UUID.randomUUID()), tooLong)));
        final ErrorApi body = handler.withStatus(rejection).getBody();
        final var json = mapper.valueToTree(body);

        assertThat(body.getStatus()).isEqualTo(400);
        assertThat(body.getCode()).isEqualTo("BAD_REQUEST");
        assertThat(body.getMessage()).isEqualTo("reason: correction.reason.too_long");
        assertThat(json.at("/errors/0/field").asText()).isEqualTo("reason");
        assertThat(json.at("/errors/0/params/rule").asText()).isEqualTo("correction.reason.too_long");
        assertThat(json.at("/errors/0/params/max").asInt()).isEqualTo(CorrectionReasonLimits.MANUAL_MAX_CODE_POINTS);
    }

    @Test
    @DisplayName("HU108: el origen de importacion conserva field y rule aunque el mensaje no tenga ese formato")
    void fieldRuleIsDataRatherThanParsedText() {
        final var rejection = new FieldRuleViolationException(HttpStatus.BAD_REQUEST, "origin.course_cohort_id",
                "item.origin.course_mismatch", Map.of(), "La redaccion puede cambiar", null);
        final ErrorApi body = handler.withStatus(rejection).getBody();

        assertThat(body.getErrors()).singleElement().satisfies(error -> {
            assertThat(error.field()).isEqualTo("origin.course_cohort_id");
            assertThat(error.params()).containsEntry("rule", "item.origin.course_mismatch");
        });
        assertThat(body.getMessage()).isEqualTo("La redaccion puede cambiar");
    }

    @Test
    @DisplayName("HU93: un limite multipart desconocido no inventa maxBytes")
    void multipartLimitIsOnlyPublishedWhenKnown() {
        final ErrorApi known = handler.fileTooLarge(new MaxUploadSizeExceededException(4096)).getBody();
        final ErrorApi unknown = handler.fileTooLarge(new MaxUploadSizeExceededException(-1)).getBody();

        assertThat(known.getErrors()).singleElement().satisfies(error ->
                assertThat(error.params()).containsEntry("maxBytes", 4096L));
        assertThat(unknown.getErrors()).singleElement().satisfies(error ->
                assertThat(error.params()).doesNotContainKey("maxBytes"));
        assertThat(known.getMessage()).isEqualTo("file: item_import.file.too_large");
        assertThat(unknown.getMessage()).isEqualTo(known.getMessage());
    }

    @Test
    @DisplayName("HU116/HU117: un conflicto generico no se convierte en alerta resuelta por lo que diga su frase")
    void genericConflictRemainsGeneric() {
        final ErrorApi body = handler.withStatus(new ResponseStatusException(HttpStatus.CONFLICT,
                "la alerta ya fue resuelta")).getBody();
        assertThat(body.getCode()).isEqualTo("CONFLICT");
        assertThat(body.getErrors()).isEmpty();
    }

    private static BulkRectifyRequest request(final List<UUID> ids, final String reason) {
        return new BulkRectifyRequest(UUID.randomUUID(), 1L, ids, BulkRectifyMode.POINTS, BigDecimal.TEN, reason);
    }
}
