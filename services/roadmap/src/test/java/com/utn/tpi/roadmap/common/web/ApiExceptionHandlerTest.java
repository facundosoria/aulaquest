package com.utn.tpi.roadmap.common.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pruebas unitarias para ApiExceptionHandler y ProblemDetail enriquecido (#214).
 */
class ApiExceptionHandlerTest {

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new TestErrorController())
                .setControllerAdvice(new ApiExceptionHandler())
                .build();
    }

    @Test
    void apiExceptionSetsCodeAndParamsAndTraceId() throws Exception {
        UUID nodeId = UUID.randomUUID();
        mvc.perform(get("/test/node-not-found?id=" + nodeId)
                        .header("traceparent", "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ROADMAP_NODE_NOT_FOUND"))
                .andExpect(jsonPath("$.params.nodeId").value(nodeId.toString()))
                .andExpect(jsonPath("$.errors").isArray())
                .andExpect(jsonPath("$.errors").isEmpty())
                .andExpect(jsonPath("$.timestamp").isString())
                .andExpect(jsonPath("$.trace_id").value("4bf92f3577b34da6a3ce929d0e0e4736"));
    }

    @Test
    void validationErrorSetsRequiredValidationCode() throws Exception {
        mvc.perform(post("/test/validation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value("name"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_REQUIRED"))
                .andExpect(jsonPath("$.errors[0].params").isMap());
    }

    @Test
    void validationErrorSetsSizeBoundsAndTooShortCode() throws Exception {
        mvc.perform(post("/test/validation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"ok\",\"code\":\"ab\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("code"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_TOO_SHORT"))
                .andExpect(jsonPath("$.errors[0].params.min").value(3))
                .andExpect(jsonPath("$.errors[0].params.max").value(5));
    }

    @Test
    void serviceUnavailableSetsDependencyAndResource() throws Exception {
        mvc.perform(get("/test/service-unavailable"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"))
                .andExpect(jsonPath("$.params.dependency").value("courses"))
                .andExpect(jsonPath("$.params.resource").value("catalog"));
    }

    @Test
    void methodNotAllowedCarriesMethodParam() throws Exception {
        mvc.perform(post("/test/node-not-found"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"))
                .andExpect(jsonPath("$.params.method").value("POST"));
    }

    @Test
    void unsupportedMediaTypeSetsItsCode() throws Exception {
        mvc.perform(post("/test/validation")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("nope"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));
    }

    @Test
    void unexpectedExceptionBecomesInternalErrorWithoutDetails() throws Exception {
        mvc.perform(get("/test/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(content().string(Matchers.not(Matchers.containsString("boom secret"))));
    }

    @Test
    void validationErrorSetsOutOfRangeWithMin() throws Exception {
        mvc.perform(post("/test/validation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"ok\",\"code\":\"abc\",\"order\":0,\"seats\":5}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value("order"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_OUT_OF_RANGE"))
                .andExpect(jsonPath("$.errors[0].params.min").value(1));
    }

    @Test
    void validationErrorSetsOutOfRangeWithMax() throws Exception {
        mvc.perform(post("/test/validation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"ok\",\"code\":\"abc\",\"order\":1,\"seats\":11}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value("seats"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_OUT_OF_RANGE"))
                .andExpect(jsonPath("$.errors[0].params.max").value(10));
    }

    record SampleBody(@NotBlank String name, @Size(min = 3, max = 5) String code,
                      @Min(1) Integer order, @Max(10) Integer seats) {}

    @RestController
    static class TestErrorController {

        @GetMapping("/test/node-not-found")
        void nodeNotFound(UUID id) {
            throw new ApiException(HttpStatus.NOT_FOUND, "node.not-found", id);
        }

        @PostMapping("/test/validation")
        void validate(@Valid @RequestBody SampleBody body) {
        }

        @GetMapping("/test/service-unavailable")
        void unavailable() {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "courses.catalog-unavailable");
        }

        @GetMapping("/test/boom")
        void boom() {
            throw new IllegalStateException("boom secret");
        }
    }
}
