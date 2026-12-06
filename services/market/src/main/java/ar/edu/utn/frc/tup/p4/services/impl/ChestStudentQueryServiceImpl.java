package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.chests.ChestStudentViewDto;
import ar.edu.utn.frc.tup.p4.entities.ChestEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.exceptions.ChestInvalidParametersException;
import ar.edu.utn.frc.tup.p4.exceptions.ChestNotFoundException;
import ar.edu.utn.frc.tup.p4.mappers.ChestStudentMapper;
import ar.edu.utn.frc.tup.p4.models.chests.ChestEvaluation;
import ar.edu.utn.frc.tup.p4.models.enums.ChestLimitPeriod;
import ar.edu.utn.frc.tup.p4.models.enums.ChestStatus;
import ar.edu.utn.frc.tup.p4.repositories.ChestRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChestRewardRepository;
import ar.edu.utn.frc.tup.p4.services.ChestPurchaseCounter;
import ar.edu.utn.frc.tup.p4.services.ChestStudentQueryService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Implementation of {@link ChestStudentQueryService} (US-12003 T02). The
 * chest is always loaded within the course before its prizes. Every chest is
 * evaluated, with the switch on or off, so a published chest that cannot be
 * drawn is treated the same way: left out of the list with a warning in the
 * log, and not found in the detail. One corrupt chest never breaks the page.
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class ChestStudentQueryServiceImpl implements ChestStudentQueryService {

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ChestStudentQueryServiceImpl.class);

    /** Chests of the courses. */
    private final ChestRepository chestRepository;

    /** Prizes of the chests. */
    private final ChestRewardRepository rewardRepository;

    /** Probabilities, shared with the professor view. */
    private final ChestEvaluator chestEvaluator;

    /** Student view. */
    private final ChestStudentMapper studentMapper;

    /** Purchases of a chest by a student in the period. */
    private final ChestPurchaseCounter purchaseCounter;

    /** Start of the period of a limit. */
    private final ChestLimitPeriodResolver periodResolver;

    /**
     * {@inheritDoc}
     */
    @Override
    public List<ChestStudentViewDto> list(UUID organizationId, String courseId, String studentId) {
        List<ChestEntity> chests = chestRepository
                .findByOrganizationIdAndCourseIdAndStatusAndDeletedFalseOrderByIdAsc(organizationId, courseId,
                        ChestStatus.PUBLISHED);
        if (chests.isEmpty()) {
            return List.of();
        }
        Map<Long, List<ChestRewardEntity>> prizes = rewardRepository
                .findByOrganizationIdAndChestIdInAndDeletedFalseOrderByChestIdAscPositionAscIdAsc(organizationId,
                        chests.stream().map(ChestEntity::getId).toList())
                .stream().collect(Collectors.groupingBy(ChestRewardEntity::getChestId));
        List<DrawableChest> drawable = new ArrayList<>(chests.size());
        for (ChestEntity chest : chests) {
            evaluate(chest, prizes.getOrDefault(chest.getId(), List.of())).ifPresent(drawable::add);
        }
        Map<Long, Long> purchases = countPurchases(organizationId, drawable, studentId);
        return drawable.stream()
                .map(entry -> toView(entry, purchases.getOrDefault(entry.chest().getId(), 0L)))
                .toList();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ChestStudentViewDto detail(UUID organizationId, String courseId, Long chestId, String studentId) {
        ChestEntity chest = chestRepository
                .findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(organizationId, chestId, courseId)
                .filter(found -> found.getStatus() == ChestStatus.PUBLISHED)
                .orElseThrow(() -> new ChestNotFoundException(chestId, courseId));
        List<ChestRewardEntity> prizes = rewardRepository
                .findByOrganizationIdAndChestIdAndDeletedFalseOrderByPositionAscIdAsc(organizationId, chestId);
        DrawableChest drawable = evaluate(chest, prizes)
                .orElseThrow(() -> new ChestNotFoundException(chestId, courseId));
        long purchases = chest.getMaxPerStudent() == null ? 0L
                : purchaseCounter.countPurchases(organizationId, chestId, studentId, periodResolver.periodStart(chest.getLimitPeriod()));
        return toView(drawable, purchases);
    }

    /**
     * Evaluates a published chest.
     *
     * @param chest published chest of the course
     * @param prizes its non-deleted prizes in display order
     * @return the chest with its probabilities, or empty when it cannot be
     *         drawn
     */
    private Optional<DrawableChest> evaluate(ChestEntity chest, List<ChestRewardEntity> prizes) {
        try {
            ChestEvaluation evaluation = chestEvaluator.evaluate(chest, prizes);
            return Optional.of(new DrawableChest(chest, prizes, evaluation.probabilities()));
        } catch (ChestInvalidParametersException ex) {
            LOGGER.warn("Published chest {} of course {} cannot be drawn; hidden from students",
                    chest.getId(), chest.getCourseId());
            return Optional.empty();
        }
    }

    /**
     * Counts the student's purchases of the limited chests with one counter
     * call per period, so the listing never counts chest by chest.
     *
     * @param organizationId organization of the chests
     * @param drawable chests of the listing
     * @param studentId student whose purchases are counted
     * @return purchases per chest id; a chest without limit is absent
     */
    private Map<Long, Long> countPurchases(UUID organizationId, List<DrawableChest> drawable,
                                             String studentId) {
        Map<ChestLimitPeriod, List<Long>> idsByPeriod = drawable.stream()
                .map(DrawableChest::chest)
                .filter(chest -> chest.getMaxPerStudent() != null)
                .collect(Collectors.groupingBy(ChestEntity::getLimitPeriod,
                        () -> new EnumMap<>(ChestLimitPeriod.class),
                        Collectors.mapping(ChestEntity::getId, Collectors.toList())));
        Map<Long, Long> purchases = new HashMap<>();
        idsByPeriod.forEach((period, ids) -> purchases.putAll(
                purchaseCounter.countPurchases(organizationId, ids, studentId, periodResolver.periodStart(period))));
        return purchases;
    }

    /**
     * Builds the view of a drawable chest.
     *
     * @param drawable chest with its prizes and probabilities
     * @param purchases purchases of the student in the current period
     * @return the student view
     */
    private ChestStudentViewDto toView(DrawableChest drawable, long purchases) {
        return studentMapper.toView(drawable.chest(), drawable.prizes(), drawable.probabilities(),
                remainingInPeriod(drawable.chest(), purchases));
    }

    /**
     * Computes the purchases the student has left in the current period.
     *
     * @param chest chest that may have a limit
     * @param purchases purchases of the student in the period
     * @return the maximum minus the purchases, or {@code null} without limit
     */
    private static Integer remainingInPeriod(ChestEntity chest, long purchases) {
        Integer max = chest.getMaxPerStudent();
        if (max == null) {
            return null;
        }
        return (int) Math.max(0L, max - Math.max(0L, purchases));
    }

    /**
     * Published chest that can be drawn, with its evaluated prizes.
     *
     * @param chest the chest
     * @param prizes its non-deleted prizes in display order
     * @param probabilities probabilities aligned with {@code prizes}
     */
    private record DrawableChest(ChestEntity chest, List<ChestRewardEntity> prizes,
                                 List<BigDecimal> probabilities) {
    }
}
