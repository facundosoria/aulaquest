package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.CourseContentRepositoryRule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/** Spring Data repository for the selection rules of GITHUB_REPO content. */
@Repository
public interface CourseContentRepositoryRuleRepository extends JpaRepository<CourseContentRepositoryRule, UUID> {

    /**
     * @param courseContentId content identifier
     * @return its selection rules; none when the whole repository is published
     */
    List<CourseContentRepositoryRule> findByCourseContentId(UUID courseContentId);

    /**
     * Deletes the rules of a content at once, before new ones are saved. A
     * bulk delete runs right away, so the new rows never meet the old ones.
     *
     * @param courseContentId content identifier
     */
    @Modifying(flushAutomatically = true)
    @Query("delete from CourseContentRepositoryRule r where r.courseContent.id = :courseContentId")
    void deleteRules(@Param("courseContentId") UUID courseContentId);
}
