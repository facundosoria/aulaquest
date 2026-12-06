package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptEconomicAccountNowResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptEconomicCoinsResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptEconomicItemEntryResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptEconomicItemSummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptEconomicItemsResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptEconomicLivesResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.EconomicBlockStatus;
import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.AccountingAccountNow;
import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.AccountingCoinsEffect;
import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.AccountingItemEntry;
import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.AccountingItemsEffect;
import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.AccountingLivesEffect;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Maps Accounting economic-outcome effect blocks and account state into Motor
 * API responses.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class AttemptEconomicBlockMapper {
    /** Diagnostic logger for unknown block statuses. */
    private static final Logger LOGGER =
            LoggerFactory.getLogger(AttemptEconomicBlockMapper.class);
    /** Transition type for a charge restored by Accounting. */
    private static final String CHARGE_RESTORED = "CHARGE_RESTORED";
    /** Transition type for a charge restored after grade rectification. */
    private static final String RECTIFICATION_RESTORED = "RECTIFICATION_RESTORED";

    static EconomicBlockStatus parseStatus(UUID attemptId, String block, String value) {
        if (value == null) {
            return EconomicBlockStatus.UNKNOWN;
        }
        return switch (value) {
            case "CONFIRMED" -> EconomicBlockStatus.CONFIRMED;
            case "PENDING" -> EconomicBlockStatus.PENDING;
            case "UNKNOWN" -> EconomicBlockStatus.UNKNOWN;
            default -> {
                LOGGER.warn(
                        "ACCOUNTING_ECONOMIC_OUTCOME_UNKNOWN_STATUS attemptId={} block={} value={}",
                        attemptId, block, value);
                yield EconomicBlockStatus.UNKNOWN;
            }
        };
    }

    static AttemptEconomicLivesResponse mapLives(
            UUID attemptId, Integer outcomeVersion, AccountingLivesEffect lives) {
        if (lives == null) {
            return AttemptEconomicLivesResponse.unknown();
        }
        return switch (parseStatus(attemptId, "lives", lives.status())) {
            case PENDING -> AttemptEconomicLivesResponse.pending();
            case UNKNOWN -> AttemptEconomicLivesResponse.unknown();
            case CONFIRMED -> mapConfirmedLives(outcomeVersion, lives);
        };
    }

    private static AttemptEconomicLivesResponse mapConfirmedLives(
            Integer outcomeVersion, AccountingLivesEffect lives) {
        if (outcomeVersion == null
                || outcomeVersion < AccountingRevisionCorrelation.MIN_OUTCOME_VERSION
                || lives.netLifeDelta() == null) {
            return AttemptEconomicLivesResponse.unknown();
        }
        if (outcomeVersion == AccountingRevisionCorrelation.MIN_OUTCOME_VERSION
                && !Objects.equals(lives.initialLifeDelta(), lives.netLifeDelta())) {
            return AttemptEconomicLivesResponse.unknown();
        }
        return new AttemptEconomicLivesResponse(
                EconomicBlockStatus.CONFIRMED, lives.netLifeDelta(), lives.lifeReason());
    }

    static AttemptEconomicCoinsResponse mapCoins(UUID attemptId, AccountingCoinsEffect coins) {
        if (coins == null) {
            return AttemptEconomicCoinsResponse.unknown();
        }
        return switch (parseStatus(attemptId, "coins", coins.status())) {
            case PENDING -> AttemptEconomicCoinsResponse.pending();
            case UNKNOWN -> AttemptEconomicCoinsResponse.unknown();
            case CONFIRMED -> coins.netAmount() == null
                    ? AttemptEconomicCoinsResponse.unknown()
                    : new AttemptEconomicCoinsResponse(
                            EconomicBlockStatus.CONFIRMED, coins.netAmount());
        };
    }

    static AttemptEconomicItemsResponse mapItems(UUID attemptId, AccountingItemsEffect items) {
        if (items == null) {
            return AttemptEconomicItemsResponse.unknown();
        }
        return switch (parseStatus(attemptId, "items", items.status())) {
            case PENDING -> AttemptEconomicItemsResponse.pending();
            case UNKNOWN -> AttemptEconomicItemsResponse.unknown();
            case CONFIRMED -> mapConfirmedItems(items.entries());
        };
    }

    private static AttemptEconomicItemsResponse mapConfirmedItems(
            List<AccountingItemEntry> rawEntries) {
        if (rawEntries == null) {
            return AttemptEconomicItemsResponse.unknown();
        }
        List<AccountingItemEntry> sorted = rawEntries.stream()
                .sorted(Comparator.comparing(AccountingItemEntry::sequence,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
        List<AttemptEconomicItemEntryResponse> entries = sorted.stream()
                .map(AttemptEconomicBlockMapper::mapItemEntry)
                .toList();
        List<AttemptEconomicItemSummaryResponse> summary = summarizeItems(sorted);
        return new AttemptEconomicItemsResponse(
                EconomicBlockStatus.CONFIRMED, summary, entries);
    }

    static AttemptEconomicItemEntryResponse mapItemEntry(AccountingItemEntry entry) {
        return new AttemptEconomicItemEntryResponse(
                entry.sequence(),
                entry.occurredAt(),
                entry.itemInstanceId(),
                entry.transitionType(),
                entry.chargeSpent(),
                entry.remainingUsesAfter(),
                entry.maxCharges());
    }

    static List<AttemptEconomicItemSummaryResponse> summarizeItems(
            List<AccountingItemEntry> sorted) {
        Map<UUID, List<AccountingItemEntry>> grouped = sorted.stream()
                .filter(entry -> entry.itemInstanceId() != null)
                .collect(Collectors.groupingBy(
                        AccountingItemEntry::itemInstanceId,
                        LinkedHashMap::new,
                        Collectors.toList()));
        List<AttemptEconomicItemSummaryResponse> summary = new ArrayList<>(grouped.size());
        for (Map.Entry<UUID, List<AccountingItemEntry>> group : grouped.entrySet()) {
            summary.add(summarizeGroup(group.getKey(), group.getValue()));
        }
        return summary;
    }

    static AttemptEconomicItemSummaryResponse summarizeGroup(
            UUID itemInstanceId, List<AccountingItemEntry> itemEntries) {
        AccountingItemEntry latest = itemEntries.getLast();
        int spent = 0;
        int restored = 0;
        for (AccountingItemEntry entry : itemEntries) {
            if (Boolean.TRUE.equals(entry.chargeSpent())) {
                spent++;
            }
            if (CHARGE_RESTORED.equals(entry.transitionType())
                    || RECTIFICATION_RESTORED.equals(entry.transitionType())) {
                restored++;
            }
        }
        return new AttemptEconomicItemSummaryResponse(
                itemInstanceId,
                latest.itemName(),
                latest.itemType(),
                latest.itemEffect(),
                latest.iconShape(),
                latest.iconVariant(),
                spent - restored,
                latest.remainingUsesAfter(),
                latest.maxCharges());
    }

    static AttemptEconomicAccountNowResponse mapAccountNow(
            AccountingAccountNow accountNow, boolean includeAccountNow) {
        if (!includeAccountNow || accountNow == null) {
            return null;
        }
        return new AttemptEconomicAccountNowResponse(
                accountNow.observedAt(),
                accountNow.currentLives(),
                accountNow.reservedLives(),
                accountNow.maxLives(),
                accountNow.totalBalance());
    }
}
