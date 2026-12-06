package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.chests.ChestResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.common.FieldErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.entities.ChestEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.exceptions.ChestInvalidParametersException;
import ar.edu.utn.frc.tup.p4.exceptions.ChestNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.mappers.ChestMapper;
import ar.edu.utn.frc.tup.p4.models.ChestLimits;
import ar.edu.utn.frc.tup.p4.models.enums.ChestStatus;
import ar.edu.utn.frc.tup.p4.repositories.ChestListSpecification;
import ar.edu.utn.frc.tup.p4.repositories.ChestRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChestRewardRepository;
import ar.edu.utn.frc.tup.p4.services.ChestQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Implementation of {@link ChestQueryService} (US-12002 T06). The chest is
 * always loaded within the course before its prizes; each chest is evaluated
 * again so the response matches the one of the management service. The
 * warnings come from the evaluation only: sold-out offers are reported when an
 * offer is copied, not when a stored copy is read. A page whose offset does not
 * fit an {@code int} is a 400 on {@code page}: Spring Data rejects it. The name
 * search runs in the query through {@link ChestListSpecification} (US-14145).
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class ChestQueryServiceImpl implements ChestQueryService {

    /** Largest page served; bigger requests are clamped. */
    public static final int MAX_PAGE_SIZE = 100;

    /** Smallest page size accepted. */
    public static final int MIN_PAGE_SIZE = 1;

    /** Message of an invalid listing request. */
    public static final String MSG_INVALID_QUERY = "El pedido de listado de cofres no es válido.";

    /** Order of the listing: most recently updated first, then newest id. */
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "updatedAt")
            .and(Sort.by(Sort.Direction.DESC, "id"));

    /** Chests of the courses. */
    private final ChestRepository chestRepository;

    /** Prizes of the chests. */
    private final ChestRewardRepository rewardRepository;

    /** Probabilities and warnings. */
    private final ChestEvaluator chestEvaluator;

    /** Management response. */
    private final ChestMapper chestMapper;

    /**
     * {@inheritDoc}
     */
    @Override
    public ChestResponseDto detail(UUID organizationId, String courseId, Long chestId) {
        ChestEntity chest =
                chestRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(organizationId, chestId, courseId)
                .orElseThrow(() -> new ChestNotFoundException(chestId, courseId));
        return toDto(chest,
                rewardRepository.findByOrganizationIdAndChestIdAndDeletedFalseOrderByPositionAscIdAsc(organizationId, chest.getId()));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public PageResponseDto<ChestResponseDto> list(UUID organizationId, String courseId, int page, int size,
            String status, String search) {
        if (page < 0) {
            throw invalid("page", MarketErrorCode.VALIDATION_OUT_OF_RANGE);
        }
        if (size < MIN_PAGE_SIZE) {
            throw invalid("size", MarketErrorCode.VALIDATION_OUT_OF_RANGE);
        }
        int pageSize = Math.min(size, MAX_PAGE_SIZE);
        if ((long) page * pageSize > Integer.MAX_VALUE) {
            throw invalid("page", MarketErrorCode.VALIDATION_OUT_OF_RANGE);
        }
        Set<ChestStatus> statuses = status == null ? EnumSet.allOf(ChestStatus.class) : EnumSet.of(statusOf(status));
        requireSearchLength(search);
        Page<ChestEntity> chests = chestRepository.findAll(
                ChestListSpecification.matching(organizationId, courseId, statuses, search),
                PageRequest.of(page, pageSize, NEWEST_FIRST));
        Map<Long, List<ChestRewardEntity>> prizes = chests.isEmpty() ? Map.of()
                : rewardRepository.findByOrganizationIdAndChestIdInAndDeletedFalseOrderByChestIdAscPositionAscIdAsc(organizationId,

                        chests.map(ChestEntity::getId).getContent()).stream()
                        .collect(Collectors.groupingBy(ChestRewardEntity::getChestId));
        return PageResponseDto.from(chests.map(chest -> toDto(chest, prizes.getOrDefault(chest.getId(), List.of()))));
    }

    /**
     * Evaluates a stored chest and builds its response.
     *
     * @param chest chest of the course
     * @param prizes its non-deleted prizes in display order
     * @return the response
     */
    private ChestResponseDto toDto(ChestEntity chest, List<ChestRewardEntity> prizes) {
        return chestMapper.toDto(chest, prizes, chestEvaluator.evaluate(chest, prizes), List.of());
    }

    /**
     * Parses the requested state with its exact wire name.
     *
     * @param status requested state
     * @return the state
     * @throws ChestInvalidParametersException when it is not a chest state
     */
    private static ChestStatus statusOf(String status) {
        return Arrays.stream(ChestStatus.values()).filter(value -> value.name().equals(status)).findFirst()
                .orElseThrow(() -> invalid("status", MarketErrorCode.VALIDATION_INVALID_VALUE));
    }

    /**
     * Rejects a name search longer than {@link ChestLimits#MAX_SEARCH_LENGTH}
     * characters after trimming; a character outside the BMP, such as an
     * emoji, counts as one.
     *
     * @param search requested search, may be null
     * @throws ChestInvalidParametersException when it is too long
     */
    private static void requireSearchLength(String search) {
        if (search == null) {
            return;
        }
        String term = search.strip();
        if (term.codePointCount(0, term.length()) > ChestLimits.MAX_SEARCH_LENGTH) {
            throw invalid("search", MarketErrorCode.VALIDATION_TOO_LONG);
        }
    }

    /**
     * Builds the 400 of an invalid listing parameter.
     *
     * @param field query parameter
     * @param code field code
     * @return the exception to throw
     */
    private static ChestInvalidParametersException invalid(String field, MarketErrorCode code) {
        return new ChestInvalidParametersException(List.of(FieldErrorApi.of(field, MSG_INVALID_QUERY, code)));
    }
}
