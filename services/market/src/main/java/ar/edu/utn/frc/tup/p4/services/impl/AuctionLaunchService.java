package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionLaunchDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionResponseDto;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorNotAssignedToCourseException;
import ar.edu.utn.frc.tup.p4.models.enums.CourseAccessLevel;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.exc.InvalidFormatException;
import tools.jackson.databind.exc.MismatchedInputException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Remote gates precede semantic validation and writes. */
@Service
@RequiredArgsConstructor
public class AuctionLaunchService {

    /** Bean validation path of the mode-dependent final-phase rule. */
    private static final String FINAL_PHASE_VALID = "finalPhaseValid";
    /** Bean validation path of the mode-dependent increment rule. */
    private static final String MIN_INCREMENT_VALID = "minIncrementValid";
    /** Bean validation path of the re-bid rule. */
    private static final String REBID_VALID = "rebidAfterWithdrawalValid";
    /** Supported top-level launch fields. */
    private static final Set<String> REQUEST_FIELDS = Set.of("lot", "mode", "duration_minutes",
            "final_phase_minutes", "min_increment", "base_amount", "losing_bids_pay", "allow_rebid_after_withdrawal",
            "source_offer_id");
    /** Report order of validation failures, so the first error is stable. */
    private static final List<String> VALIDATION_ORDER = List.of("lot", "mode", "durationMinutes",
            FINAL_PHASE_VALID, MIN_INCREMENT_VALID, REBID_VALID, "baseAmount");
    /** Bean paths a draft must always carry: "mode y lote". */
    private static final Set<String> DRAFT_REQUIRED_FIELDS = Set.of("lot", "mode");
    /** Jackson 3 parser matching the HTTP converter. */
    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    /** Courses assignment authorization. */
    private final CourseMembershipService memberships;
    /** Courses market availability gate. */
    private final CourseMarketAvailabilityService market;
    /** Database transaction collaborator. */
    private final AuctionLaunchWriter writer;
    /** Bean validation for auction bidding rules. */
    private final Validator beanValidator;
    /** Gate for auctions whose losing bids pay (DEC-048). */
    private final LosingBidsPayPolicy losingBidsPayPolicy;
    /** Maximum hold lifetime a bid of the auction may need. */
    private final AuctionHoldTtlPolicy holdTtlPolicy;

    /**
     * Authorizes, validates and opens a direct auction.
     * @param organizationId organization of the caller; the auction belongs to it
     * @param courseId target cohort
     * @param userId validated gateway identity
     * @param roles authenticated roles
     * @param body parseable JSON input
     * @return persisted auction representation
     */
    public AuctionResponseDto launch(UUID organizationId, String courseId, String userId, Set<UserRole> roles,
                                     JsonNode body) {
        authorizeWrite(courseId, userId, roles);
        AuctionLaunchDto launch = parseComplete(body);
        holdTtlPolicy.requireDurationWithinMax(launch.getDurationMinutes(), "duration_minutes");
        return writer.create(organizationId, courseId, userId, launch);
    }

    /**
     * Applies the auction write gate shared by launch, drafts, edition,
     * scheduling and cancellation: an identity, the professor or GESTOR role
     * with write access to the course (or ADMIN), and an enabled market.
     * @param courseId target cohort
     * @param userId validated gateway identity
     * @param roles authenticated roles
     */
    public void authorizeWrite(String courseId, String userId, Set<UserRole> roles) {
        authorize(courseId, userId, roles);
        market.requireEnabled(courseId, userId);
    }

    /**
     * Parses a body that must satisfy every direct-launch rule, so an auction
     * built from it is complete.
     * @param body launch-shaped JSON object
     * @return validated launch parameters
     */
    public AuctionLaunchDto parseComplete(JsonNode body) {
        return parse(body, false);
    }

    /**
     * Parses a draft body: only {@code mode} and {@code lot} are required, and
     * every present field follows the same rules as the direct launch.
     * @param body launch-shaped JSON object
     * @return validated, possibly incomplete parameters
     */
    public AuctionLaunchDto parsePartial(JsonNode body) {
        return parse(body, true);
    }

    /**
     * Rejects a body that is not an object or carries a field the launch
     * does not accept.
     * @param body launch-shaped JSON input
     * @param extraFields control fields the caller accepts beside the launch fields
     */
    public void requireKnownFields(JsonNode body, Set<String> extraFields) {
        if (body == null || !body.isObject()) {
            throw invalid("body", MarketErrorCode.VALIDATION_INVALID_FORMAT);
        }
        Iterator<String> names = body.propertyNames().iterator();
        while (names.hasNext()) {
            String field = names.next();
            if (!REQUEST_FIELDS.contains(field) && !extraFields.contains(field)) {
                throw invalid(field, MarketErrorCode.VALIDATION_INVALID_VALUE);
            }
        }
    }

    private void authorize(String courseId, String userId, Set<UserRole> roles) {
        if (userId == null || userId.isBlank()) {
            throw new ProfessorNotAssignedToCourseException("La identidad del usuario es obligatoria.", Map.of("courseId", courseId));
        }
        AuctionStaffGate.require(memberships, courseId, userId, roles, CourseAccessLevel.WRITE,
                "Lanzar una subasta requiere el rol de profesor, gestor o administrador.");
    }

    private AuctionLaunchDto parse(JsonNode body, boolean partial) {
        requireKnownFields(body, Set.of());
        AuctionLaunchDto request;
        try {
            request = MAPPER.treeToValue(body, AuctionLaunchDto.class);
        } catch (JacksonException ex) {
            throw parsingFailure(ex);
        }
        Set<ConstraintViolation<AuctionLaunchDto>> violations = beanValidator.validate(request);
        violations.stream()
                .filter(violation -> !partial || !isMissingDraftValue(violation, request))
                .min(Comparator.comparingInt(AuctionLaunchService::validationRank)
                        .thenComparing(violation -> violation.getPropertyPath().toString()))
                .ifPresent(first -> {
                    throw validationFailure(first);
                });
        losingBidsPayPolicy.requireAvailable(request.losingBidsPayOrDefault());
        return request;
    }

    /**
     * Tells whether a violation only reports a value a draft may still omit:
     * a missing optional field, or the visible final phase not informed yet.
     * The lot and the mode stay required.
     * @param violation bean validation failure
     * @param request parsed draft parameters
     * @return true when the draft may omit the value
     */
    private static boolean isMissingDraftValue(ConstraintViolation<AuctionLaunchDto> violation,
                                               AuctionLaunchDto request) {
        String field = violation.getPropertyPath().toString();
        if (FINAL_PHASE_VALID.equals(field)) {
            return request.getFinalPhaseMinutes() == null;
        }
        return violation.getConstraintDescriptor().getAnnotation() instanceof NotNull
                && !DRAFT_REQUIRED_FIELDS.contains(field);
    }

    private static InvalidRequestException validationFailure(ConstraintViolation<AuctionLaunchDto> violation) {
        String field = violation.getPropertyPath().toString();
        MarketErrorCode code = MarketErrorCode.VALIDATION_INVALID_VALUE;
        Map<String, Object> params = Map.of();
        if (FINAL_PHASE_VALID.equals(field)) {
            field = "final_phase_minutes";
            code = MarketErrorCode.MARKET_AUCTION_FINAL_PHASE_INVALID;
        } else if (MIN_INCREMENT_VALID.equals(field)) {
            field = "min_increment";
            code = MarketErrorCode.MARKET_AUCTION_MIN_INCREMENT_INVALID;
        } else if (REBID_VALID.equals(field)) {
            field = "allow_rebid_after_withdrawal";
            code = MarketErrorCode.MARKET_AUCTION_REBID_AFTER_WITHDRAWAL_INVALID;
        } else {
            field = wireField(field);
            Object constraint = violation.getConstraintDescriptor().getAnnotation();
            if (constraint instanceof NotNull) {
                code = MarketErrorCode.VALIDATION_REQUIRED;
            } else if (constraint instanceof Min min) {
                code = MarketErrorCode.VALIDATION_OUT_OF_RANGE;
                params = Map.of("min", min.value());
            } else if (constraint instanceof Max max) {
                code = MarketErrorCode.VALIDATION_OUT_OF_RANGE;
                params = Map.of("max", max.value());
            } else if (constraint instanceof PositiveOrZero) {
                code = MarketErrorCode.VALIDATION_OUT_OF_RANGE;
            }
        }
        return new InvalidRequestException(field, violation.getMessage(), code, params);
    }

    private static int validationRank(ConstraintViolation<AuctionLaunchDto> violation) {
        int rank = VALIDATION_ORDER.indexOf(violation.getPropertyPath().toString());
        return rank < 0 ? VALIDATION_ORDER.size() : rank;
    }

    private static InvalidRequestException parsingFailure(JacksonException cause) {
        String field = "body";
        MarketErrorCode code = MarketErrorCode.VALIDATION_INVALID_FORMAT;
        if (cause instanceof MismatchedInputException mismatch && !mismatch.getPath().isEmpty()) {
            String property = mismatch.getPath().getFirst().getPropertyName();
            if (property != null) {
                field = property;
            }
            if (mismatch instanceof InvalidFormatException) {
                code = MarketErrorCode.VALIDATION_INVALID_VALUE;
            }
        }
        return new InvalidRequestException(field, "El pedido de subasta no es válido.", code, Map.of(), cause);
    }

    private static String wireField(String field) {
        return switch (field) {
            case "durationMinutes" -> "duration_minutes";
            case "baseAmount" -> "base_amount";
            default -> field;
        };
    }

    private static InvalidRequestException invalid(String field, MarketErrorCode code) {
        return new InvalidRequestException(field, "El pedido de subasta no es válido.", code, Map.of());
    }
}
