package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.chests.ChestResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;

import java.util.UUID;

/**
 * Reading of the chests of a course by its professor (US-12002 T06), so the
 * management wizard can list them and edit one with its current version.
 *
 * <p>The caller is authorized before the service runs, outside its
 * transaction: a user id, the course market enabled, and an ADMIN or a
 * professor of the course with read access. Nothing is written.</p>
 */
public interface ChestQueryService {

    /**
     * Reads one chest of the course in any state.
     *
     * @param organizationId organization of the caller
     * @param courseId course of the chest
     * @param chestId chest to read
     * @return the chest with prizes, suggested rarities, probabilities,
     *         warnings and version
     */
    ChestResponseDto detail(UUID organizationId, String courseId, Long chestId);

    /**
     * Pages the non-deleted chests of the course, the most recently updated
     * first, searched by name in the database before paging.
     *
     * @param organizationId organization of the caller
     * @param courseId course of the chests
     * @param page zero-based page index
     * @param size page size, clamped to 100
     * @param status only this state when present
     * @param search only the chests whose name contains it, ignoring case and
     *               the Spanish accented vowels; null or blank searches
     *               nothing, more than 100 characters after trimming is a 400
     * @return the page of chests, each one shaped as the detail
     */
    PageResponseDto<ChestResponseDto> list(UUID organizationId, String courseId, int page, int size, String status,
            String search);
}
