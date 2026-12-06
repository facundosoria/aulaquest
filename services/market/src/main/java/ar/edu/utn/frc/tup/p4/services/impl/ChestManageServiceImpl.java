package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.ResourceChangedPublisher;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestPrizeRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestWarningDto;
import ar.edu.utn.frc.tup.p4.dtos.common.FieldErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.events.ResourceChangedPayloadDto;
import ar.edu.utn.frc.tup.p4.entities.ChestEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.exceptions.ChestInvalidParametersException;
import ar.edu.utn.frc.tup.p4.exceptions.ChestNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.mappers.ChestMapper;
import ar.edu.utn.frc.tup.p4.models.chests.ChestEvaluation;
import ar.edu.utn.frc.tup.p4.models.chests.ChestPrizeMerge;
import ar.edu.utn.frc.tup.p4.models.chests.ChestPrizeResolution;
import ar.edu.utn.frc.tup.p4.models.enums.ChestStatus;
import ar.edu.utn.frc.tup.p4.repositories.ChestRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChestRewardRepository;
import ar.edu.utn.frc.tup.p4.services.ChestManageService;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Implementation of {@link ChestManageService} (US-12002 T05). The caller
 * is authorized before the transaction. It loads the chest and orchestrates
 * {@link ChestRules}, {@link ChestPrizeResolver} and {@link ChestEvaluator}:
 * validate, copy only the new offers, suggest missing rarities, evaluate and
 * save. Evaluation runs before saving, so a rejected request writes nothing.
 *
 * <p>Every read and write goes through the organization of the caller: the
 * chest, its prizes and the offers copied as prizes are looked up in that
 * organization. A chest of another organization raises
 * {@code ChestNotFoundException}, like a missing one. The Cursos checks do
 * not send the organization (identity question 9).</p>
 *
 * <p>Each writer ends by signalling {@code market.chests} to the course staff
 * (tpi-market#445), after the change and in the same transaction.</p>
 */
@Service
@Transactional
@RequiredArgsConstructor
public class ChestManageServiceImpl implements ChestManageService {

    /** Message of a publish outside draft or deactivated. */
    public static final String MSG_PUBLISH_STATUS = "Solo se puede publicar un cofre en borrador o desactivado.";

    /** Message of a deactivation outside published. */
    public static final String MSG_DEACTIVATE_STATUS = "Solo se puede desactivar un cofre publicado.";

    /** Message of a discard outside draft. */
    public static final String MSG_DISCARD_STATUS = "Solo se puede descartar un cofre en borrador.";

    /** Resource of the chests and their prizes in the push channel. */
    public static final String CHESTS_RESOURCE = "market.chests";

    /** Scope key of the changed chest. */
    public static final String SCOPE_CHEST_ID = "chest_id";

    /** Statuses a chest can be published from. */
    private static final Set<ChestStatus> PUBLISHABLE = EnumSet.of(ChestStatus.DRAFT, ChestStatus.DEACTIVATED);

    /** Prefix of the field errors and warnings of a prize. */
    private static final String PRIZE_FIELD_PREFIX = ChestRules.FIELD_PRIZES + "[";

    /** Chests of the courses. */
    private final ChestRepository chestRepository;

    /** Prizes of the chests. */
    private final ChestRewardRepository rewardRepository;

    /** Request validation and suggested rarity. */
    private final ChestRules chestRules;

    /** Probabilities and warnings. */
    private final ChestEvaluator chestEvaluator;

    /** Copy of the course offers into prizes. */
    private final ChestPrizeResolver prizeResolver;

    /** Matching of requested and stored prizes of a draft. */
    private final ChestPrizeMerger prizeMerger;

    /** Management response. */
    private final ChestMapper chestMapper;

    /** {@code RESOURCE_CHANGED} signal of the chests. */
    private final ResourceChangedPublisher resourceChangedPublisher;

    /**
     * {@inheritDoc}
     */
    @Override
    public ChestResponseDto create(UUID organizationId, String courseId, String userId, ChestRequestDto request) {
        chestRules.validate(request);
        ChestEntity chest = ChestEntity.builder().organizationId(organizationId).courseId(courseId)
                .createdBy(userId).build();
        applyFields(chest, request);
        ChestPrizeResolution resolution = prizeResolver.resolve(organizationId, courseId, request.prizes());
        List<ChestRewardEntity> prizes = new ArrayList<>(resolution.prizes());
        fillSuggested(prizes, chest.getCoinPrice());
        ChestEvaluation evaluation = chestEvaluator.evaluate(chest, prizes);
        ChestEntity saved = save(chest);
        prizes.forEach(prize -> prize.setChestId(saved.getId()));
        rewardRepository.saveAll(prizes);
        signalChanged(saved);
        return chestMapper.toDto(saved, prizes, evaluation, resolution.warnings());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ChestResponseDto update(UUID organizationId, String courseId, Long chestId,
                                  ChestRequestDto request) {
        long expectedVersion = ChestEditGuard.requireVersion(request);
        ChestEntity chest = findChest(organizationId, courseId, chestId);
        chestRules.validate(request);
        ChestEditGuard.requireMatch(chest, expectedVersion);
        List<ChestRewardEntity> stored = storedPrizes(chest);
        ChestEditGuard.requireEditable(chest, request, stored);
        applyFields(chest, request);
        PrizeUpdate update = chest.getStatus() == ChestStatus.DRAFT
                ? mergeDraftPrizes(organizationId, courseId, request.prizes(), stored)
                : new PrizeUpdate(stored, List.of(), List.of());
        fillSuggested(update.prizes(), chest.getCoinPrice());
        chest.markEdited();
        ChestEvaluation evaluation = chestEvaluator.evaluate(chest, update.prizes());
        ChestEntity saved = save(chest);
        List<ChestRewardEntity> toSave = new ArrayList<>(update.prizes());
        toSave.forEach(prize -> prize.setChestId(saved.getId()));
        toSave.addAll(update.removed());
        rewardRepository.saveAll(toSave);
        signalChanged(saved);
        return chestMapper.toDto(saved, update.prizes(), evaluation, update.warnings());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ChestResponseDto publish(UUID organizationId, String courseId, Long chestId) {
        ChestEntity chest = findChest(organizationId, courseId, chestId);
        ChestEditGuard.requireStatus(chest, PUBLISHABLE, MSG_PUBLISH_STATUS);
        List<ChestRewardEntity> prizes = storedPrizes(chest);
        if (prizes.isEmpty()) {
            throw new ChestInvalidParametersException(List.of(FieldErrorApi.of(ChestRules.FIELD_PRIZES,
                    ChestRules.MSG_NO_PRIZES, MarketErrorCode.VALIDATION_REQUIRED)));
        }
        ChestEvaluation evaluation = chestEvaluator.evaluate(chest, prizes);
        chest.setStatus(ChestStatus.PUBLISHED);
        ChestEntity saved = save(chest);
        signalChanged(saved);
        return chestMapper.toDto(saved, prizes, evaluation, List.of());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ChestResponseDto deactivate(UUID organizationId, String courseId, Long chestId) {
        ChestEntity chest = findChest(organizationId, courseId, chestId);
        ChestEditGuard.requireStatus(chest, EnumSet.of(ChestStatus.PUBLISHED), MSG_DEACTIVATE_STATUS);
        List<ChestRewardEntity> prizes = storedPrizes(chest);
        ChestEvaluation evaluation = chestEvaluator.evaluate(chest, prizes);
        chest.setStatus(ChestStatus.DEACTIVATED);
        ChestEntity saved = save(chest);
        signalChanged(saved);
        return chestMapper.toDto(saved, prizes, evaluation, List.of());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void discard(UUID organizationId, String courseId, Long chestId) {
        ChestEntity chest = findChest(organizationId, courseId, chestId);
        ChestEditGuard.requireStatus(chest, EnumSet.of(ChestStatus.DRAFT), MSG_DISCARD_STATUS);
        List<ChestRewardEntity> prizes = storedPrizes(chest);
        chest.setDeleted(Boolean.TRUE);
        prizes.forEach(prize -> prize.setDeleted(Boolean.TRUE));
        ChestEntity saved = save(chest);
        rewardRepository.saveAll(prizes);
        signalChanged(saved);
    }

    /**
     * Signals {@code market.chests} for the saved chest to the course staff,
     * once per chest and transaction.
     *
     * @param chest the chest just written, with its id
     */
    private void signalChanged(ChestEntity chest) {
        resourceChangedPublisher.publish(chest.getOrganizationId(), chest.getCourseId(), chest.getId(),
                ResourceChangedPayloadDto.forCourseStaff(CHESTS_RESOURCE, chest.getCourseId(), SCOPE_CHEST_ID,
                        chest.getId()));
    }

    /**
     * Loads a non-deleted chest of the course.
     *
     * @param organizationId organization of the caller
     * @param courseId course of the request
     * @param chestId requested chest
     * @return the chest
     * @throws ChestNotFoundException when it is missing, of another course or deleted
     */
    private ChestEntity findChest(UUID organizationId, String courseId, Long chestId) {
        return chestRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(organizationId, chestId, courseId)
                .orElseThrow(() -> new ChestNotFoundException(chestId, courseId));
    }

    /**
     * Reads the non-deleted prizes of a chest already checked against the course.
     *
     * @param chest chest of the course
     * @return its prizes ordered by position and id
     */
    private List<ChestRewardEntity> storedPrizes(ChestEntity chest) {
        return new ArrayList<>(rewardRepository.findByOrganizationIdAndChestIdAndDeletedFalseOrderByPositionAscIdAsc(
                chest.getOrganizationId(), chest.getId()));
    }

    /**
     * Copies the editable fields of the request into the chest. An icon field
     * the request omits stays as it is: the entity's default on a new chest,
     * the stored value on an edit.
     *
     * @param chest chest to fill
     * @param request validated request
     */
    private static void applyFields(ChestEntity chest, ChestRequestDto request) {
        chest.setName(request.name());
        chest.setDescription(request.description());
        chest.setCoinPrice(request.coinPrice());
        chest.setShowProbabilities(request.showProbabilities());
        chest.setWeightCommon(request.rarityWeights().common());
        chest.setWeightRare(request.rarityWeights().rare());
        chest.setWeightEpic(request.rarityWeights().epic());
        chest.setWeightLegendary(request.rarityWeights().legendary());
        boolean limited = request.purchaseLimit() != null;
        chest.setMaxPerStudent(limited ? request.purchaseLimit().maxPerStudent() : null);
        chest.setLimitPeriod(limited ? request.purchaseLimit().period() : null);
        if (request.iconShape() != null) {
            chest.setIconShape(request.iconShape());
        }
        if (request.iconVariant() != null) {
            chest.setIconVariant(request.iconVariant());
        }
    }

    /**
     * Gives the suggested rarity to the prizes without one. An XP prize
     * always has the professor's rarity (DEC-031), so it never gets here
     * without one; it is skipped anyway, since it has no value to compare.
     *
     * @param prizes prizes of the chest
     * @param coinPrice current chest price
     */
    private void fillSuggested(List<ChestRewardEntity> prizes, int coinPrice) {
        for (ChestRewardEntity prize : prizes) {
            if (prize.getRarity() == null && prize.getItemValue() != null) {
                prize.setRarity(chestRules.suggestRarity(prize.getItemValue(), coinPrice));
            }
        }
    }

    /**
     * Builds the prizes of an edited draft: stored prizes of the same offer
     * keep their copy, and only the new offers are copied.
     *
     * @param organizationId organization of the caller
     * @param courseId course of the chest
     * @param requested complete list of requested prizes
     * @param stored non-deleted stored prizes
     * @return final prizes in request order, removed prizes and copy warnings
     */
    private PrizeUpdate mergeDraftPrizes(UUID organizationId, String courseId,
                                         List<ChestPrizeRequestDto> requested,
                                         List<ChestRewardEntity> stored) {
        ChestPrizeMerge merge = prizeMerger.merge(requested, stored);
        List<ChestRewardEntity> prizes = new ArrayList<>(merge.kept());
        if (merge.toResolve().isEmpty()) {
            return new PrizeUpdate(prizes, merge.removed(), List.of());
        }
        List<Integer> indexes = merge.toResolve();
        ChestPrizeResolution resolution = resolveAt(organizationId, courseId,
                indexes.stream().map(requested::get).toList(), indexes);
        for (int copied = 0; copied < indexes.size(); copied++) {
            ChestRewardEntity prize = resolution.prizes().get(copied);
            prize.setPosition(indexes.get(copied));
            prizes.set(indexes.get(copied), prize);
        }
        List<ChestWarningDto> warnings = resolution.warnings().stream()
                .map(warning -> new ChestWarningDto(warning.code(), warning.message(),
                        warning.prizePosition() == null ? null : indexes.get(warning.prizePosition()),
                        warning.rarity()))
                .toList();
        return new PrizeUpdate(prizes, merge.removed(), warnings);
    }

    /**
     * Copies a subset of the requested prizes, reporting field errors with
     * their index in the whole request.
     *
     * @param organizationId organization of the caller
     * @param courseId course of the chest
     * @param prizes requested prizes to copy
     * @param indexes request index of each prize to copy
     * @return the copies, positioned within the subset
     */
    private ChestPrizeResolution resolveAt(UUID organizationId, String courseId,
                                         List<ChestPrizeRequestDto> prizes, List<Integer> indexes) {
        try {
            return prizeResolver.resolve(organizationId, courseId, prizes);
        } catch (ChestInvalidParametersException invalid) {
            List<FieldErrorApi> errors = invalid.getErrors().stream()
                    .map(error -> FieldErrorApi.of(requestField(error.getField(), indexes), error.getMessage(),
                            error.getCode(), error.getParams()))
                    .toList();
            throw new ChestInvalidParametersException(errors, invalid);
        }
    }

    /**
     * Rewrites {@code prizes[j].x} of a subset as {@code prizes[i].x} of the request.
     *
     * @param field field of the subset
     * @param indexes request index of each subset entry
     * @return the field in the request
     */
    private static String requestField(String field, List<Integer> indexes) {
        if (field == null || !field.startsWith(PRIZE_FIELD_PREFIX)) {
            return field;
        }
        int close = field.indexOf(']');
        int subsetIndex = Integer.parseInt(field.substring(PRIZE_FIELD_PREFIX.length(), close));
        return PRIZE_FIELD_PREFIX + indexes.get(subsetIndex) + field.substring(close);
    }

    /**
     * Saves the chest and flushes, so a concurrent write surfaces here as a
     * version conflict.
     *
     * @param chest chest to save
     * @return the saved chest with its new version
     */
    private ChestEntity save(ChestEntity chest) {
        try {
            return chestRepository.saveAndFlush(chest);
        } catch (OptimisticLockingFailureException concurrent) {
            throw ChestEditGuard.lostUpdate(concurrent);
        }
    }

    /**
     * Prizes resulting from an edit.
     *
     * @param prizes final prizes in request order
     * @param removed stored prizes marked deleted
     * @param warnings warnings of the offers copied in this edit
     */
    private record PrizeUpdate(List<ChestRewardEntity> prizes, List<ChestRewardEntity> removed,
                               List<ChestWarningDto> warnings) {
    }
}
