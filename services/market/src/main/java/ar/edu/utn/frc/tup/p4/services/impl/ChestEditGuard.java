package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.chests.ChestPrizeRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestRarityWeightsDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.common.FieldErrorApi;
import ar.edu.utn.frc.tup.p4.entities.ChestEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.exceptions.ChestInvalidParametersException;
import ar.edu.utn.frc.tup.p4.exceptions.ChestStateConflictException;
import ar.edu.utn.frc.tup.p4.exceptions.ChestVersionConflictException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.models.enums.ChestStatus;
import org.springframework.dao.OptimisticLockingFailureException;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Version and status checks of the chest management (US-12002 T05): the
 * version required to edit, and what each status lets the professor change.
 * A draft accepts every field; a published or deactivated chest keeps its
 * weights and prizes, like the item of an active offer.
 */
public final class ChestEditGuard {

    /** Wire name of the version field. */
    public static final String VERSION_FIELD = "version";

    /** Message of a missing version. */
    public static final String MSG_VERSION_REQUIRED = "La versión del cofre es obligatoria para editarlo.";

    /** Message of a weights change on a published or deactivated chest. */
    public static final String MSG_WEIGHTS_FROZEN =
            "No se pueden cambiar los pesos de un cofre publicado o desactivado.";

    /** Message of a prizes change on a published or deactivated chest. */
    public static final String MSG_PRIZES_FROZEN =
            "No se pueden cambiar los premios de un cofre publicado o desactivado.";

    private ChestEditGuard() {
    }

    /**
     * Returns the version the client read before editing.
     *
     * @param request edit request
     * @return the version sent
     * @throws ChestInvalidParametersException when the version is missing
     */
    public static long requireVersion(ChestRequestDto request) {
        if (request.version() == null) {
            throw new ChestInvalidParametersException(List.of(
                    FieldErrorApi.of(VERSION_FIELD, MSG_VERSION_REQUIRED, MarketErrorCode.VALIDATION_REQUIRED)));
        }
        return request.version();
    }

    /**
     * Checks that the client edits the version currently stored.
     *
     * @param chest stored chest
     * @param expectedVersion version sent by the client
     * @throws ChestVersionConflictException when they differ
     */
    public static void requireMatch(ChestEntity chest, long expectedVersion) {
        if (!Objects.equals(chest.getVersion(), expectedVersion)) {
            throw new ChestVersionConflictException(chest.getVersion(), null);
        }
    }

    /**
     * Translates a concurrent write that won the race into a version conflict.
     *
     * @param cause optimistic locking failure raised while saving
     * @return the conflict to throw
     */
    public static ChestVersionConflictException lostUpdate(OptimisticLockingFailureException cause) {
        return new ChestVersionConflictException(null, cause);
    }

    /**
     * Checks that the operation is allowed in the chest's current status.
     *
     * @param chest stored chest
     * @param allowed statuses that accept the operation
     * @param message explanation when the status is not allowed
     * @throws ChestStateConflictException when the status is not allowed
     */
    public static void requireStatus(ChestEntity chest, Set<ChestStatus> allowed, String message) {
        if (!allowed.contains(chest.getStatus())) {
            throw new ChestStateConflictException(chest.getStatus(), null, message);
        }
    }

    /**
     * Checks that a published or deactivated chest keeps its weights and
     * prizes: same four weights, same offers in the same order, and each
     * requested rarity empty or equal to the stored one. A draft accepts
     * anything.
     *
     * @param chest stored chest
     * @param request complete edit request
     * @param stored non-deleted prizes of the chest, ordered by position
     * @throws ChestStateConflictException on {@code rarity_weights} or {@code prizes}
     */
    public static void requireEditable(ChestEntity chest, ChestRequestDto request, List<ChestRewardEntity> stored) {
        if (chest.getStatus() == ChestStatus.DRAFT) {
            return;
        }
        if (!sameWeights(chest, request.rarityWeights())) {
            throw new ChestStateConflictException(chest.getStatus(), ChestRules.FIELD_WEIGHTS, MSG_WEIGHTS_FROZEN);
        }
        if (!samePrizes(request.prizes(), stored)) {
            throw new ChestStateConflictException(chest.getStatus(), ChestRules.FIELD_PRIZES, MSG_PRIZES_FROZEN);
        }
    }

    /**
     * Compares the requested weights with the stored ones.
     *
     * @param chest stored chest
     * @param weights requested weights
     * @return whether the four weights are equal
     */
    private static boolean sameWeights(ChestEntity chest, ChestRarityWeightsDto weights) {
        return Objects.equals(weights.common(), chest.getWeightCommon())
                && Objects.equals(weights.rare(), chest.getWeightRare())
                && Objects.equals(weights.epic(), chest.getWeightEpic())
                && Objects.equals(weights.legendary(), chest.getWeightLegendary());
    }

    /**
     * Compares the requested prizes with the stored ones, position by position.
     *
     * @param requested requested prizes, may be null
     * @param stored stored prizes ordered by position
     * @return whether kinds, offers, coin and XP amounts, order and rarities
     *         match
     */
    private static boolean samePrizes(List<ChestPrizeRequestDto> requested, List<ChestRewardEntity> stored) {
        List<ChestPrizeRequestDto> prizes = requested == null ? List.of() : requested;
        if (prizes.size() != stored.size()) {
            return false;
        }
        for (int index = 0; index < prizes.size(); index++) {
            ChestPrizeRequestDto prize = prizes.get(index);
            ChestRewardEntity current = stored.get(index);
            boolean sameOffer = prize.rewardKind() == current.getRewardKind()
                    && Objects.equals(prize.sourceOfferId(), current.getSourceOfferId())
                    && Objects.equals(prize.coinAmount(), current.getCoinAmount())
                    && Objects.equals(prize.xpAmount(), current.getXpAmount());
            boolean sameRarity = prize.rarity() == null || prize.rarity() == current.getRarity();
            if (!sameOffer || !sameRarity) {
                return false;
            }
        }
        return true;
    }
}
