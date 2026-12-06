package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.security.OwnershipDeniedException;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Who may read or change a bank question.
 *
 * <p>A question of a course belongs to the course: any teacher of it reads it, and one who writes in the course
 * changes it, whoever authored it. Only a question with no course (the ones before HU111) is still its author's.
 * Anyone else gets the 404 of a missing question, so the answer never says whether the id exists. Courses
 * decides the membership on every request ({@link CourseBankGuard}).</p>
 */
@Component
@RequiredArgsConstructor
public class BankItemAccess {

    /** The membership rules of a course. */
    private final CourseBankGuard courseBankGuard;

    /**
     * Rejects the caller unless they may read the question.
     *
     * @param item   the question
     * @param userId the caller
     */
    public void requireReadable(final ItemEntity item, final String userId) {
        if (item.getCourseCohortId() == null) {
            requireAuthor(item, userId);
            return;
        }
        courseBankGuard.requireItemReader(item.getOrganizationId(), item.getCourseCohortId(), userId,
                () -> notFound(item));
    }

    /**
     * Rejects the caller unless they may change the question.
     *
     * @param item   the question
     * @param userId the caller
     */
    public void requireWritable(final ItemEntity item, final String userId) {
        if (item.getCourseCohortId() == null) {
            requireAuthor(item, userId);
            return;
        }
        courseBankGuard.requireItemWriter(item.getOrganizationId(), item.getCourseCohortId(), userId,
                () -> notFound(item));
    }

    private static void requireAuthor(final ItemEntity item, final String userId) {
        if (!userId.equals(item.getAuthorId())) {
            throw notFound(item);
        }
    }

    private static OwnershipDeniedException notFound(final ItemEntity item) {
        return new OwnershipDeniedException(HttpStatus.NOT_FOUND, "no existe la pregunta " + item.getId());
    }
}
