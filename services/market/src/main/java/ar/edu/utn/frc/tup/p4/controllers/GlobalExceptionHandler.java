package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.configs.ErrorApiFactory;
import ar.edu.utn.frc.tup.p4.configs.MarketAuthzProblemFactory;
import ar.edu.utn.frc.tup.p4.configs.OpenApiExamples;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.FieldErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.manage.StrictCoinPriceDeserializer.CoinPriceInputException;
import ar.edu.utn.frc.tup.p4.dtos.manage.StrictPublicationDurationDeserializer.PublicationDurationInputException;
import ar.edu.utn.frc.tup.p4.dtos.manage.StrictStockDeserializer.StockInputException;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AccountingServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionBidAdmissionException;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionBidAttemptInProgressException;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionBidStudentExcludedException;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionOwnBidNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionOfferTypeNotAllowedException;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionStateConflictException;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionClosePendingBidsException;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionVersionConflictException;
import ar.edu.utn.frc.tup.p4.exceptions.BankHoldNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.BankHoldUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogOfferExpiredException;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogOfferInactiveException;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogOfferNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogOfferOutOfStockException;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogValidationException;
import ar.edu.utn.frc.tup.p4.exceptions.CodedError;
import ar.edu.utn.frc.tup.p4.exceptions.ContributionAboveStudentMaxException;
import ar.edu.utn.frc.tup.p4.exceptions.ContributionBelowMinimumException;
import ar.edu.utn.frc.tup.p4.exceptions.ContributionInProgressException;
import ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.FixedContributionAlreadyMadeException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalAlreadyFundedException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalDurationExceededException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalEditNotAllowedException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalHoldRejectedException;
import ar.edu.utn.frc.tup.p4.exceptions.ChestInvalidParametersException;
import ar.edu.utn.frc.tup.p4.exceptions.ChestLimitReachedException;
import ar.edu.utn.frc.tup.p4.exceptions.ChestNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.ChestStateConflictException;
import ar.edu.utn.frc.tup.p4.exceptions.ChestVersionConflictException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalInvalidParametersException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalNotOpenException;
import ar.edu.utn.frc.tup.p4.exceptions.RewardItemTypeNotAllowedException;
import ar.edu.utn.frc.tup.p4.exceptions.IdempotencyKeyConflictException;
import ar.edu.utn.frc.tup.p4.exceptions.IllegalOrderStateTransitionException;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.LifeCapReachedException;
import ar.edu.utn.frc.tup.p4.exceptions.LlmCreditMarketException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.MarketException;
import ar.edu.utn.frc.tup.p4.exceptions.OfferNotAvailableException;
import ar.edu.utn.frc.tup.p4.exceptions.OfferNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.OfferUpdateNotAllowedException;
import ar.edu.utn.frc.tup.p4.exceptions.OrderAccessDeniedException;
import ar.edu.utn.frc.tup.p4.exceptions.OrderNotCancellableException;
import ar.edu.utn.frc.tup.p4.exceptions.OrderNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.OrganizationContextMissingException;
import ar.edu.utn.frc.tup.p4.exceptions.OrganizationMismatchException;
import ar.edu.utn.frc.tup.p4.exceptions.OrganizationRequiredException;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorNotAssignedToCourseException;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorReadOnlyException;
import ar.edu.utn.frc.tup.p4.exceptions.RobotSkinAlreadyOwnedException;
import ar.edu.utn.frc.tup.p4.exceptions.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException;
import ar.edu.utn.frc.tup.p4.exceptions.TtlBoostUnavailableException;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import jakarta.servlet.http.HttpServletRequest;
import lombok.NoArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Controller advice handling application exceptions
 * with RFC 9457 Problem Details. Every response carries the stable
 * {@code code}, its {@code params} and {@code errors[]} (US-9515); the
 * {@code type} slugs, {@code error}, {@code message} and statuses the
 * frontend reads are unchanged.
 */
@RestControllerAdvice
@NoArgsConstructor
@SuppressWarnings("PMD.GodClass")
public class GlobalExceptionHandler {

    /**
     * Logger for unexpected failures.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /**
     * Problem type shared by parsing and bean validation failures.
     */
    private static final String VALIDATION_ERROR_TYPE = "validation-error";

    /**
     * Problem type of every edit-rule violation of an offer.
     */
    private static final String OFFER_UPDATE_NOT_ALLOWED_TYPE = "offer-update-not-allowed";

    /**
     * Detail of a request with invalid fields.
     */
    private static final String INVALID_FIELDS_DETAIL = "La solicitud contiene campos inválidos.";

    /**
     * Public detail of a failed coin hold dependency; the exception text
     * carries internal ids and is only logged.
     */
    private static final String BANK_HOLD_UNAVAILABLE_DETAIL = BankHoldUnavailableException.DEFAULT_MESSAGE;

    /**
     * Public detail of a missing service token; the exception text may name
     * configuration and is only logged.
     */
    private static final String SERVICE_TOKEN_UNAVAILABLE_DETAIL =
            "Un servicio necesario no está disponible en este momento. Por favor, intentá nuevamente más tarde.";

    /**
     * Params key of the accepted values.
     */
    private static final String ALLOWED = "allowed";

    /**
     * Handles StudentNotEnrolledException (403).
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(StudentNotEnrolledException.class)
    public ResponseEntity<ErrorApi> handleStudentNotEnrolled(StudentNotEnrolledException ex, HttpServletRequest request) {
        return coded("student-not-enrolled", ex, request);
    }

    /**
     * Handles {@code CourseMarketDisabledException} (403): the course market
     * is disabled because the cohort is not active (US-7362). {@code error}
     * carries the typed code {@code COURSE_MARKET_DISABLED}.
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(CourseMarketDisabledException.class)
    public ResponseEntity<ErrorApi> handleCourseMarketDisabled(CourseMarketDisabledException ex,
                                                               HttpServletRequest request) {
        ErrorApi error = build("course-market-disabled", ex, request);
        error.setError(CourseMarketDisabledException.CODE);
        return problemResponse(error, ex.getStatus(), HttpHeaders.EMPTY);
    }

    /**
     * Handles CourseServiceUnavailableException (503).
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(CourseServiceUnavailableException.class)
    public ResponseEntity<ErrorApi> handleCourseServiceUnavailable(CourseServiceUnavailableException ex,
                                                                   HttpServletRequest request) {
        return coded("course-service-unavailable", ex, request);
    }

    /**
     * Handles {@code LifeCapReachedException} (422): a life purchase would
     * exceed the life cap (PAR-12) and was rejected before any hold or order
     * existed (US-6268 T02). {@code error} carries the typed reason
     * {@code LIFE_CAP_REACHED}.
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(LifeCapReachedException.class)
    public ResponseEntity<ErrorApi> handleLifeCapReached(LifeCapReachedException ex, HttpServletRequest request) {
        ErrorApi error = build("life-cap-reached", ex, request);
        error.setError(ex.getReason().name());
        return problemResponse(error, ex.getStatus(), HttpHeaders.EMPTY);
    }

    /**
     * Handles {@code AccountingServiceUnavailableException} (503): the
     * student's lives could not be read from Accounting, so the life
     * purchase is refused rather than risking an uncredited charge (US-6268).
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(AccountingServiceUnavailableException.class)
    public ResponseEntity<ErrorApi> handleAccountingServiceUnavailable(AccountingServiceUnavailableException ex,
                                                                       HttpServletRequest request) {
        return coded("accounting-service-unavailable", ex, request);
    }

    /**
     * Handles {@code BankHoldUnavailableException} and
     * {@code BankHoldNotFoundException} (503): the coin hold could not be
     * read from Accounting (US-9515; before, a generic 500). The exception
     * text names internal ids, so only a fixed detail is returned.
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler({BankHoldUnavailableException.class, BankHoldNotFoundException.class})
    public ResponseEntity<ErrorApi> handleBankHoldUnavailable(MarketException ex, HttpServletRequest request) {
        LOGGER.warn("Coin hold dependency failed: {}", ex.getMessage());
        return problemResponse("bank-hold-unavailable", ex.getStatus(), ex.getCode(), ex.getParams(),
                BANK_HOLD_UNAVAILABLE_DETAIL, request, List.of());
    }

    /**
     * Handles {@code ServiceTokenUnavailableException} (503): no service
     * token could be obtained to call another service (US-9515; before, a
     * generic 500). The exception text is only logged.
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(ServiceTokenUnavailableException.class)
    public ResponseEntity<ErrorApi> handleServiceTokenUnavailable(ServiceTokenUnavailableException ex,
                                                                  HttpServletRequest request) {
        LOGGER.warn("Service token unavailable: {}", ex.getMessage());
        return problemResponse("service-token-unavailable", ex.getStatus(), ex.getCode(), ex.getParams(),
                SERVICE_TOKEN_UNAVAILABLE_DETAIL, request, List.of());
    }

    /**
     * Handles {@code LlmCreditMarketException} (503): LLM could not be
     * reached or refused a call that is not part of a saga, such as linking
     * the pool of an AI credits offer. The offer stays inactive, so the
     * professor can retry; the LLM problem is only logged.
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(LlmCreditMarketException.class)
    public ResponseEntity<ErrorApi> handleLlmCreditMarket(LlmCreditMarketException ex, HttpServletRequest request) {
        LOGGER.warn("LLM credit market call failed: code={}, status={}: {}", ex.getCode(), ex.getHttpStatus(),
                ex.getMessage());
        return problemResponse("llm-service-unavailable", HttpStatus.SERVICE_UNAVAILABLE,
                MarketErrorCode.SERVICE_UNAVAILABLE, Map.of("dependency", "llm-service"),
                SERVICE_TOKEN_UNAVAILABLE_DETAIL, request, List.of());
    }

    /**
     * Handles ProfessorNotAssignedToCourseException (403).
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(ProfessorNotAssignedToCourseException.class)
    public ResponseEntity<ErrorApi> handleProfessorNotAssigned(ProfessorNotAssignedToCourseException ex,
                                                               HttpServletRequest request) {
        return coded("professor-not-assigned", ex, request);
    }

    /**
     * Handles ProfessorReadOnlyException (403): the instructor teaches the
     * course but has no write access to its catalog.
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(ProfessorReadOnlyException.class)
    public ResponseEntity<ErrorApi> handleProfessorReadOnly(ProfessorReadOnlyException ex,
                                                            HttpServletRequest request) {
        return coded("professor-read-only", ex, request);
    }

    /**
     * Handles Spring Security AccessDeniedException (403). A coded subclass
     * (e.g. the ADMIN-only status change) keeps its own code.
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ErrorApi> handleAccessDenied(AccessDeniedException ex, HttpServletRequest request) {
        return problemResponse("access-denied", HttpStatus.FORBIDDEN,
                CodedError.codeOr(ex, MarketErrorCode.FORBIDDEN), CodedError.paramsOf(ex),
                MarketAuthzProblemFactory.ACCESS_DENIED_DETAIL, request, List.of());
    }

    /**
     * Handles OfferNotFoundException (404).
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(OfferNotFoundException.class)
    public ResponseEntity<ErrorApi> handleItemNotFound(OfferNotFoundException ex, HttpServletRequest request) {
        return coded("item-not-found", ex, request);
    }

    /**
     * Handles OfferNotAvailableException (404).
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(OfferNotAvailableException.class)
    public ResponseEntity<ErrorApi> handleOfferNotAvailable(OfferNotAvailableException ex, HttpServletRequest request) {
        return coded("offer-not-available", ex, request);
    }

    /**
     * Handles {@code InvalidRequestException} (400): an input check outside
     * Bean Validation failed. It replaces the old blanket mapping of
     * {@code IllegalArgumentException} (US-9515), keeping its slug.
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload and one
     *     {@code errors[]} entry
     */
    @ExceptionHandler(InvalidRequestException.class)
    public ResponseEntity<ErrorApi> handleInvalidRequest(InvalidRequestException ex, HttpServletRequest request) {
        return problemResponse("bad-request", ex.getStatus(), ex.getCode(), ex.getParams(), ex.getMessage(), request,
                List.of(FieldErrorApi.of(ex.getField(), ex.getMessage(), ex.getFieldCode(), ex.getFieldParams())));
    }

    /**
     * Handles {@code CatalogOfferNotFoundException} (404): the offer does not
     * belong to the requested course, does not exist, or is soft-deleted (D4).
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(CatalogOfferNotFoundException.class)
    public ResponseEntity<ErrorApi> handleCatalogOfferNotFound(CatalogOfferNotFoundException ex, HttpServletRequest request) {
        return coded("catalog-offer-not-found", ex, request);
    }

    /**
     * Handles {@code CatalogOfferInactiveException} (409): the offer belongs to
     * this course but is not currently published.
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(CatalogOfferInactiveException.class)
    public ResponseEntity<ErrorApi> handleCatalogOfferInactive(CatalogOfferInactiveException ex, HttpServletRequest request) {
        return coded("catalog-offer-inactive", ex, request);
    }

    /**
     * Handles {@code CatalogOfferOutOfStockException} (409): the offer belongs to
     * this course, is active, but has no available stock (read-only check, P5).
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(CatalogOfferOutOfStockException.class)
    public ResponseEntity<ErrorApi> handleCatalogOfferOutOfStock(CatalogOfferOutOfStockException ex, HttpServletRequest request) {
        return coded("catalog-offer-out-of-stock", ex, request);
    }

    /**
     * Handles {@code CatalogOfferExpiredException} (409): the offer belongs to
     * this course and is active, but its publication lifetime has expired.
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(CatalogOfferExpiredException.class)
    public ResponseEntity<ErrorApi> handleCatalogOfferExpired(CatalogOfferExpiredException ex, HttpServletRequest request) {
        return coded("catalog-offer-expired", ex, request);
    }

    /**
     * Handles {@code TtlBoostUnavailableException} (409): the offer is a
     * boost in TTL mode and {@code market.offers.ttl-boost.enabled} is off
     * (US-7697 T01).
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(TtlBoostUnavailableException.class)
    public ResponseEntity<ErrorApi> handleTtlBoostUnavailable(TtlBoostUnavailableException ex, HttpServletRequest request) {
        return coded("ttl-boost-unavailable", ex, request);
    }

    /**
     * Handles {@code OrderNotFoundException} (404): the order does not exist,
     * belongs to another student, or is soft-deleted (D5). The three causes are
     * deliberately indistinguishable so order identifiers cannot be enumerated.
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(OrderNotFoundException.class)
    public ResponseEntity<ErrorApi> handleOrderNotFound(OrderNotFoundException ex, HttpServletRequest request) {
        return coded("order-not-found", ex, request);
    }

    /**
     * Handles {@code OrderNotCancellableException} (409): the purchase is
     * past the cancellable window (US-9733).
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(OrderNotCancellableException.class)
    public ResponseEntity<ErrorApi> handleOrderNotCancellable(OrderNotCancellableException ex,
                                                              HttpServletRequest request) {
        ErrorApi error = build("order-not-cancellable", ex, request);
        error.setError(OrderNotCancellableException.CODE);
        return problemResponse(error, ex.getStatus(), HttpHeaders.EMPTY);
    }

    /**
     * Handles {@code OrderAccessDeniedException} (403): the order exists but
     * belongs to a student other than the requester (P6).
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(OrderAccessDeniedException.class)
    public ResponseEntity<ErrorApi> handleOrderAccessDenied(OrderAccessDeniedException ex, HttpServletRequest request) {
        return coded("order-access-denied", ex, request);
    }

    /**
     * Handles {@code RobotSkinAlreadyOwnedException} (409): the student
     * already owns the skin or has a purchase of it in flight.
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(RobotSkinAlreadyOwnedException.class)
    public ResponseEntity<ErrorApi> handleRobotSkinAlreadyOwned(RobotSkinAlreadyOwnedException ex,
                                                                HttpServletRequest request) {
        return coded("robot-skin-already-owned", ex, request);
    }

    /**
     * Handles {@code IdempotencyKeyConflictException} (409): the idempotency
     * key was already used for a different purchase (US-139 / Task-986).
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(IdempotencyKeyConflictException.class)
    public ResponseEntity<ErrorApi> handleIdempotencyKeyConflict(IdempotencyKeyConflictException ex, HttpServletRequest request) {
        return coded("idempotency-key-conflict", ex, request);
    }

    /**
     * Handles {@code IllegalOrderStateTransitionException} (409): an order
     * attempted a transition not present in the canonical transition table
     * (wired here, deferred from T01).
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(IllegalOrderStateTransitionException.class)
    public ResponseEntity<ErrorApi> handleIllegalOrderStateTransition(IllegalOrderStateTransitionException ex,
                                                                       HttpServletRequest request) {
        return coded("illegal-order-state-transition", ex, request);
    }

    /**
     * Handles {@code MethodArgumentTypeMismatchException} (400): a path or query
     * parameter could not be converted to its declared type (e.g. a non-numeric
     * {@code orderId}). Intentional global behaviour change (AD12): every
     * endpoint with a mistyped path/query parameter moves 500 to 400.
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ErrorApi> handleMethodArgumentTypeMismatch(MethodArgumentTypeMismatchException ex,
                                                                      HttpServletRequest request) {
        String requiredType = ex.getRequiredType() != null ? ex.getRequiredType().getSimpleName() : "desconocido";
        String detail = String.format("El parámetro '%s' con valor '%s' no es válido; se esperaba un valor de tipo '%s'.",
                ex.getName(), ex.getValue(), requiredType);
        return validationProblem("invalid-path-parameter", detail, request, List.of(FieldErrorApi.of(ex.getName(),
                "El parámetro no tiene el formato esperado.", MarketErrorCode.VALIDATION_INVALID_FORMAT)));
    }

    /**
     * Handles {@code MissingServletRequestParameterException} (400): a required
     * request parameter was omitted. Without this handler the request falls
     * through to the generic 500, turning a plain client error into a server one.
     *
     * @param ex the caught exception, carrying the absent parameter name
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload and one
     *     {@code errors[]} entry
     */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ErrorApi> handleMissingRequestParameter(MissingServletRequestParameterException ex,
                                                                   HttpServletRequest request) {
        return validationProblem(VALIDATION_ERROR_TYPE, "La solicitud omite un parámetro obligatorio.", request,
                List.of(FieldErrorApi.of(ex.getParameterName(), "El parámetro es obligatorio.",
                        MarketErrorCode.VALIDATION_REQUIRED)));
    }

    /**
     * Handles {@code OfferUpdateNotAllowedException} and its subclasses: a
     * service-side edit rule was violated. Each cause has its own code and
     * status (400 for the stock floor or an expired reactivation, 409 for
     * stock conflicts and legacy offers); the slug is shared.
     *
     * @param ex the caught exception, carrying the offending field name
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload and one
     *     {@code errors[]} entry
     */
    @ExceptionHandler(OfferUpdateNotAllowedException.class)
    public ResponseEntity<ErrorApi> handleOfferUpdateNotAllowed(OfferUpdateNotAllowedException ex, HttpServletRequest request) {
        return problemResponse(OFFER_UPDATE_NOT_ALLOWED_TYPE, ex.getStatus(), ex.getCode(), ex.getParams(),
                ex.getMessage(), request,
                List.of(FieldErrorApi.of(ex.getField(), ex.getMessage(), ex.getCode(), ex.getParams())));
    }

    /**
     * Handles {@code MethodArgumentNotValidException} (400) raised by {@code @Valid}
     * on request bodies, covering field constraints, class-level
     * {@code @ValidOfferConfiguration} failures (which surface as field errors via
     * property nodes) and global errors under one shape, each with its own code.
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload and one
     *     {@code errors[]} entry per invalid field
     */
    @io.swagger.v3.oas.annotations.responses.ApiResponse(
            responseCode = "400",
            description = "Error de validacion o regla de negocio",
            content = @io.swagger.v3.oas.annotations.media.Content(
                    mediaType = "application/problem+json",
                    schema = @io.swagger.v3.oas.annotations.media.Schema(implementation = ErrorApi.class),
                    examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400, ref = OpenApiExamples.BAD_REQUEST_400_REF))
    )
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorApi> handleMethodArgumentNotValid(MethodArgumentNotValidException ex, HttpServletRequest request) {
        return validationProblem(VALIDATION_ERROR_TYPE, INVALID_FIELDS_DETAIL, request,
                FieldErrorMapper.fromBindingResult(ex.getBindingResult()));
    }

    /**
     * Maps template and publication business validation to field-level errors.
     *
     * @param ex catalog validation failure
     * @param request current request
     * @return standard validation problem
     */
    @ExceptionHandler(CatalogValidationException.class)
    public ResponseEntity<ErrorApi> handleCatalogValidation(CatalogValidationException ex, HttpServletRequest request) {
        return validationProblem(VALIDATION_ERROR_TYPE, ex.getMessage(), request,
                List.of(FieldErrorApi.of(ex.getField(), ex.getMessage(), ex.getFieldCode(), ex.getFieldParams())));
    }

    /**
     * Handles {@code GoalDurationExceededException} (400): the goal closing
     * deadline exceeds the maximum permitted duration (D23, US-9465). The
     * top-level code is {@code VALIDATION_ERROR}; the field entry carries
     * {@code MARKET_GOAL_DURATION_EXCEEDED} with {@code maxDuration}.
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(GoalDurationExceededException.class)
    public ResponseEntity<ErrorApi> handleGoalDurationExceeded(GoalDurationExceededException ex,
                                                               HttpServletRequest request) {
        return validationProblem("goal-duration-exceeded", ex.getMessage(), request,
                List.of(FieldErrorApi.of(ex.getField(), ex.getMessage(), ex.getFieldCode(), ex.getFieldParams())));
    }

    /**
     * Handles {@code GoalInvalidParametersException} (400): collective goal
     * parameters violate cross-field business rules (§3.1, US-9465).
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(GoalInvalidParametersException.class)
    public ResponseEntity<ErrorApi> handleGoalInvalidParameters(GoalInvalidParametersException ex,
                                                               HttpServletRequest request) {
        return validationProblem("goal-invalid-parameters", ex.getMessage(), request, ex.getErrors());
    }

    /**
     * Handles {@code ChestInvalidParametersException} (400): chest parameters
     * violate cross-field business rules (US-12002 CA1, CA2). Every violation
     * travels in {@code errors[]}.
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(ChestInvalidParametersException.class)
    public ResponseEntity<ErrorApi> handleChestInvalidParameters(ChestInvalidParametersException ex,
                                                                HttpServletRequest request) {
        return validationProblem("chest-invalid-parameters", ex.getMessage(), request, ex.getErrors());
    }

    /**
     * Handles {@code RewardItemTypeNotAllowedException} (400): collective goal
     * reward items must be SHIELD or PER_EXAM boosts (D28, US-9465). The code
     * {@code MARKET_GOAL_REWARD_TYPE_NOT_ALLOWED} travels both at the top level
     * and in the single {@code errors[]} entry.
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(RewardItemTypeNotAllowedException.class)
    public ResponseEntity<ErrorApi> handleRewardItemTypeNotAllowed(RewardItemTypeNotAllowedException ex,
                                                                   HttpServletRequest request) {
        return problemResponse("reward-item-type-not-allowed", ex.getStatus(), ex.getCode(), ex.getParams(),
                ex.getMessage(), request,
                List.of(FieldErrorApi.of(ex.getField(), ex.getMessage(), ex.getCode(), ex.getParams())));
    }

    /**
     * Handles {@code AuctionOfferTypeNotAllowedException} (400): an auction
     * cannot carry a life lot (US-5347 / Taiga #5349). The code
     * {@code MARKET_AUCTION_OFFER_TYPE_NOT_ALLOWED} travels both at the top
     * level and in the single {@code errors[]} entry.
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(AuctionOfferTypeNotAllowedException.class)
    public ResponseEntity<ErrorApi> handleAuctionOfferTypeNotAllowed(AuctionOfferTypeNotAllowedException ex,
                                                                     HttpServletRequest request) {
        return problemResponse("auction-offer-type-not-allowed", ex.getStatus(), ex.getCode(), ex.getParams(),
                ex.getMessage(), request,
                List.of(FieldErrorApi.of(ex.getField(), ex.getMessage(), ex.getCode(), ex.getParams())));
    }

    /**
     * Handles {@code AuctionNotFoundException} (404
     * {@code MARKET_AUCTION_NOT_FOUND}): the auction does not exist in the
     * requested course (US-8394).
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(AuctionNotFoundException.class)
    public ResponseEntity<ErrorApi> handleAuctionNotFound(AuctionNotFoundException ex, HttpServletRequest request) {
        return coded("auction-not-found", ex, request);
    }

    /**
     * Handles {@code AuctionStateConflictException} (409
     * {@code MARKET_AUCTION_STATE_CONFLICT}): the operation is not allowed in
     * the auction's current state (US-8394). When the rejection is tied to a
     * field, it also travels in {@code errors[]}.
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(AuctionStateConflictException.class)
    public ResponseEntity<ErrorApi> handleAuctionStateConflict(AuctionStateConflictException ex,
                                                               HttpServletRequest request) {
        List<FieldErrorApi> errors = ex.getField() == null ? List.of()
                : List.of(FieldErrorApi.of(ex.getField(), ex.getMessage(), ex.getCode(), ex.getParams()));
        return problemResponse("auction-state-conflict", ex.getStatus(), ex.getCode(), ex.getParams(),
                ex.getMessage(), request, errors);
    }

    /**
     * Handles {@code AuctionVersionConflictException} (409
     * {@code MARKET_AUCTION_VERSION_CONFLICT}): the body version is stale or a
     * concurrent write won; nothing changed (US-8394).
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(AuctionVersionConflictException.class)
    public ResponseEntity<ErrorApi> handleAuctionVersionConflict(AuctionVersionConflictException ex,
                                                                 HttpServletRequest request) {
        return coded("auction-version-conflict", ex, request);
    }

    /**
     * Handles {@code AuctionClosePendingBidsException} (409
     * {@code MARKET_AUCTION_CLOSE_PENDING_BIDS}): a bid or increase is still
     * waiting for Accounting, so the manual close is refused without changes
     * (US-8397).
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(AuctionClosePendingBidsException.class)
    public ResponseEntity<ErrorApi> handleAuctionClosePendingBids(AuctionClosePendingBidsException ex,
                                                                  HttpServletRequest request) {
        return coded("auction-close-pending-bids", ex, request);
    }

    /**
     * Handles {@code AuctionBidAdmissionException} (400 or 409, one
     * {@code MARKET_AUCTION_BID_*} code per rule): the bid breaks the
     * auction window, amount or increment rules (US-8395); the slug is
     * shared and the code names the rule.
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(AuctionBidAdmissionException.class)
    public ResponseEntity<ErrorApi> handleAuctionBidRejected(AuctionBidAdmissionException ex,
                                                             HttpServletRequest request) {
        return coded("auction-bid-rejected", ex, request);
    }

    /**
     * Handles {@code AuctionBidAttemptInProgressException} (409
     * {@code MARKET_AUCTION_BID_ATTEMPT_IN_PROGRESS}): the student already
     * has a pending bid attempt in the auction (US-8395).
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(AuctionBidAttemptInProgressException.class)
    public ResponseEntity<ErrorApi> handleAuctionBidAttemptInProgress(AuctionBidAttemptInProgressException ex,
                                                                      HttpServletRequest request) {
        return coded("auction-bid-attempt-in-progress", ex, request);
    }

    /**
     * Handles {@code AuctionBidStudentExcludedException} (403
     * {@code MARKET_AUCTION_BID_STUDENT_EXCLUDED}): a persisted exclusion
     * keeps the student out of the auction (US-8395).
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(AuctionBidStudentExcludedException.class)
    public ResponseEntity<ErrorApi> handleAuctionBidStudentExcluded(AuctionBidStudentExcludedException ex,
                                                                    HttpServletRequest request) {
        return coded("auction-bid-student-excluded", ex, request);
    }

    /**
     * Handles {@code AuctionOwnBidNotFoundException} (404
     * {@code MARKET_AUCTION_OWN_BID_NOT_FOUND}): the student has no confirmed
     * bid in the auction (US-8396).
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(AuctionOwnBidNotFoundException.class)
    public ResponseEntity<ErrorApi> handleAuctionOwnBidNotFound(AuctionOwnBidNotFoundException ex,
                                                                HttpServletRequest request) {
        return coded("auction-own-bid-not-found", ex, request);
    }

    /**
     * Handles {@code ChestNotFoundException} (404 {@code MARKET_CHEST_NOT_FOUND}):
     * the chest does not exist in the course, belongs to another course or was
     * deleted (US-12002 CA5).
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(ChestNotFoundException.class)
    public ResponseEntity<ErrorApi> handleChestNotFound(ChestNotFoundException ex, HttpServletRequest request) {
        return coded("chest-not-found", ex, request);
    }

    /**
     * Handles {@code ChestStateConflictException} (409
     * {@code MARKET_CHEST_STATE_CONFLICT}): the operation is not allowed in the
     * chest's current state. When the rejection is tied to a field, it also
     * travels in {@code errors[]} (US-12002).
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(ChestStateConflictException.class)
    public ResponseEntity<ErrorApi> handleChestStateConflict(ChestStateConflictException ex,
                                                             HttpServletRequest request) {
        List<FieldErrorApi> errors = ex.getField() == null ? List.of()
                : List.of(FieldErrorApi.of(ex.getField(), ex.getMessage(), ex.getCode(), ex.getParams()));
        return problemResponse("chest-state-conflict", ex.getStatus(), ex.getCode(), ex.getParams(),
                ex.getMessage(), request, errors);
    }

    /**
     * Handles {@code ChestVersionConflictException} (409
     * {@code MARKET_CHEST_VERSION_CONFLICT}): the version sent to edit the
     * chest is stale or a concurrent write won; nothing changed (US-12002).
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(ChestVersionConflictException.class)
    public ResponseEntity<ErrorApi> handleChestVersionConflict(ChestVersionConflictException ex,
                                                               HttpServletRequest request) {
        return coded("chest-version-conflict", ex, request);
    }

    /**
     * Handles {@code ChestLimitReachedException} (422
     * {@code MARKET_CHEST_LIMIT_REACHED}): the student already bought the
     * chest as many times as its limit allows in the current period, and the
     * purchase was rejected before any order or hold existed (US-12004).
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(ChestLimitReachedException.class)
    public ResponseEntity<ErrorApi> handleChestLimitReached(ChestLimitReachedException ex,
                                                            HttpServletRequest request) {
        return coded("chest-limit-reached", ex, request);
    }

    /**
     * Handles {@code GoalNotFoundException} (404 {@code MARKET_GOAL_NOT_FOUND}):
     * the requested collective goal does not exist, belongs to another course,
     * or has been deleted (US-9465).
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(GoalNotFoundException.class)
    public ResponseEntity<ErrorApi> handleGoalNotFound(GoalNotFoundException ex,
                                                       HttpServletRequest request) {
        return coded("goal-not-found", ex, request);
    }

    /**
     * Handles {@code GoalEditNotAllowedException} (409
     * {@code MARKET_GOAL_EDIT_NOT_ALLOWED}): the requested edit or operation
     * violates student protection or state constraints (D12, US-9465). When
     * the rejection is tied to a field, it also travels in {@code errors[]}.
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(GoalEditNotAllowedException.class)
    public ResponseEntity<ErrorApi> handleGoalEditNotAllowed(GoalEditNotAllowedException ex,
                                                            HttpServletRequest request) {
        List<FieldErrorApi> errors = ex.getField() == null ? List.of()
                : List.of(FieldErrorApi.of(ex.getField(), ex.getMessage(), ex.getCode(), ex.getParams()));
        return problemResponse("goal-edit-not-allowed", ex.getStatus(), ex.getCode(), ex.getParams(),
                ex.getMessage(), request, errors);
    }

    /**
     * Handles {@code GoalNotOpenException} (409 {@code MARKET_GOAL_NOT_OPEN}):
     * the requested operation requires the goal to be in OPEN status (US-9465).
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(GoalNotOpenException.class)
    public ResponseEntity<ErrorApi> handleGoalNotOpen(GoalNotOpenException ex,
                                                     HttpServletRequest request) {
        return coded("goal-not-open", ex, request);
    }

    /**
     * Handles {@code GoalHoldRejectedException} (409
     * {@code MARKET_HOLD_REJECTED}): a goal contribution hold cannot be
     * admitted.
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(GoalHoldRejectedException.class)
    public ResponseEntity<ErrorApi> handleGoalHoldRejected(GoalHoldRejectedException ex,
                                                           HttpServletRequest request) {
        return coded("goal-hold-rejected", ex, request);
    }

    /**
     * Handles {@code GoalAlreadyFundedException} (409
     * {@code MARKET_GOAL_ALREADY_FUNDED}): the goal already reached its
     * target amount (US-9473).
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(GoalAlreadyFundedException.class)
    public ResponseEntity<ErrorApi> handleGoalAlreadyFunded(GoalAlreadyFundedException ex,
                                                           HttpServletRequest request) {
        return coded("goal-already-funded", ex, request);
    }

    /**
     * Handles {@code ContributionInProgressException} (409
     * {@code MARKET_CONTRIBUTION_IN_PROGRESS}): the student has a contribution
     * waiting for Accounting (D15, US-9473).
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(ContributionInProgressException.class)
    public ResponseEntity<ErrorApi> handleContributionInProgress(ContributionInProgressException ex,
                                                                HttpServletRequest request) {
        return coded("contribution-in-progress", ex, request);
    }

    /**
     * Handles {@code ContributionAboveStudentMaxException} (409
     * {@code MARKET_CONTRIBUTION_ABOVE_STUDENT_MAX}, params {@code max}): the
     * student reached the goal's per-student cap (US-9473).
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(ContributionAboveStudentMaxException.class)
    public ResponseEntity<ErrorApi> handleContributionAboveStudentMax(ContributionAboveStudentMaxException ex,
                                                                     HttpServletRequest request) {
        return coded("contribution-above-student-max", ex, request);
    }

    /**
     * Handles {@code FixedContributionAlreadyMadeException} (409
     * {@code MARKET_FIXED_CONTRIBUTION_ALREADY_MADE}): the student already
     * paid the quota of a FIXED goal (US-9473).
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(FixedContributionAlreadyMadeException.class)
    public ResponseEntity<ErrorApi> handleFixedContributionAlreadyMade(FixedContributionAlreadyMadeException ex,
                                                                      HttpServletRequest request) {
        return coded("fixed-contribution-already-made", ex, request);
    }

    /**
     * Handles {@code ContributionBelowMinimumException} (400
     * {@code MARKET_CONTRIBUTION_BELOW_MINIMUM}, params {@code min}): the
     * first contribution is below the goal minimum (D14, US-9473).
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(ContributionBelowMinimumException.class)
    public ResponseEntity<ErrorApi> handleContributionBelowMinimum(ContributionBelowMinimumException ex,
                                                                  HttpServletRequest request) {
        return coded("contribution-below-minimum", ex, request);
    }

    /**
     * Handles {@code MissingRequestHeaderException} (400):
     * a required request header is missing.
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<ErrorApi> handleMissingRequestHeader(MissingRequestHeaderException ex, HttpServletRequest request) {
        String detail = String.format("El header obligatorio '%s' no está presente.", ex.getHeaderName());
        return validationProblem("missing-header", detail, request, List.of(FieldErrorApi.of(ex.getHeaderName(),
                "El header es obligatorio.", MarketErrorCode.VALIDATION_REQUIRED)));
    }

    /**
     * Handles {@code HttpMessageNotReadableException} (400): a malformed body or an
     * unrecognized enum literal, previously falling through to the generic 500.
     * Strict stock, price and publication duration parsing report their
     * field as {@code validation-error}; any other binding
     * failure names its field when Jackson knows it.
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorApi> handleHttpMessageNotReadable(HttpMessageNotReadableException ex, HttpServletRequest request) {
        return Optional.of(ex)
                .filter(error -> error.contains(StockInputException.class))
                .map(error -> validationProblem(VALIDATION_ERROR_TYPE, INVALID_FIELDS_DETAIL, request,
                        List.of(FieldErrorApi.of("totalStock", StockInputException.MESSAGE,
                                MarketErrorCode.VALIDATION_OUT_OF_RANGE,
                                MarketException.params("min", 1, "max", CourseCatalogOfferEntity.MAX_TOTAL_STOCK)))))
                .or(() -> Optional.of(ex)
                        .filter(error -> error.contains(CoinPriceInputException.class))
                        .map(error -> validationProblem(VALIDATION_ERROR_TYPE, INVALID_FIELDS_DETAIL, request,
                                List.of(FieldErrorApi.of("coinPrice", CoinPriceInputException.MESSAGE,
                                        MarketErrorCode.VALIDATION_OUT_OF_RANGE,
                                        MarketException.params("min", 1, "max", CourseCatalogOfferEntity.MAX_COIN_PRICE))))))
                .or(() -> Optional.of(ex)
                        .filter(error -> error.contains(PublicationDurationInputException.class))
                        .map(error -> validationProblem(VALIDATION_ERROR_TYPE, INVALID_FIELDS_DETAIL, request,
                                List.of(FieldErrorApi.of("publicationDurationMinutes",
                                        PublicationDurationInputException.MESSAGE,
                                        MarketErrorCode.VALIDATION_OUT_OF_RANGE, MarketException.params("min", 0))))))
                .orElseGet(() -> validationProblem("malformed-request-body",
                        "El cuerpo de la solicitud es inválido o contiene un valor no reconocido.", request,
                        FieldErrorMapper.fromJackson(NestedExceptionUtils.getMostSpecificCause(ex))));
    }

    /**
     * Handles {@code HttpRequestMethodNotSupportedException} (405): the route
     * exists but not for this HTTP method. Copies Spring's headers so the
     * response carries {@code Allow} with the supported methods (RFC 9110).
     * The {@code detail} lists those methods, never the one the client sent;
     * {@code params} carry the received {@code method} and {@code allowed}.
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload and {@code Allow}
     */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ErrorApi> handleMethodNotSupported(HttpRequestMethodNotSupportedException ex,
                                                             HttpServletRequest request) {
        Set<HttpMethod> supported = ex.getSupportedHttpMethods();
        List<String> allowed = supported == null ? List.of()
                : supported.stream().map(HttpMethod::name).sorted().toList();
        String detail = "El método no está permitido en esta ruta.";
        if (!allowed.isEmpty()) {
            detail += " Métodos admitidos: " + String.join(", ", allowed) + ".";
        }
        Map<String, Object> params = MarketException.params("method", ex.getMethod(),
                ALLOWED, allowed.isEmpty() ? null : allowed);
        return problemResponse(ErrorApiFactory.build("method-not-allowed", HttpStatus.METHOD_NOT_ALLOWED,
                MarketErrorCode.METHOD_NOT_ALLOWED, params, detail, request), HttpStatus.METHOD_NOT_ALLOWED,
                ex.getHeaders());
    }

    /**
     * Handles {@code HttpMediaTypeNotSupportedException} (415): the body's
     * {@code Content-Type} is missing or not one the endpoint consumes. Copies
     * Spring's headers so the response carries {@code Accept} with the
     * supported types. The {@code detail} lists those types, never the one the
     * client sent.
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ErrorApi> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException ex,
                                                                HttpServletRequest request) {
        String detail = "El tipo de contenido de la solicitud no está soportado.";
        List<String> allowed = ex.getSupportedMediaTypes().stream().map(MediaType::toString)
                .collect(Collectors.toList());
        if (!allowed.isEmpty()) {
            detail += " Tipos admitidos: " + MediaType.toString(ex.getSupportedMediaTypes()) + ".";
        }
        Map<String, Object> params = MarketException.params(ALLOWED, allowed.isEmpty() ? null : allowed);
        return problemResponse(ErrorApiFactory.build("unsupported-media-type", HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                MarketErrorCode.UNSUPPORTED_MEDIA_TYPE, params, detail, request), HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                ex.getHeaders());
    }

    /**
     * Handles {@code HttpMediaTypeNotAcceptableException} (406): no
     * representation matches the request's {@code Accept} header. The body is
     * still {@code application/problem+json}, the shape of every error.
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public ResponseEntity<ErrorApi> handleMediaTypeNotAcceptable(HttpMediaTypeNotAcceptableException ex,
                                                                 HttpServletRequest request) {
        return problemResponse(ErrorApiFactory.build("not-acceptable", HttpStatus.NOT_ACCEPTABLE,
                MarketErrorCode.NOT_ACCEPTABLE, Map.of(),
                "No hay una representación disponible para el header Accept de la solicitud.", request),
                HttpStatus.NOT_ACCEPTABLE, ex.getHeaders());
    }

    /**
     * Handles {@code NoResourceFoundException} (404): no controller or
     * resource matches the path, including a known route with a trailing
     * slash. The path itself is reported in {@code instance}.
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ErrorApi> handleNoResourceFound(NoResourceFoundException ex, HttpServletRequest request) {
        return problemResponse("route-not-found", HttpStatus.NOT_FOUND, MarketErrorCode.ROUTE_NOT_FOUND, Map.of(),
                OrganizationContextMissingException.DETAIL, request, List.of());
    }

    /**
     * Handles {@code OrganizationContextMissingException} (404): the request
     * needs the caller's organization and carries no valid
     * {@code X-Organization-Id}. The body is the one of an unknown route, so
     * the response does not tell the route exists.
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(OrganizationContextMissingException.class)
    public ResponseEntity<ErrorApi> handleOrganizationContextMissing(OrganizationContextMissingException ex,
                                                                     HttpServletRequest request) {
        return problemResponse("route-not-found", HttpStatus.NOT_FOUND, MarketErrorCode.ROUTE_NOT_FOUND, Map.of(),
                OrganizationContextMissingException.DETAIL, request, List.of());
    }

    /**
     * Handles {@code OrganizationMismatchException} (403): the
     * {@code organization_id} query differs from the organization of the
     * Gateway header, which is the only source of the organization.
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(OrganizationMismatchException.class)
    public ResponseEntity<ErrorApi> handleOrganizationMismatch(OrganizationMismatchException ex,
                                                               HttpServletRequest request) {
        return coded("organization-mismatch", ex, request);
    }

    /**
     * Handles {@code OrganizationRequiredException} (403): a service called a
     * tenant route without {@code X-Organization-Id}.
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(OrganizationRequiredException.class)
    public ResponseEntity<ErrorApi> handleOrganizationRequired(OrganizationRequiredException ex,
                                                               HttpServletRequest request) {
        return coded("organization-required", ex, request);
    }

    /**
     * Handles generic unexpected exceptions (500), including internal
     * {@code IllegalArgumentException} guards, without internal details.
     *
     * @param ex the caught exception
     * @param request the current HTTP request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorApi> handleGenericException(Exception ex, HttpServletRequest request) {
        LOGGER.error("Unexpected error processing {}", request.getRequestURI(), ex);
        return problemResponse("unexpected-error", HttpStatus.INTERNAL_SERVER_ERROR, MarketErrorCode.INTERNAL_ERROR,
                Map.of(), "Ocurrió un error inesperado al procesar la solicitud.", request, List.of());
    }

    /**
     * Builds the body of a coded domain exception: status, code, params and
     * detail all come from the exception.
     *
     * @param typeSlug relative error type slug
     * @param ex coded domain exception
     * @param request current HTTP servlet request
     * @return populated ErrorApi instance
     */
    private static ErrorApi build(String typeSlug, MarketException ex, HttpServletRequest request) {
        return ErrorApiFactory.build(typeSlug, ex.getStatus(), ex.getCode(), ex.getParams(), ex.getMessage(), request);
    }

    /**
     * Answers a coded domain exception.
     *
     * @param typeSlug relative error type slug
     * @param ex coded domain exception
     * @param request current HTTP servlet request
     * @return response entity with RFC 9457 ErrorApi payload
     */
    private static ResponseEntity<ErrorApi> coded(String typeSlug, MarketException ex, HttpServletRequest request) {
        return problemResponse(build(typeSlug, ex, request), ex.getStatus(), HttpHeaders.EMPTY);
    }

    /**
     * Answers a 400 {@code VALIDATION_ERROR} with its field errors.
     *
     * @param typeSlug relative error type slug
     * @param detail human-readable explanation
     * @param request current HTTP servlet request
     * @param errors coded field errors
     * @return response entity with RFC 9457 ErrorApi payload
     */
    private static ResponseEntity<ErrorApi> validationProblem(String typeSlug, String detail, HttpServletRequest request,
                                                              List<FieldErrorApi> errors) {
        return problemResponse(typeSlug, HttpStatus.BAD_REQUEST, MarketErrorCode.VALIDATION_ERROR, Map.of(), detail,
                request, errors);
    }

    /**
     * Builds and answers a problem in one step.
     *
     * @param typeSlug relative error type slug
     * @param status HTTP status to set on both the body and the response
     * @param code stable error code
     * @param params variable data of the message
     * @param detail human-readable explanation
     * @param request current HTTP servlet request
     * @param errors coded field errors
     * @return response entity with RFC 9457 ErrorApi payload
     */
    private static ResponseEntity<ErrorApi> problemResponse(String typeSlug, HttpStatus status, MarketErrorCode code,
                                                            Map<String, Object> params, String detail,
                                                            HttpServletRequest request, List<FieldErrorApi> errors) {
        return problemResponse(ErrorApiFactory.build(typeSlug, status, code, params, detail, request, errors), status,
                HttpHeaders.EMPTY);
    }

    /**
     * The single place that turns a built {@link ErrorApi} into a response:
     * the status line, the headers and the {@code problem+json} content type
     * are set once, the content type after the headers so it cannot be
     * overridden, and the body's {@code status} matches the status line.
     *
     * @param error the RFC 9457 body, whose {@code status} matches {@code status}
     * @param status HTTP status to set on the response
     * @param headers headers to add to the response
     * @return response entity with the given body and headers
     */
    private static ResponseEntity<ErrorApi> problemResponse(ErrorApi error, HttpStatus status, HttpHeaders headers) {
        return ResponseEntity.status(status)
                .headers(headers)
                .contentType(ErrorApiFactory.PROBLEM_JSON_MEDIA_TYPE)
                .body(error);
    }
}
