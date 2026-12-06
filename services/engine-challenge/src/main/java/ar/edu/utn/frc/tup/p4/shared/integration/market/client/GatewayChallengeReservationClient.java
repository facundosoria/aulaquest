package ar.edu.utn.frc.tup.p4.shared.integration.market.client;

import ar.edu.utn.frc.tup.p4.attempts.model.ReservedItemSnapshot;
import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.error.AccountingReservationException;
import ar.edu.utn.frc.tup.p4.shared.error.AccountingReconciliationRequiredException;
import ar.edu.utn.frc.tup.p4.shared.error.AccountingReservationRejectedException;
import ar.edu.utn.frc.tup.p4.shared.error.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.ChallengeReservationRejection;
import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.ChallengeReservationReleaseRequest;
import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.ChallengeReservationReleaseResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.ChallengeReservationRequest;
import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.ChallengeReservationResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.ItemFilter;
import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.ReservedItem;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/** Calls Accounting's private challenge reservation endpoint through the Gateway. */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public final class GatewayChallengeReservationClient implements ChallengeReservationClient {

    /** Diagnostic logger for Accounting refusals. */
    private static final Logger LOGGER = LoggerFactory.getLogger(GatewayChallengeReservationClient.class);

    /** Error code of a reservation call that can be retried. */
    private static final String UNAVAILABLE_CODE = "ACCOUNTING_RESERVATION_UNAVAILABLE";

    /** Error code of a reservation that Accounting and the engine disagree on; retrying does not help. */
    private static final String INVALID_CODE = "ACCOUNTING_RESERVATION_INVALID";

    /** Refusal that a later retry of the same attempt can still overcome. */
    private static final String RESERVATION_IN_PROGRESS = "RESERVATION_IN_PROGRESS";

    /** Maximum characters of an Accounting refusal message written to the log. */
    private static final int MAX_LOGGED_MESSAGE = 300;

    /** Gateway HTTP transport. */
    private final RestClient client;
    /** Service token provider. */
    private final GatewayServiceTokenProvider tokens;
    /** Private Accounting route. */
    private final String path;
    /** Accounting token audience. */
    private final String serviceId;
    /** Accounting token scope. */
    private final String scope;

    /** Creates the Gateway adapter with its destination.
     * @param gatewayRestClient configured Gateway client
     * @param tokenProvider service token provider
     * @param reservationPath Accounting route
     * @param accountingServiceId token audience
     * @param accountingScope token scope
     */
    public GatewayChallengeReservationClient(RestClient gatewayRestClient, GatewayServiceTokenProvider tokenProvider,
            @Value("${app.accounting.reservation-path:/api/accounting/courses/{courseId}/challenge-reservations}")
            String reservationPath,
            @Value("${app.accounting.service-id:accounting-service}") String accountingServiceId,
            @Value("${app.accounting.scope:}") String accountingScope) {
        this.client = gatewayRestClient;
        this.tokens = tokenProvider;
        this.path = reservationPath;
        this.serviceId = accountingServiceId;
        this.scope = accountingScope;
    }

    @Override
    public ReservationOutcome reserve(ReservationInput input) {
        return reserve(input, null);
    }

    @Override
    public ReservationOutcome reserve(ReservationInput input, List<UUID> pinnedItemInstanceIds) {
        return reserve(input, pinnedItemInstanceIds, null);
    }

    @Override
    public ReservationOutcome reserve(ReservationInput input, List<UUID> pinnedItemInstanceIds,
            Integer reservationGeneration) {
        try {
            String token = token(input);
            ChallengeReservationResponse response = client.post()
                    .uri(path, input.courseId())
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .body(reservationRequest(input, pinnedItemInstanceIds, reservationGeneration))
                    .retrieve().body(ChallengeReservationResponse.class);
            validateResponse(response, input);
            validateRound(response, pinnedItemInstanceIds, reservationGeneration);
            List<ReservedItem> items = filterUniqueItemsByEffect(response.reservedItems(), input.attemptId());
            validateItemPolicy(items, input);
            return new ReservationOutcome(response.lifeHoldId(), items);
        } catch (RestClientResponseException exception) {
            throw translate(exception, input);
        } catch (ServiceTokenUnavailableException | RestClientException exception) {
            throw unavailable(exception);
        }
    }

    @Override
    public ReservationRelease release(ReservationInput input, int reservationGeneration, UUID releaseKey) {
        try {
            ChallengeReservationReleaseResponse response = client.post()
                    .uri(path + "/attempts/{attemptId}/release", input.courseId(), input.attemptId())
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(input))
                    .body(new ChallengeReservationReleaseRequest(input.attemptId(), input.studentId().toString(),
                            releaseKey, reservationGeneration))
                    .retrieve().body(ChallengeReservationReleaseResponse.class);
            if (response == null || !input.attemptId().equals(response.attemptId())
                    || response.reservationGeneration() != reservationGeneration) {
                throw new AccountingReservationException(INVALID_CODE, HttpStatus.BAD_GATEWAY,
                        "Invalid Accounting reservation release response");
            }
            return new ReservationRelease(response.attemptId(), response.reservationGeneration(),
                    response.alreadyReleased());
        } catch (RestClientResponseException exception) {
            ChallengeReservationRejection refusal = rejection(exception);
            if (exception.getStatusCode().value() == HttpStatus.CONFLICT.value() && refusal != null
                    && AccountingReconciliationRequiredException.REASON.equals(refusal.reason())) {
                throw new AccountingReconciliationRequiredException(exception);
            }
            throw new AccountingReservationException("ACCOUNTING_RESERVATION_RELEASE_FAILED",
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Accounting did not acknowledge the reservation release", exception);
        } catch (RestClientException exception) {
            throw new AccountingReservationException("ACCOUNTING_RESERVATION_RELEASE_FAILED",
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Accounting did not acknowledge the reservation release", exception);
        } catch (ServiceTokenUnavailableException exception) {
            throw new AccountingReservationException("ACCOUNTING_RESERVATION_RELEASE_FAILED",
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "A service token for Accounting is unavailable", exception);
        }
    }

    private String token(ReservationInput input) {
        return input.organizationId() == null ? tokens.tokenFor(serviceId, scope)
                : tokens.tokenFor(serviceId, scope, input.organizationId());
    }

    private ChallengeReservationRequest reservationRequest(ReservationInput input, List<UUID> pinned,
            Integer reservationGeneration) {
        var policy = input.itemReservationPolicy();
        List<String> allowedEffects = ItemEffectTranslator.toAccountingCodes(policy.allowedEffects());
        return new ChallengeReservationRequest(
                input.studentId().toString(), input.attemptId().toString(),
                attemptType(input.category()), input.contentType().name(), input.lifeAtStake(),
                new ItemFilter(policy.itemsAllowed(), allowedEffects, policy.maxItemsPerAttempt()),
                input.isExam(), pinned, reservationGeneration);
    }

    private static void validateRound(ChallengeReservationResponse response,
            List<UUID> pinnedItemInstanceIds, Integer reservationGeneration) {
        if (reservationGeneration != null
                && !reservationGeneration.equals(response.reservationGeneration())) {
            throw new AccountingReservationRejectedException("RESERVATION_GENERATION_MISMATCH", null);
        }
        if (pinnedItemInstanceIds == null) {
            return;
        }
        if (!Boolean.TRUE.equals(response.pinnedSelectionApplied())) {
            throw new AccountingReservationRejectedException("PINNED_SELECTION_NOT_APPLIED", null);
        }
        Set<UUID> reserved = new LinkedHashSet<>();
        if (response.reservedItems() != null) {
            response.reservedItems().stream().map(ReservedItem::itemInstanceId).forEach(reserved::add);
        }
        if (!reserved.equals(new LinkedHashSet<>(pinnedItemInstanceIds))) {
            throw new AccountingReservationRejectedException("PINNED_SELECTION_MISMATCH", null);
        }
    }

    /**
     * Filters reserved items to enforce at most one item per effect (Issue #331).
     * <p>
     * Follows the tolerant agreement with Accounting (PR #327): keeps the first instance
     * according to Accounting's prioritized order and logs a warning for discarded duplicates.
     * Discarded items will not be included in the closure event's {@code active_item} list and
     * will automatically revert to {@code AVAILABLE} in Accounting.
     *
     * @param reservedItems items returned by Accounting
     * @param attemptId current attempt identity for diagnostic logging
     * @return items with at most one instance per canonical effect, without boosts missing a factor
     */
    private static List<ReservedItem> filterUniqueItemsByEffect(
            List<ReservedItem> reservedItems, UUID attemptId) {
        if (reservedItems == null) {
            return List.of();
        }
        List<ReservedItem> items = new ArrayList<>(reservedItems.size());
        Set<UUID> seenInstanceIds = new HashSet<>();
        Set<String> seenEffects = new HashSet<>();
        for (ReservedItem item : reservedItems) {
            if (isDuplicateInstance(item, seenInstanceIds, attemptId)) {
                continue;
            }
            registerUniqueEffect(item, seenEffects, items, attemptId);
        }
        return List.copyOf(items);
    }

    private static boolean isDuplicateInstance(
            ReservedItem item, Set<UUID> seenInstanceIds, UUID attemptId) {
        if (item == null || item.itemInstanceId() == null) {
            return true;
        }
        if (!seenInstanceIds.add(item.itemInstanceId())) {
            LOGGER.info("ACCOUNTING_RESERVATION_DUPLICATE_INSTANCE attemptId={} instanceId={}",
                    attemptId, item.itemInstanceId());
            return true;
        }
        return false;
    }

    private static void registerUniqueEffect(
            ReservedItem item,
            Set<String> seenEffects,
            List<ReservedItem> items,
            UUID attemptId) {
        String canonicalEffect = ItemEffectTranslator.toAccountingCode(item.effect());
        String effectKey = canonicalEffect == null ? "" : canonicalEffect.trim().toUpperCase(Locale.ROOT);
        if (effectKey.isEmpty()) {
            items.add(new ReservedItem(item.itemInstanceId(), item.effect(), item.multiplier()));
            return;
        }
        if (!hasUsableMultiplier(item, canonicalEffect)) {
            LOGGER.warn(
                    "ACCOUNTING_RESERVATION_BOOST_WITHOUT_MULTIPLIER_DISCARDED attemptId={} instanceId={} effect={}",
                    attemptId, item.itemInstanceId(), canonicalEffect);
            return;
        }
        if (seenEffects.add(effectKey)) {
            items.add(new ReservedItem(item.itemInstanceId(), canonicalEffect, item.multiplier()));
        } else {
            LOGGER.warn(
                    "ACCOUNTING_RESERVATION_DUPLICATE_EFFECT_DISCARDED attemptId={} instanceId={} effect={}",
                    attemptId, item.itemInstanceId(), canonicalEffect);
        }
    }

    // A reserved boost without a factor cannot be applied, so it is discarded with a warning
    // instead of blocking the attempt: Accounting leaves the instance as it is.
    private static boolean hasUsableMultiplier(ReservedItem item, String effect) {
        try {
            new ReservedItemSnapshot(item.itemInstanceId(), effect, item.multiplier());
            return true;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    private static RuntimeException translate(RestClientResponseException exception, ReservationInput input) {
        int status = exception.getStatusCode().value();
        ChallengeReservationRejection rejection = rejection(exception);
        String reason = rejection == null ? null : rejection.reason();
        if (isBusinessRejection(status, reason)) {
            LOGGER.info("ACCOUNTING_RESERVATION_REJECTED attemptId={} upstreamStatus={} reason={}",
                    input.attemptId(), status, reason);
            return new AccountingReservationRejectedException(reason, exception);
        }
        if (status == HttpStatus.BAD_REQUEST.value()) {
            LOGGER.warn("ACCOUNTING_RESERVATION_INVALID attemptId={} reason={} message={}",
                    input.attemptId(), reason, printable(rejection == null ? null : rejection.message()));
            return new AccountingReservationException(INVALID_CODE, HttpStatus.BAD_GATEWAY,
                    "Accounting refused the reservation request as invalid", exception);
        }
        return unavailable(exception);
    }

    private static boolean isBusinessRejection(int status, String reason) {
        boolean refusal = status == HttpStatus.CONFLICT.value() || status == HttpStatus.NOT_FOUND.value();
        return refusal && StringUtils.hasText(reason) && !RESERVATION_IN_PROGRESS.equals(reason);
    }

    private static ChallengeReservationRejection rejection(RestClientResponseException exception) {
        try {
            return exception.getResponseBodyAs(ChallengeReservationRejection.class);
        } catch (RestClientException unreadable) {
            return null;
        }
    }

    private static AccountingReservationException unavailable(RuntimeException cause) {
        return new AccountingReservationException(UNAVAILABLE_CODE, HttpStatus.SERVICE_UNAVAILABLE,
                "Accounting reservation failed; the attempt was not started", cause);
    }

    private static String printable(String message) {
        if (message == null) {
            return "";
        }
        String singleLine = message.replaceAll("\\R", " ");
        return singleLine.length() > MAX_LOGGED_MESSAGE ? singleLine.substring(0, MAX_LOGGED_MESSAGE) : singleLine;
    }

    private static void validateItemPolicy(List<ReservedItem> items, ReservationInput input) {
        var policy = input.itemReservationPolicy();
        boolean invalidCount = !policy.permitsCount(items.size());
        boolean unexpectedEffect = !policy.allowedEffects().isEmpty()
                && items.stream().anyMatch(item -> !policy.permitsEffect(item.effect()));
        if (invalidCount || unexpectedEffect) {
            throw new AccountingReservationException(INVALID_CODE, HttpStatus.BAD_GATEWAY,
                    "Accounting reservation violates the challenge item policy");
        }
    }

    private static void validateResponse(
            ChallengeReservationResponse response, ReservationInput input) {
        if (response == null
                || (input.lifeAtStake() && response.lifeHoldId() == null)
                || !input.studentId().toString().equals(response.studentId())
                || !input.courseId().toString().equals(response.courseId())
                || !input.attemptId().toString().equals(response.challengeId())
                || response.reservedItems() == null || response.reservedItems().stream()
                        .anyMatch(item -> item == null || item.itemInstanceId() == null)) {
            throw new AccountingReservationException(INVALID_CODE, HttpStatus.BAD_GATEWAY,
                    "Invalid Accounting reservation response");
        }
    }

    private static String attemptType(ChallengeCategory category) {
        return switch (category == null ? ChallengeCategory.NORMAL : category) {
            case NORMAL -> AttemptType.NORMAL.name();
            case RECOVERY -> AttemptType.LIVES.name();
            case LLM -> AttemptType.LLM.name();
        };
    }
}
