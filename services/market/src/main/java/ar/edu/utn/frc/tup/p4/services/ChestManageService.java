package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.chests.ChestRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestResponseDto;

import java.util.UUID;

/**
 * Management of the chests of a course by its professor (US-12002 T05,
 * DEC-031, DEC-032, DEC-035).
 *
 * <p>The controller authorizes the caller before the transaction (T06).
 * A draft accepts every field; published or deactivated chests retain their
 * weights and prizes. Drafts can be discarded.</p>
 */
public interface ChestManageService {

    /**
     * Creates a draft chest copying the configuration of the requested
     * offers, without consuming their stock.
     *
     * @param organizationId organization of the caller
     * @param courseId course of the chest
     * @param userId professor creating it
     * @param request chest and prizes; its {@code version} is ignored
     * @return the chest with prizes, suggested rarities, probabilities and warnings
     */
    ChestResponseDto create(UUID organizationId, String courseId, String userId, ChestRequestDto request);

    /**
     * Replaces a chest with the request. Prizes of the same offer keep their
     * frozen copy; removed prizes are marked deleted.
     *
     * @param organizationId organization of the caller
     * @param courseId course of the chest
     * @param chestId chest to edit
     * @param request complete chest, with the version read before editing
     * @return the edited chest with its new version
     */
    ChestResponseDto update(UUID organizationId, String courseId, Long chestId,
                            ChestRequestDto request);

    /**
     * Publishes a draft or reactivates a deactivated chest when it can be
     * drawn.
     *
     * @param organizationId organization of the caller
     * @param courseId course of the chest
     * @param chestId chest to publish
     * @return the published chest with probabilities and warnings
     */
    ChestResponseDto publish(UUID organizationId, String courseId, Long chestId);

    /**
     * Deactivates a published chest; its prizes do not change.
     *
     * @param organizationId organization of the caller
     * @param courseId course of the chest
     * @param chestId chest to deactivate
     * @return the deactivated chest
     */
    ChestResponseDto deactivate(UUID organizationId, String courseId, Long chestId);

    /**
     * Discards a draft: the chest and its prizes are marked deleted.
     *
     * @param organizationId organization of the caller
     * @param courseId course of the chest
     * @param chestId draft to discard
     */
    void discard(UUID organizationId, String courseId, Long chestId);
}
