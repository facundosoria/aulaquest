package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.exceptions.BankHoldNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.BankHoldUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogValidationException;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.LegacyOfferReadOnlyException;
import ar.edu.utn.frc.tup.p4.exceptions.LifeCapReachedException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.MarketException;
import ar.edu.utn.frc.tup.p4.exceptions.OfferStockConflictException;
import ar.edu.utn.frc.tup.p4.exceptions.OfferUpdateNotAllowedException;
import ar.edu.utn.frc.tup.p4.exceptions.LlmCreditMarketException;
import ar.edu.utn.frc.tup.p4.exceptions.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.StatusChangeAdminOnlyException;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.support.RestWire;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Contract of the common error body (US-9515, issue #195): every problem
 * carries {@code code}, {@code params}, {@code errors} and a zoned
 * {@code timestamp}, causes that shared a slug have their own code, field
 * validation is coded, and the legacy fields the frontend reads stay put.
 */
class ErrorContractHandlerTest {

    private static final String UTC_INSTANT = "\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z";

    private MockMvc mockMvc;

    /** Body exercising each constraint family. */
    static class Body {

        @NotNull(message = "El nombre es obligatorio.")
        @Size(max = 5, message = "El nombre es demasiado largo.")
        @JsonProperty("custom_name")
        private String customName;

        @Positive
        @Max(value = 10, message = "Máximo 10.")
        @JsonProperty("total_stock")
        private Integer totalStock;

        @JsonProperty("unlimited_stock")
        private Boolean unlimitedStock;

        @JsonProperty("item_type")
        private ItemType itemType;

        public String getCustomName() {
            return customName;
        }

        public Integer getTotalStock() {
            return totalStock;
        }

        public Boolean getUnlimitedStock() {
            return unlimitedStock;
        }

        public ItemType getItemType() {
            return itemType;
        }

        @JsonIgnore
        @AssertTrue(message = "unlimitedStock y totalStock son mutuamente excluyentes")
        public boolean isStockSelectionValid() {
            return !(Boolean.TRUE.equals(unlimitedStock) && totalStock != null);
        }
    }

    @RestController
    static class TestController {

        @GetMapping("/test/bank-hold-unavailable")
        public void bankHoldUnavailable() {
            throw new BankHoldUnavailableException("Accounting hold query unavailable for holdId=hold-123");
        }

        @GetMapping("/test/bank-hold-not-found")
        public void bankHoldNotFound() {
            throw new BankHoldNotFoundException("Hold not found in Accounting: hold-123");
        }

        @GetMapping("/test/service-token")
        public void serviceToken() {
            throw new ServiceTokenUnavailableException("APP_CLIENT_SECRET is blank");
        }

        @GetMapping("/test/courses-down")
        public void coursesDown() {
            throw new CourseServiceUnavailableException();
        }

        @GetMapping("/test/llm-down")
        public void llmDown() {
            throw new LlmCreditMarketException("pool link failed for org secret-org", "timeout", null, true, true);
        }

        @GetMapping("/test/illegal-argument")
        public void illegalArgument() {
            throw new IllegalArgumentException("holdId must not be null or blank");
        }

        @GetMapping("/test/invalid-request")
        public void invalidRequest() {
            throw new InvalidRequestException("from", "La fecha 'from' no puede ser posterior a 'to'.",
                    MarketErrorCode.MARKET_DATE_RANGE_INVALID,
                    MarketException.params("from", "2026-10-10", "to", "2026-10-01"));
        }

        @GetMapping("/test/stock-below-committed")
        public void stockBelowCommitted() {
            throw new OfferUpdateNotAllowedException(HttpStatus.BAD_REQUEST, MarketErrorCode.MARKET_STOCK_BELOW_COMMITTED,
                    MarketException.params("unitsSold", 3, "reservedUnits", 2), "totalStock",
                    "Stock must cover sold units (3) and reserved units (2).");
        }

        @GetMapping("/test/expired-not-reactivable")
        public void expiredNotReactivable() {
            throw new OfferUpdateNotAllowedException(HttpStatus.BAD_REQUEST,
                    MarketErrorCode.MARKET_OFFER_EXPIRED_NOT_REACTIVABLE, MarketException.params("offerId", 7L), "active",
                    "Una oferta vencida no puede reactivarse; publique una nueva oferta");
        }

        @GetMapping("/test/purchases-in-flight")
        public void purchasesInFlight() {
            throw new OfferStockConflictException("Settle in-flight purchases before switching to finite stock.",
                    MarketErrorCode.MARKET_STOCK_PURCHASES_IN_FLIGHT, MarketException.params("offerId", 7L));
        }

        @GetMapping("/test/reconcile")
        public void reconcile() {
            throw new OfferStockConflictException("Stock counters are inconsistent; reconcile confirmed sales before editing.");
        }

        @GetMapping("/test/legacy")
        public void legacy() {
            throw new LegacyOfferReadOnlyException(7L);
        }

        @GetMapping("/test/template-not-found")
        public void templateNotFound() {
            throw new CatalogValidationException("templateId", "Select an existing active base template.",
                    MarketErrorCode.MARKET_TEMPLATE_NOT_FOUND, MarketException.params("templateId", "tpl-1"));
        }

        @GetMapping("/test/admin-only")
        public void adminOnly() {
            throw new StatusChangeAdminOnlyException("Solo ADMIN");
        }

        @GetMapping("/test/access-denied")
        public void accessDenied() {
            throw new AccessDeniedException("denied");
        }

        @GetMapping("/test/life-cap")
        public void lifeCap() {
            throw new LifeCapReachedException("Tope de vidas.", 1,
                    MarketException.params("requestedLives", 2, "purchasableLives", 1, "maxLives", 3));
        }

        @GetMapping("/test/orders/{orderId}")
        public void typed(@PathVariable Long orderId) {
            // only reached with a numeric id
        }

        @GetMapping("/test/param")
        public void param(@RequestParam("course_id") String courseId) {
            // only reached with the parameter
        }

        @GetMapping("/test/header")
        public void header(@RequestHeader("X-User-Id") String userId) {
            // only reached with the header
        }

        @PostMapping("/test/body")
        public void body(@Valid @RequestBody Body body) {
            // only reached with a valid body
        }
    }

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new TestController())
                .setMessageConverters(RestWire.converter())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    private ResultActions expectContract(ResultActions actions, String slug, int status, MarketErrorCode code)
            throws Exception {
        return actions
                .andExpect(status().is(status))
                .andExpect(content().contentType("application/problem+json"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/" + slug))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.code").value(code.name()))
                .andExpect(jsonPath("$.params").isMap())
                .andExpect(jsonPath("$.errors").isArray())
                .andExpect(jsonPath("$.timestamp").value(matchesPattern(UTC_INSTANT)))
                .andExpect(jsonPath("$.error").isNotEmpty())
                .andExpect(jsonPath("$.message").isNotEmpty());
    }

    @Test
    @DisplayName("BankHoldUnavailable answers 503 SERVICE_UNAVAILABLE with dependency and no internal ids")
    void bankHoldUnavailableIsCoded() throws Exception {
        expectContract(mockMvc.perform(get("/test/bank-hold-unavailable")), "bank-hold-unavailable", 503,
                MarketErrorCode.SERVICE_UNAVAILABLE)
                .andExpect(jsonPath("$.params.dependency").value("accounting"))
                .andExpect(jsonPath("$.detail").value(not(containsString("hold-123"))))
                .andExpect(jsonPath("$.errors").isEmpty());
    }

    @Test
    @DisplayName("BankHoldNotFound answers 503 SERVICE_UNAVAILABLE instead of the generic 500")
    void bankHoldNotFoundIsCoded() throws Exception {
        expectContract(mockMvc.perform(get("/test/bank-hold-not-found")), "bank-hold-unavailable", 503,
                MarketErrorCode.SERVICE_UNAVAILABLE)
                .andExpect(jsonPath("$.params.dependency").value("accounting"))
                .andExpect(jsonPath("$.detail").value(not(containsString("hold-123"))));
    }

    @Test
    @DisplayName("ServiceTokenUnavailable answers 503 without naming configuration")
    void serviceTokenUnavailableIsCoded() throws Exception {
        expectContract(mockMvc.perform(get("/test/service-token")), "service-token-unavailable", 503,
                MarketErrorCode.SERVICE_UNAVAILABLE)
                .andExpect(jsonPath("$.params.dependency").value("identity"))
                .andExpect(jsonPath("$.detail").value(not(containsString("APP_CLIENT_SECRET"))));
    }

    @Test
    @DisplayName("An LLM failure answers 503 without the LLM detail")
    void llmCreditMarketFailureIsCoded() throws Exception {
        expectContract(mockMvc.perform(get("/test/llm-down")), "llm-service-unavailable", 503,
                MarketErrorCode.SERVICE_UNAVAILABLE)
                .andExpect(jsonPath("$.params.dependency").value("llm-service"))
                .andExpect(jsonPath("$.detail").value(not(containsString("secret-org"))));
    }

    @Test
    @DisplayName("Courses down keeps its slug and status and adds SERVICE_UNAVAILABLE + dependency")
    void courseServiceUnavailableKeepsSlug() throws Exception {
        expectContract(mockMvc.perform(get("/test/courses-down")), "course-service-unavailable", 503,
                MarketErrorCode.SERVICE_UNAVAILABLE)
                .andExpect(jsonPath("$.params.dependency").value("courses"));
    }

    @Test
    @DisplayName("An internal IllegalArgumentException ends in 500 INTERNAL_ERROR without its text")
    void illegalArgumentIsInternalError() throws Exception {
        expectContract(mockMvc.perform(get("/test/illegal-argument")), "unexpected-error", 500,
                MarketErrorCode.INTERNAL_ERROR)
                .andExpect(jsonPath("$.detail").value(not(containsString("holdId"))));
    }

    @Test
    @DisplayName("A real input check answers 400 bad-request VALIDATION_ERROR with a coded errors[] entry")
    void invalidRequestIsValidationError() throws Exception {
        expectContract(mockMvc.perform(get("/test/invalid-request")), "bad-request", 400,
                MarketErrorCode.VALIDATION_ERROR)
                .andExpect(jsonPath("$.errors[0].field").value("from"))
                .andExpect(jsonPath("$.errors[0].message").value("La fecha 'from' no puede ser posterior a 'to'."))
                .andExpect(jsonPath("$.errors[0].code").value("MARKET_DATE_RANGE_INVALID"))
                .andExpect(jsonPath("$.errors[0].params.from").value("2026-10-10"))
                .andExpect(jsonPath("$.errors[0].params.to").value("2026-10-01"));
    }

    @Test
    @DisplayName("Stock floor: offer-update-not-allowed 400 with MARKET_STOCK_BELOW_COMMITTED and counts in params")
    void stockBelowCommittedHasOwnCode() throws Exception {
        expectContract(mockMvc.perform(get("/test/stock-below-committed")), "offer-update-not-allowed", 400,
                MarketErrorCode.MARKET_STOCK_BELOW_COMMITTED)
                .andExpect(jsonPath("$.params.unitsSold").value(3))
                .andExpect(jsonPath("$.params.reservedUnits").value(2))
                .andExpect(jsonPath("$.errors[0].field").value("totalStock"))
                .andExpect(jsonPath("$.errors[0].message").value("Stock must cover sold units (3) and reserved units (2)."))
                .andExpect(jsonPath("$.errors[0].code").value("MARKET_STOCK_BELOW_COMMITTED"));
    }

    @Test
    @DisplayName("Expired reactivation: offer-update-not-allowed 400 with MARKET_OFFER_EXPIRED_NOT_REACTIVABLE")
    void expiredNotReactivableHasOwnCode() throws Exception {
        expectContract(mockMvc.perform(get("/test/expired-not-reactivable")), "offer-update-not-allowed", 400,
                MarketErrorCode.MARKET_OFFER_EXPIRED_NOT_REACTIVABLE)
                .andExpect(jsonPath("$.params.offerId").value(7))
                .andExpect(jsonPath("$.errors[0].field").value("active"));
    }

    @Test
    @DisplayName("In-flight purchases: offer-update-not-allowed 409 with MARKET_STOCK_PURCHASES_IN_FLIGHT")
    void purchasesInFlightHasOwnCode() throws Exception {
        expectContract(mockMvc.perform(get("/test/purchases-in-flight")), "offer-update-not-allowed", 409,
                MarketErrorCode.MARKET_STOCK_PURCHASES_IN_FLIGHT)
                .andExpect(jsonPath("$.params.offerId").value(7));
    }

    @Test
    @DisplayName("Inconsistent counters: offer-update-not-allowed 409 with MARKET_STOCK_RECONCILE_REQUIRED")
    void reconcileHasOwnCode() throws Exception {
        expectContract(mockMvc.perform(get("/test/reconcile")), "offer-update-not-allowed", 409,
                MarketErrorCode.MARKET_STOCK_RECONCILE_REQUIRED);
    }

    @Test
    @DisplayName("Legacy offer: offer-update-not-allowed 409 with MARKET_OFFER_LEGACY_READ_ONLY")
    void legacyHasOwnCode() throws Exception {
        expectContract(mockMvc.perform(get("/test/legacy")), "offer-update-not-allowed", 409,
                MarketErrorCode.MARKET_OFFER_LEGACY_READ_ONLY)
                .andExpect(jsonPath("$.params.offerId").value(7))
                .andExpect(jsonPath("$.errors[0].field").value("active"));
    }

    @Test
    @DisplayName("Catalog rule: validation-error with VALIDATION_ERROR and the business code inside errors[]")
    void catalogValidationCodesTheField() throws Exception {
        expectContract(mockMvc.perform(get("/test/template-not-found")), "validation-error", 400,
                MarketErrorCode.VALIDATION_ERROR)
                .andExpect(jsonPath("$.errors[0].field").value("templateId"))
                .andExpect(jsonPath("$.errors[0].message").value("Select an existing active base template."))
                .andExpect(jsonPath("$.errors[0].code").value("MARKET_TEMPLATE_NOT_FOUND"))
                .andExpect(jsonPath("$.errors[0].params.templateId").value("tpl-1"));
    }

    @Test
    @DisplayName("ADMIN-only status change keeps access-denied and emits MARKET_STATUS_CHANGE_ADMIN_ONLY")
    void adminOnlyStatusChangeIsCoded() throws Exception {
        expectContract(mockMvc.perform(get("/test/admin-only")), "access-denied", 403,
                MarketErrorCode.MARKET_STATUS_CHANGE_ADMIN_ONLY)
                .andExpect(jsonPath("$.params.requiredRole").value("ADMIN"));
    }

    @Test
    @DisplayName("A plain AccessDeniedException emits FORBIDDEN")
    void accessDeniedIsForbidden() throws Exception {
        expectContract(mockMvc.perform(get("/test/access-denied")), "access-denied", 403, MarketErrorCode.FORBIDDEN);
    }

    @Test
    @DisplayName("Life cap keeps error=LIFE_CAP_REACHED and carries the counts in params")
    void lifeCapKeepsLegacyErrorAndAddsParams() throws Exception {
        expectContract(mockMvc.perform(get("/test/life-cap")), "life-cap-reached", 422,
                MarketErrorCode.MARKET_LIFE_CAP_REACHED)
                .andExpect(jsonPath("$.error").value("LIFE_CAP_REACHED"))
                .andExpect(jsonPath("$.params.requestedLives").value(2))
                .andExpect(jsonPath("$.params.purchasableLives").value(1))
                .andExpect(jsonPath("$.params.maxLives").value(3));
    }

    @Test
    @DisplayName("Type mismatch: invalid-path-parameter with VALIDATION_INVALID_FORMAT for the parameter")
    void typeMismatchIsCoded() throws Exception {
        expectContract(mockMvc.perform(get("/test/orders/abc")), "invalid-path-parameter", 400,
                MarketErrorCode.VALIDATION_ERROR)
                .andExpect(jsonPath("$.errors[0].field").value("orderId"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_INVALID_FORMAT"));
    }

    @Test
    @DisplayName("Missing parameter: VALIDATION_REQUIRED for the parameter")
    void missingParameterIsCoded() throws Exception {
        expectContract(mockMvc.perform(get("/test/param")), "validation-error", 400, MarketErrorCode.VALIDATION_ERROR)
                .andExpect(jsonPath("$.errors[0].field").value("course_id"))
                .andExpect(jsonPath("$.errors[0].message").value("El parámetro es obligatorio."))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_REQUIRED"));
    }

    @Test
    @DisplayName("Missing header: missing-header with VALIDATION_REQUIRED for the header")
    void missingHeaderIsCoded() throws Exception {
        expectContract(mockMvc.perform(get("/test/header")), "missing-header", 400, MarketErrorCode.VALIDATION_ERROR)
                .andExpect(jsonPath("$.errors[0].field").value("X-User-Id"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_REQUIRED"));
    }

    @Test
    @DisplayName("Bean validation codes each constraint and never echoes the rejected value")
    void beanValidationCodesEachConstraint() throws Exception {
        expectContract(mockMvc.perform(post("/test/body").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"custom_name\":\"too-long-name\",\"total_stock\":50,\"unlimited_stock\":true}")),
                "validation-error", 400, MarketErrorCode.VALIDATION_ERROR)
                .andExpect(jsonPath("$.errors[?(@.field == 'customName')].code").value(hasItem("VALIDATION_TOO_LONG")))
                .andExpect(jsonPath("$.errors[?(@.field == 'customName')].params.max").value(hasItem(5)))
                .andExpect(jsonPath("$.errors[?(@.field == 'customName')].message")
                        .value(hasItem("El nombre es demasiado largo.")))
                .andExpect(jsonPath("$.errors[?(@.field == 'totalStock')].code").value(hasItem("VALIDATION_OUT_OF_RANGE")))
                .andExpect(jsonPath("$.errors[?(@.field == 'totalStock')].params.max").value(hasItem(10)))
                .andExpect(jsonPath("$.errors[?(@.field == 'stockSelectionValid')].code")
                        .value(hasItem("MARKET_STOCK_MODE_EXCLUSIVE")))
                .andExpect(content().string(not(containsString("too-long-name"))));
    }

    @Test
    @DisplayName("Bean validation: @NotNull is VALIDATION_REQUIRED and @Positive is VALIDATION_OUT_OF_RANGE with min 1")
    void requiredAndPositiveAreCoded() throws Exception {
        expectContract(mockMvc.perform(post("/test/body").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"total_stock\":0}")),
                "validation-error", 400, MarketErrorCode.VALIDATION_ERROR)
                .andExpect(jsonPath("$.errors[?(@.field == 'customName')].code").value(hasItem("VALIDATION_REQUIRED")))
                .andExpect(jsonPath("$.errors[?(@.field == 'totalStock')].code").value(hasItem("VALIDATION_OUT_OF_RANGE")))
                .andExpect(jsonPath("$.errors[?(@.field == 'totalStock')].params.min").value(hasItem(1)));
    }

    @Test
    @DisplayName("Unknown enum literal: malformed-request-body with VALIDATION_INVALID_VALUE and the allowed values")
    void unknownEnumIsInvalidValue() throws Exception {
        expectContract(mockMvc.perform(post("/test/body").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"custom_name\":\"a\",\"item_type\":\"DRAGON\"}")),
                "malformed-request-body", 400, MarketErrorCode.VALIDATION_ERROR)
                .andExpect(jsonPath("$.errors[0].field").value("itemType"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_INVALID_VALUE"))
                .andExpect(jsonPath("$.errors[0].params.allowed").value(hasItem("LIFE")))
                .andExpect(content().string(not(containsString("DRAGON"))));
    }

    @Test
    @DisplayName("Broken JSON: malformed-request-body with VALIDATION_ERROR and no field entry")
    void brokenJsonIsValidationError() throws Exception {
        expectContract(mockMvc.perform(post("/test/body").contentType(MediaType.APPLICATION_JSON).content("{")),
                "malformed-request-body", 400, MarketErrorCode.VALIDATION_ERROR)
                .andExpect(jsonPath("$.errors").isEmpty());
    }

    @Test
    @DisplayName("405 carries METHOD_NOT_ALLOWED with the received method and the allowed ones")
    void methodNotAllowedIsCoded() throws Exception {
        expectContract(mockMvc.perform(delete("/test/param")), "method-not-allowed", 405,
                MarketErrorCode.METHOD_NOT_ALLOWED)
                .andExpect(jsonPath("$.params.method").value("DELETE"))
                .andExpect(jsonPath("$.params.allowed").value(hasItem("GET")));
    }

    @Test
    @DisplayName("415 carries UNSUPPORTED_MEDIA_TYPE with the allowed types")
    void unsupportedMediaTypeIsCoded() throws Exception {
        expectContract(mockMvc.perform(post("/test/body").contentType(MediaType.TEXT_PLAIN).content("x")),
                "unsupported-media-type", 415, MarketErrorCode.UNSUPPORTED_MEDIA_TYPE)
                .andExpect(jsonPath("$.params.allowed").isArray());
    }

    @Test
    @DisplayName("params is an empty object, never absent, when a code has no data")
    void paramsAreAlwaysPresent() throws Exception {
        mockMvc.perform(get("/test/access-denied"))
                .andExpect(jsonPath("$.params").isMap())
                .andExpect(jsonPath("$.params").isEmpty())
                .andExpect(jsonPath("$.errors").isEmpty());
    }
}
