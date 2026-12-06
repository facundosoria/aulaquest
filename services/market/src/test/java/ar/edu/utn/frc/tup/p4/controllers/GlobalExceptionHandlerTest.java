package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.common.FieldErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.ContributionAboveStudentMaxException;
import ar.edu.utn.frc.tup.p4.exceptions.ContributionBelowMinimumException;
import ar.edu.utn.frc.tup.p4.exceptions.ContributionInProgressException;
import ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException;
import ar.edu.utn.frc.tup.p4.exceptions.ChestInvalidParametersException;
import ar.edu.utn.frc.tup.p4.exceptions.ChestLimitReachedException;
import ar.edu.utn.frc.tup.p4.exceptions.ChestNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.ChestStateConflictException;
import ar.edu.utn.frc.tup.p4.exceptions.ChestVersionConflictException;
import ar.edu.utn.frc.tup.p4.models.enums.ChestLimitPeriod;
import ar.edu.utn.frc.tup.p4.models.enums.ChestStatus;
import ar.edu.utn.frc.tup.p4.exceptions.FixedContributionAlreadyMadeException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalAlreadyFundedException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalDurationExceededException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalHoldRejectedException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalInvalidParametersException;
import ar.edu.utn.frc.tup.p4.exceptions.RewardItemTypeNotAllowedException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.OrderNotCancellableException;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.support.RestWire;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class GlobalExceptionHandlerTest {

    private MockMvc mockMvc;

    @RestController
    static class TestController {

        @GetMapping("/test/market-disabled")
        public void throwMarketDisabled() {
            throw new CourseMarketDisabledException("COURSE_PROG4_2026");
        }

        @GetMapping("/test/goal-duration-exceeded")
        public void throwGoalDurationExceeded() {
            throw new GoalDurationExceededException("closes_at",
                    "La fecha de cierre no puede superar la duración máxima permitida (P2M).", "P2M");
        }

        @GetMapping("/test/goal-invalid-parameters")
        public void throwGoalInvalidParameters() {
            throw new GoalInvalidParametersException("Los parámetros de la meta colectiva son inválidos.",
                    List.of(
                            new FieldErrorApi("fixed_amount", "El monto fijo (fixed_amount) está prohibido en modalidad FREE."),
                            new FieldErrorApi("min_contribution", "El monto mínimo de aporte (min_contribution) debe ser mayor o igual a 1.")
                    ));
        }

        @GetMapping("/test/chest-invalid-parameters")
        public void throwChestInvalidParameters() {
            throw new ChestInvalidParametersException(List.of(
                    FieldErrorApi.of("prizes[0].reward_kind", "Los premios de monedas o XP todavía no están disponibles.",
                            MarketErrorCode.VALIDATION_INVALID_VALUE),
                    FieldErrorApi.of("prizes[1].source_offer_id", "El premio de ítem necesita una oferta del curso.",
                            MarketErrorCode.VALIDATION_REQUIRED)));
        }

        @GetMapping("/test/chest-not-found")
        public void throwChestNotFound() {
            throw new ChestNotFoundException(5L, "COURSE_PROG4_2026");
        }

        @GetMapping("/test/chest-limit-reached")
        public void throwChestLimitReached() {
            throw new ChestLimitReachedException(7L, 2, ChestLimitPeriod.WEEK);
        }

        @GetMapping("/test/chest-state-conflict-field")
        public void throwChestStateConflictWithField() {
            throw new ChestStateConflictException(ChestStatus.PUBLISHED, "prizes",
                    "No se pueden cambiar los premios de un cofre publicado.");
        }

        @GetMapping("/test/chest-state-conflict")
        public void throwChestStateConflict() {
            throw new ChestStateConflictException(ChestStatus.DRAFT, null,
                    "Solo se puede desactivar un cofre publicado.");
        }

        @GetMapping("/test/chest-version-conflict")
        public void throwChestVersionConflict() {
            throw new ChestVersionConflictException(3L, null);
        }

        @GetMapping("/test/reward-item-type-not-allowed")
        public void throwRewardItemTypeNotAllowed() {
            throw new RewardItemTypeNotAllowedException("reward_item.item_type",
                    "No se permiten recompensas de tipo LIFE en metas colectivas (D28).");
        }

        @GetMapping("/test/goal-not-found")
        public void throwGoalNotFound() {
            throw new ar.edu.utn.frc.tup.p4.exceptions.GoalNotFoundException(
                    "La meta colectiva con id '99' no existe en el curso 'c-1'.");
        }

        @GetMapping("/test/goal-edit-not-allowed-field")
        public void throwGoalEditNotAllowedWithField() {
            throw new ar.edu.utn.frc.tup.p4.exceptions.GoalEditNotAllowedException("target_amount",
                    "El monto objetivo solo puede reducirse en una meta con aportes.");
        }

        @GetMapping("/test/goal-edit-not-allowed")
        public void throwGoalEditNotAllowedWithoutField() {
            throw new ar.edu.utn.frc.tup.p4.exceptions.GoalEditNotAllowedException(
                    "No se puede editar una meta en estado SETTLING.");
        }

        @GetMapping("/test/goal-not-open")
        public void throwGoalNotOpen() {
            throw new ar.edu.utn.frc.tup.p4.exceptions.GoalNotOpenException(
                    "La meta colectiva no se encuentra en estado OPEN.");
        }

        @GetMapping("/test/goal-hold-rejected")
        public void throwGoalHoldRejected() {
            throw new GoalHoldRejectedException(org.springframework.http.HttpStatus.CONFLICT,
                    MarketErrorCode.MARKET_HOLD_REJECTED,
                    java.util.Map.of("holdReason", "INVALID_TTL"),
                    "El tiempo de vigencia de la reserva de monedas es inválido.");
        }

        @GetMapping("/test/goal-already-funded")
        public void throwGoalAlreadyFunded() {
            throw new GoalAlreadyFundedException(7L);
        }

        @GetMapping("/test/contribution-in-progress")
        public void throwContributionInProgress() {
            throw new ContributionInProgressException(7L);
        }

        @GetMapping("/test/contribution-above-student-max")
        public void throwContributionAboveStudentMax() {
            throw new ContributionAboveStudentMaxException(7L, new BigDecimal("200"));
        }

        @GetMapping("/test/fixed-contribution-already-made")
        public void throwFixedContributionAlreadyMade() {
            throw new FixedContributionAlreadyMadeException(7L);
        }

        @GetMapping("/test/contribution-below-minimum")
        public void throwContributionBelowMinimum() {
            throw new ContributionBelowMinimumException(7L, new BigDecimal("10"));
        }

        @GetMapping("/test/order-not-cancellable")
        public void throwOrderNotCancellable() {
            throw new OrderNotCancellableException(42L, OrderStatus.ITEM_PROVISIONED);
        }
    }

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.standaloneSetup(new TestController())
                .setMessageConverters(RestWire.converter())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("handleCourseMarketDisabled produces 403 problem+json with CODE in error field")
    void handleCourseMarketDisabledProducesExpectedProblemDetail() throws Exception {
        mockMvc.perform(get("/test/market-disabled"))
                .andExpect(status().isForbidden())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/problem+json"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/course-market-disabled"))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.title").value("Forbidden"))
                .andExpect(jsonPath("$.error").value("COURSE_MARKET_DISABLED"))
                .andExpect(jsonPath("$.detail").value(
                        "El Mercado del curso COURSE_PROG4_2026 no está habilitado: la cohorte no está activa. "
                                + "No se puede ver el catálogo, publicar, editar ni comprar."))
                .andExpect(jsonPath("$.instance").value("/test/market-disabled"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }

    @Test
    @DisplayName("handleGoalDurationExceeded produces 400 problem+json with goal-duration-exceeded type")
    void handleGoalDurationExceededProducesExpectedProblemDetail() throws Exception {
        mockMvc.perform(get("/test/goal-duration-exceeded"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/problem+json"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/goal-duration-exceeded"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.detail").value("La fecha de cierre no puede superar la duración máxima permitida (P2M)."))
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("closes_at"))
                .andExpect(jsonPath("$.errors[0].code").value("MARKET_GOAL_DURATION_EXCEEDED"))
                .andExpect(jsonPath("$.errors[0].params.maxDuration").value("P2M"))
                .andExpect(jsonPath("$.errors[0].message").value("La fecha de cierre no puede superar la duración máxima permitida (P2M)."))
                .andExpect(jsonPath("$.instance").value("/test/goal-duration-exceeded"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }

    @Test
    @DisplayName("handleGoalInvalidParameters produces 400 problem+json with goal-invalid-parameters type and field errors")
    void handleGoalInvalidParametersProducesExpectedProblemDetail() throws Exception {
        mockMvc.perform(get("/test/goal-invalid-parameters"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/problem+json"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/goal-invalid-parameters"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.detail").value("Los parámetros de la meta colectiva son inválidos."))
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("fixed_amount"))
                .andExpect(jsonPath("$.errors[0].message").value("El monto fijo (fixed_amount) está prohibido en modalidad FREE."))
                .andExpect(jsonPath("$.errors[1].field").value("min_contribution"))
                .andExpect(jsonPath("$.errors[1].message").value("El monto mínimo de aporte (min_contribution) debe ser mayor o igual a 1."))
                .andExpect(jsonPath("$.instance").value("/test/goal-invalid-parameters"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }

    @Test
    @DisplayName("handleChestInvalidParameters produces 400 problem+json with every chest field error")
    void handleChestInvalidParametersProducesEveryFieldError() throws Exception {
        mockMvc.perform(get("/test/chest-invalid-parameters"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/problem+json"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/chest-invalid-parameters"))
                .andExpect(jsonPath("$.detail").value(ChestInvalidParametersException.DEFAULT_MESSAGE))
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors.length()").value(2))
                .andExpect(jsonPath("$.errors[0].field").value("prizes[0].reward_kind"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_INVALID_VALUE"))
                .andExpect(jsonPath("$.errors[1].field").value("prizes[1].source_offer_id"))
                .andExpect(jsonPath("$.errors[1].code").value("VALIDATION_REQUIRED"));
    }

    @Test
    @DisplayName("handleChestNotFound produces 404 problem+json with chest-not-found type")
    void handleChestNotFoundProducesExpectedProblemDetail() throws Exception {
        mockMvc.perform(get("/test/chest-not-found"))
                .andExpect(status().isNotFound())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/problem+json"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/chest-not-found"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("El cofre 5 no existe en el curso COURSE_PROG4_2026."))
                .andExpect(jsonPath("$.code").value("MARKET_CHEST_NOT_FOUND"))
                .andExpect(jsonPath("$.params.chestId").value(5))
                .andExpect(jsonPath("$.params.courseId").value("COURSE_PROG4_2026"))
                .andExpect(jsonPath("$.instance").value("/test/chest-not-found"));
    }

    @Test
    @DisplayName("handleChestLimitReached produces 422 problem+json with the limit params (US-12004 T03)")
    void handleChestLimitReachedProducesExpectedProblemDetail() throws Exception {
        mockMvc.perform(get("/test/chest-limit-reached"))
                .andExpect(status().is(422))
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/problem+json"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/chest-limit-reached"))
                .andExpect(jsonPath("$.status").value(422))
                .andExpect(jsonPath("$.detail").value(
                        "Ya llegaste al máximo de 2 compras por semana de este cofre. No se te cobró nada."))
                .andExpect(jsonPath("$.code").value("MARKET_CHEST_LIMIT_REACHED"))
                .andExpect(jsonPath("$.params.chestId").value(7))
                .andExpect(jsonPath("$.params.maxPerStudent").value(2))
                .andExpect(jsonPath("$.params.period").value("WEEK"))
                .andExpect(jsonPath("$.instance").value("/test/chest-limit-reached"));
    }

    @Test
    @DisplayName("handleChestStateConflict with field produces 409 problem+json with the field error")
    void handleChestStateConflictWithFieldProducesFieldError() throws Exception {
        mockMvc.perform(get("/test/chest-state-conflict-field"))
                .andExpect(status().isConflict())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/problem+json"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/chest-state-conflict"))
                .andExpect(jsonPath("$.detail").value("No se pueden cambiar los premios de un cofre publicado."))
                .andExpect(jsonPath("$.code").value("MARKET_CHEST_STATE_CONFLICT"))
                .andExpect(jsonPath("$.params.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.params.field").value("prizes"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value("prizes"))
                .andExpect(jsonPath("$.errors[0].code").value("MARKET_CHEST_STATE_CONFLICT"));
    }

    @Test
    @DisplayName("handleChestStateConflict without field produces 409 problem+json without field errors")
    void handleChestStateConflictWithoutFieldHasNoFieldErrors() throws Exception {
        mockMvc.perform(get("/test/chest-state-conflict"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/chest-state-conflict"))
                .andExpect(jsonPath("$.detail").value("Solo se puede desactivar un cofre publicado."))
                .andExpect(jsonPath("$.code").value("MARKET_CHEST_STATE_CONFLICT"))
                .andExpect(jsonPath("$.params.status").value("DRAFT"))
                .andExpect(jsonPath("$.params.field").doesNotExist())
                .andExpect(jsonPath("$.errors").isEmpty());
    }

    @Test
    @DisplayName("handleChestVersionConflict produces 409 problem+json with the current version")
    void handleChestVersionConflictProducesCurrentVersion() throws Exception {
        mockMvc.perform(get("/test/chest-version-conflict"))
                .andExpect(status().isConflict())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/problem+json"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/chest-version-conflict"))
                .andExpect(jsonPath("$.detail").value(ChestVersionConflictException.DEFAULT_MESSAGE))
                .andExpect(jsonPath("$.code").value("MARKET_CHEST_VERSION_CONFLICT"))
                .andExpect(jsonPath("$.params.currentVersion").value(3));
    }

    @Test
    @DisplayName("handleRewardItemTypeNotAllowed produces 400 problem+json with reward-item-type-not-allowed type")
    void handleRewardItemTypeNotAllowedProducesExpectedProblemDetail() throws Exception {
        mockMvc.perform(get("/test/reward-item-type-not-allowed"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/problem+json"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/reward-item-type-not-allowed"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.detail").value("No se permiten recompensas de tipo LIFE en metas colectivas (D28)."))
                .andExpect(jsonPath("$.code").value("MARKET_GOAL_REWARD_TYPE_NOT_ALLOWED"))
                .andExpect(jsonPath("$.errors[0].field").value("reward_item.item_type"))
                .andExpect(jsonPath("$.errors[0].code").value("MARKET_GOAL_REWARD_TYPE_NOT_ALLOWED"))
                .andExpect(jsonPath("$.errors[0].message").value("No se permiten recompensas de tipo LIFE en metas colectivas (D28)."))
                .andExpect(jsonPath("$.instance").value("/test/reward-item-type-not-allowed"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }

    @Test
    @DisplayName("handleGoalNotFound produces 404 problem+json with goal-not-found type")
    void handleGoalNotFoundProducesExpectedProblemDetail() throws Exception {
        mockMvc.perform(get("/test/goal-not-found"))
                .andExpect(status().isNotFound())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/problem+json"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/goal-not-found"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.title").value("Not Found"))
                .andExpect(jsonPath("$.detail").value("La meta colectiva con id '99' no existe en el curso 'c-1'."))
                .andExpect(jsonPath("$.code").value("MARKET_GOAL_NOT_FOUND"))
                .andExpect(jsonPath("$.instance").value("/test/goal-not-found"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }

    @Test
    @DisplayName("handleGoalEditNotAllowed with field produces 409 problem+json with goal-edit-not-allowed type and field error")
    void handleGoalEditNotAllowedWithFieldProducesExpectedProblemDetail() throws Exception {
        mockMvc.perform(get("/test/goal-edit-not-allowed-field"))
                .andExpect(status().isConflict())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/problem+json"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/goal-edit-not-allowed"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.detail").value("El monto objetivo solo puede reducirse en una meta con aportes."))
                .andExpect(jsonPath("$.code").value("MARKET_GOAL_EDIT_NOT_ALLOWED"))
                .andExpect(jsonPath("$.params.field").value("target_amount"))
                .andExpect(jsonPath("$.errors[0].field").value("target_amount"))
                .andExpect(jsonPath("$.errors[0].code").value("MARKET_GOAL_EDIT_NOT_ALLOWED"))
                .andExpect(jsonPath("$.errors[0].message").value("El monto objetivo solo puede reducirse en una meta con aportes."))
                .andExpect(jsonPath("$.instance").value("/test/goal-edit-not-allowed-field"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }

    @Test
    @DisplayName("handleGoalEditNotAllowed without field produces 409 problem+json with goal-edit-not-allowed type")
    void handleGoalEditNotAllowedWithoutFieldProducesExpectedProblemDetail() throws Exception {
        mockMvc.perform(get("/test/goal-edit-not-allowed"))
                .andExpect(status().isConflict())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/problem+json"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/goal-edit-not-allowed"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.detail").value("No se puede editar una meta en estado SETTLING."))
                .andExpect(jsonPath("$.code").value("MARKET_GOAL_EDIT_NOT_ALLOWED"))
                .andExpect(jsonPath("$.errors").isEmpty())
                .andExpect(jsonPath("$.instance").value("/test/goal-edit-not-allowed"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }

    @Test
    @DisplayName("handleGoalNotOpen produces 409 problem+json with goal-not-open type")
    void handleGoalNotOpenProducesExpectedProblemDetail() throws Exception {
        mockMvc.perform(get("/test/goal-not-open"))
                .andExpect(status().isConflict())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/problem+json"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/goal-not-open"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.detail").value("La meta colectiva no se encuentra en estado OPEN."))
                .andExpect(jsonPath("$.code").value("MARKET_GOAL_NOT_OPEN"))
                .andExpect(jsonPath("$.instance").value("/test/goal-not-open"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }

    @Test
    @DisplayName("handleGoalHoldRejected produces 409 problem+json with goal-hold-rejected type and holdReason")
    void handleGoalHoldRejectedProducesExpectedProblemDetail() throws Exception {
        mockMvc.perform(get("/test/goal-hold-rejected"))
                .andExpect(status().isConflict())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/problem+json"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/goal-hold-rejected"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.detail").value("El tiempo de vigencia de la reserva de monedas es inválido."))
                .andExpect(jsonPath("$.code").value("MARKET_HOLD_REJECTED"))
                .andExpect(jsonPath("$.params.holdReason").value("INVALID_TTL"))
                .andExpect(jsonPath("$.instance").value("/test/goal-hold-rejected"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }

    @Test
    @DisplayName("handleGoalAlreadyFunded produces 409 problem+json with goal-already-funded type")
    void handleGoalAlreadyFundedProducesExpectedProblemDetail() throws Exception {
        mockMvc.perform(get("/test/goal-already-funded"))
                .andExpect(status().isConflict())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/problem+json"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/goal-already-funded"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.detail").value("La meta '7' ya alcanzó su monto."))
                .andExpect(jsonPath("$.code").value("MARKET_GOAL_ALREADY_FUNDED"))
                .andExpect(jsonPath("$.params").isEmpty())
                .andExpect(jsonPath("$.errors").isEmpty())
                .andExpect(jsonPath("$.instance").value("/test/goal-already-funded"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }

    @Test
    @DisplayName("handleContributionInProgress produces 409 problem+json with contribution-in-progress type")
    void handleContributionInProgressProducesExpectedProblemDetail() throws Exception {
        mockMvc.perform(get("/test/contribution-in-progress"))
                .andExpect(status().isConflict())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/problem+json"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/contribution-in-progress"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.detail").value("Ya tenés un aporte en curso en la meta '7'. Esperá a que termine."))
                .andExpect(jsonPath("$.code").value("MARKET_CONTRIBUTION_IN_PROGRESS"))
                .andExpect(jsonPath("$.params").isEmpty())
                .andExpect(jsonPath("$.errors").isEmpty())
                .andExpect(jsonPath("$.instance").value("/test/contribution-in-progress"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }

    @Test
    @DisplayName("handleContributionAboveStudentMax produces 409 problem+json with the max param")
    void handleContributionAboveStudentMaxProducesExpectedProblemDetail() throws Exception {
        mockMvc.perform(get("/test/contribution-above-student-max"))
                .andExpect(status().isConflict())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/problem+json"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/contribution-above-student-max"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.detail").value("Ya alcanzaste el tope de 200 monedas por alumno en la meta '7'."))
                .andExpect(jsonPath("$.code").value("MARKET_CONTRIBUTION_ABOVE_STUDENT_MAX"))
                .andExpect(jsonPath("$.params.max").value(200))
                .andExpect(jsonPath("$.errors").isEmpty())
                .andExpect(jsonPath("$.instance").value("/test/contribution-above-student-max"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }

    @Test
    @DisplayName("handleFixedContributionAlreadyMade produces 409 problem+json with fixed-contribution-already-made type")
    void handleFixedContributionAlreadyMadeProducesExpectedProblemDetail() throws Exception {
        mockMvc.perform(get("/test/fixed-contribution-already-made"))
                .andExpect(status().isConflict())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/problem+json"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/fixed-contribution-already-made"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.detail").value("Ya hiciste tu aporte de cuota fija en la meta '7'."))
                .andExpect(jsonPath("$.code").value("MARKET_FIXED_CONTRIBUTION_ALREADY_MADE"))
                .andExpect(jsonPath("$.params").isEmpty())
                .andExpect(jsonPath("$.errors").isEmpty())
                .andExpect(jsonPath("$.instance").value("/test/fixed-contribution-already-made"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }

    @Test
    @DisplayName("handleContributionBelowMinimum produces 400 problem+json with the min param")
    void handleContributionBelowMinimumProducesExpectedProblemDetail() throws Exception {
        mockMvc.perform(get("/test/contribution-below-minimum"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/problem+json"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/contribution-below-minimum"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.detail").value(
                        "El primer aporte a la meta '7' tiene que ser de al menos 10 monedas."))
                .andExpect(jsonPath("$.code").value("MARKET_CONTRIBUTION_BELOW_MINIMUM"))
                .andExpect(jsonPath("$.params.min").value(10))
                .andExpect(jsonPath("$.errors").isEmpty())
                .andExpect(jsonPath("$.instance").value("/test/contribution-below-minimum"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }

    @Test
    @DisplayName("handleOrderNotCancellable produces 409 problem+json with CODE in error field")
    void handleOrderNotCancellableProducesExpectedProblemDetail() throws Exception {
        mockMvc.perform(get("/test/order-not-cancellable"))
                .andExpect(status().isConflict())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/problem+json"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/order-not-cancellable"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.error").value("ORDER_NOT_CANCELLABLE"))
                .andExpect(jsonPath("$.detail").value(
                        "La orden 42 no puede cancelarse porque su estado actual es ITEM_PROVISIONED."))
                .andExpect(jsonPath("$.instance").value("/test/order-not-cancellable"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }
}
