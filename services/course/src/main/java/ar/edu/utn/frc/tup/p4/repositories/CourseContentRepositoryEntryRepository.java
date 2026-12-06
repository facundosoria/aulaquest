package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.CourseContentRepositoryEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Spring Data repository for the saved file tree of GITHUB_REPO content. */
@Repository
public interface CourseContentRepositoryEntryRepository extends JpaRepository<CourseContentRepositoryEntry, UUID> {

    /**
     * Lists the whole saved tree of a content, in path order.
     *
     * @param courseContentId content identifier
     * @return every file and folder saved for it
     */
    List<CourseContentRepositoryEntry> findByCourseContentIdOrderByPathAsc(UUID courseContentId);

    /**
     * Lists what one folder holds, in path order.
     *
     * @param courseContentId content identifier
     * @param parentPath folder; empty for the root
     * @return the files and folders right inside it
     */
    List<CourseContentRepositoryEntry> findByCourseContentIdAndParentPathOrderByPathAsc(
            UUID courseContentId, String parentPath);

    /**
     * Finds one saved file or folder.
     *
     * @param courseContentId content identifier
     * @param path path from the root of the repository
     * @return the entry, if the tree has it
     */
    Optional<CourseContentRepositoryEntry> findByCourseContentIdAndPath(UUID courseContentId, String path);

    /**
     * Deletes the saved tree of a content at once, before a new one is saved.
     * A bulk delete runs right away, so the new rows never meet the old ones.
     *
     * @param courseContentId content identifier
     */
    @Modifying(flushAutomatically = true)
    @Query("delete from CourseContentRepositoryEntry e where e.courseContent.id = :courseContentId")
    void deleteTree(@Param("courseContentId") UUID courseContentId);
}
