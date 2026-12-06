package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/**
 * Challenge list query whose restrictions are optional. It is built per request because
 * a nullable text parameter cannot be bound portably with the {@code :p IS NULL OR} idiom.
 */
@SuppressWarnings("PMD.CommentSize")
public interface ChallengeListQueries {

    /**
     * Lists challenges with their current version, newest first.
     * Challenges without a current version, and copies still being made, are excluded.
     *
     * @param filter restrictions to apply
     * @param pageable pagination parameters
     * @return page of challenges with their current versions
     */
    Page<ChallengeListing> findForList(ChallengeListFilter filter, Pageable pageable);
}
