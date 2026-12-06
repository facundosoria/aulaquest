package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.chests.ChestStudentViewDto;

import java.util.List;
import java.util.UUID;

/**
 * Reading of the published chests of a course by a student (US-12003 T02 /
 * Task #12013): prizes with their rarity, the probabilities when the chest
 * shows them, and the purchases left in the period when it has a limit.
 *
 * <p>The caller is authorized before the service runs, outside its
 * transaction, as in the direct purchase (Task #12014). Nothing is
 * written.</p>
 */
public interface ChestStudentQueryService {

    /**
     * Lists the published, non-deleted chests of the course that can be
     * drawn, oldest id first. A published chest that cannot be drawn is
     * left out.
     *
     * @param organizationId organization of the caller; only its chests are listed
     * @param courseId course of the chests
     * @param studentId student whose quota is reported
     * @return the chests, each one shaped as the detail
     */
    List<ChestStudentViewDto> list(UUID organizationId, String courseId, String studentId);

    /**
     * Reads one published chest of the course.
     *
     * @param organizationId organization of the caller
     * @param courseId course of the chest
     * @param chestId chest to read
     * @param studentId student whose quota is reported
     * @return the chest with its prizes
     * @throws ar.edu.utn.frc.tup.p4.exceptions.ChestNotFoundException when
     *         the chest is missing, of another organization or course,
     *         deleted, not published, or cannot be drawn
     */
    ChestStudentViewDto detail(UUID organizationId, String courseId, Long chestId, String studentId);
}
